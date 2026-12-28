package denten

import kotlin.math.*
import kotlinx.serialization.Serializable

@Serializable
data class WalkSettings(
    /** 普段の歩く速さ */
    val normalKmh: Double = 4.8,
    /** 駅の入口からホームまでの時間 */
    val platformSec: Int = 90,
    /** 直線距離に対する実際の道のりの倍率 */
    val detour: Double = 1.3,
    /** 階段とエスカレーターを避けた経路にする */
    val avoidStairs: Boolean = false,
)

enum class Level { ARRIVED, RELAX, NORMAL, BRISK, RUN, MISS }
enum class Hint { NONE, STOPPED, FASTER, KEEP, EASE }

data class Option(val train: Train, val requiredKmh: Double, val level: Level)

data class Plan(
    val target: Option?,
    /** target より前の、走れば間に合う電車 */
    val runFor: Option?,
    val options: List<Option>,
    val walkMeters: Double,
    val hint: Hint,
    /** 普段の速さで間に合わせるには、あと何秒で出ればよいか(負なら過ぎている) */
    val leaveInSec: Long,
)

object Pace {
    const val ARRIVE_METERS = 60.0
    private const val RELAX = 0.75
    private const val NORMAL = 1.08
    private const val BRISK = 1.35
    private const val RUN_KMH = 10.0
    private const val STICKY = 1.1

    fun meters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = PI / 180
        val a = sin((lat2 - lat1) * r / 2).pow(2) + cos(lat1 * r) * cos(lat2 * r) * sin((lon2 - lon1) * r / 2).pow(2)
        return 2 * 6371000 * asin(min(1.0, sqrt(a)))
    }

    private fun available(t: Train, now: Long, s: WalkSettings) = t.departAt - now - s.platformSec

    private fun option(t: Train, straight: Double, walk: Double, now: Long, s: WalkSettings): Option {
        val sec = available(t, now, s)
        // 駅に着いた後は、ホームまでの時間を使い始めているので発車時刻だけを見る
        if (straight <= ARRIVE_METERS) return Option(t, 0.0, if (t.departAt - now >= 20) Level.ARRIVED else Level.MISS)
        if (sec <= 0) return Option(t, Double.POSITIVE_INFINITY, Level.MISS)
        val kmh = walk / sec * 3.6
        val ratio = kmh / s.normalKmh
        val level = when {
            ratio <= RELAX -> Level.RELAX
            ratio <= NORMAL -> Level.NORMAL
            ratio <= BRISK -> Level.BRISK
            kmh <= RUN_KMH -> Level.RUN
            else -> Level.MISS
        }
        return Option(t, kmh, level)
    }

    /**
     * 走らずに間に合う最初の電車を目標にする。
     * pinned は利用者が選んだ電車、previous は直前の目標(境目で目標が行き来するのを防ぐ)。
     */
    fun plan(
        straightMeters: Double,
        trains: List<Train>,
        now: Long,
        settings: WalkSettings,
        currentKmh: Double?,
        pinned: String? = null,
        previous: String? = null,
        /** 経路が分かっているときの道のり */
        routeMeters: Double? = null,
    ): Plan {
        val walk = routeMeters ?: (straightMeters * settings.detour)
        val options = trains.map { option(it, straightMeters, walk, now, settings) }
        val target = options.firstOrNull { it.train.id == pinned && it.level != Level.MISS }
            ?: options.firstOrNull {
                it.level <= Level.BRISK ||
                    (it.train.id == previous && it.requiredKmh <= settings.normalKmh * BRISK * STICKY)
            }
        val runFor = options.lastOrNull { it.level == Level.RUN && target != null && it.train.departAt < target.train.departAt }
        val hint = when {
            target == null || currentKmh == null || target.level == Level.ARRIVED -> Hint.NONE
            currentKmh < 1.5 -> Hint.STOPPED
            currentKmh < target.requiredKmh * 0.93 -> Hint.FASTER
            currentKmh > target.requiredKmh * 1.25 -> Hint.EASE
            else -> Hint.KEEP
        }
        val leaveIn = target?.let { available(it.train, now, settings) - (walk / settings.normalKmh * 3.6).toLong() } ?: 0
        return Plan(target, runFor, options, walk, hint, leaveIn)
    }
}

/** GPS から今の速さと、普段歩く速さの実績を求める。 */
class SpeedTracker {
    private data class Fix(val at: Double, val lat: Double, val lon: Double, val kmh: Double)

    private val fixes = ArrayDeque<Fix>()
    private var walkSec = 0.0
    private var walkSum = 0.0

    /** gpsMps は端末が測った秒速。無ければ null(前の位置との差から求める)。 */
    fun add(at: Double, lat: Double, lon: Double, accuracy: Double, gpsMps: Double?) {
        val last = fixes.lastOrNull()
        if (accuracy > 50 || (last != null && at <= last.at)) return
        val dt = if (last == null) 0.0 else at - last.at
        val kmh = when {
            gpsMps != null -> gpsMps * 3.6
            last != null -> Pace.meters(last.lat, last.lon, lat, lon) / dt * 3.6
            else -> 0.0
        }
        fixes.addLast(Fix(at, lat, lon, kmh))
        while (fixes.first().at < at - 12) fixes.removeFirst()
        val now = currentKmh(at) ?: return
        if (dt in 0.5..10.0 && now in 2.5..7.5) { // 立ち止まり・走り・乗り物は除く
            walkSec += dt
            walkSum += now * dt
        }
    }

    /** 直近 12 秒の平均。位置が 15 秒以上届いていなければ null */
    fun currentKmh(now: Double): Double? {
        val last = fixes.lastOrNull() ?: return null
        if (now - last.at > 15 || fixes.size < 3) return null
        return fixes.sumOf { it.kmh } / fixes.size
    }

    /** 2分以上歩いた実績があれば、その平均 */
    val walkingAverageKmh: Double? get() = if (walkSec >= 120) walkSum / walkSec else null
}
