package denten

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** ある瞬間に画面へ出す内容 */
data class Snapshot(
    val now: Long,
    val trains: List<Train> = emptyList(),
    val plan: Plan? = null,
    /** 列車ごとの遅れが取れているか */
    val live: Boolean = false,
    val currentKmh: Double? = null,
    val averageKmh: Double? = null,
    val pinned: String? = null,
    /** ペースを出せない理由 */
    val problem: String? = null,
    /** 駅までの道筋。測位できていなければ null */
    val route: Route? = null,
)

/**
 * 駅を1つ選んでいる間の状態。通信と測位は各 OS 側で行い、結果をここに渡す。
 * elapsed は時計合わせの影響を受けない経過秒。1つのスレッドから使うこと。
 */
class Session(val stop: Stop) {
    private var timetable: List<Departure> = emptyList()
    private var service: Date? = null
    private var fromOdpt = false
    private var error: String? = null
    private var delays: Map<String, Int> = emptyMap()
    private var delaysAt: Double? = null
    private var pinned: String? = null
    private var lastTarget: String? = null
    private var lat = 0.0
    private var lon = 0.0
    private var fixAt: Double? = null
    private val speed = SpeedTracker()
    private var route: Route? = null
    private var routeFor: WalkSettings? = null

    /** 歩行空間データ。駅の周辺に無ければ null のまま */
    var network: WalkNetwork? = null
        set(v) {
            field = v
            route = null
        }

    private fun route(s: WalkSettings): Route {
        route?.let { if (routeFor == s) return it }
        routeFor = s
        return (network?.route(lat, lon, s.detour, s.avoidStairs) ?: WalkNetwork.straight(lat, lon, stop.lat, stop.lon, s.detour)).also { route = it }
    }

    /** ODPT の時刻表を取得済みなら日付が変わるまで取り直さない。 */
    fun needsTimetable(today: Date, allowed: Boolean) =
        service != today || error != null || timetable.isEmpty() || fromOdpt != allowed

    /** odpt が null なら手入力の時刻表 local を使う。 */
    fun setTimetable(today: Date, odpt: List<Departure>?, local: List<Departure>, error: String?) {
        timetable = odpt ?: local
        fromOdpt = odpt != null
        service = today
        this.error = if (odpt != null) null else error
    }

    fun setDelays(delays: Map<String, Int>, elapsed: Double) {
        this.delays = delays
        delaysAt = elapsed
    }

    fun addFix(elapsed: Double, lat: Double, lon: Double, accuracy: Double, gpsMps: Double?) {
        this.lat = lat
        this.lon = lon
        fixAt = elapsed
        route = null
        speed.add(elapsed, lat, lon, accuracy, gpsMps)
    }

    /** 同じ電車をもう一度選ぶと、自動選択に戻る。 */
    fun togglePin(id: String) {
        pinned = if (pinned == id) null else id
    }

    fun snapshot(now: Long, elapsed: Double, allowed: Boolean, permitted: Boolean, settings: WalkSettings): Snapshot {
        val live = fromOdpt && allowed && delaysAt.let { it != null && elapsed - it < 180 }
        val here = fixAt.let { it != null && elapsed - it < 60 }
        val current = speed.currentKmh(elapsed)
        val trains = service?.let { upcomingTrains(timetable, if (live) delays else emptyMap(), it, now) }.orEmpty()
        if (trains.none { it.id == pinned }) pinned = null
        val route = if (here) route(settings) else null
        val plan = if (route != null && trains.isNotEmpty()) {
            Pace.plan(Pace.meters(lat, lon, stop.lat, stop.lon), trains, now, settings, current, pinned, lastTarget, route.meters)
        } else null
        if (plan != null) lastTarget = plan.target?.train?.id
        return Snapshot(
            now, trains, plan, live, current, speed.walkingAverageKmh, pinned,
            when {
                service == null -> "時刻表を取得中…"
                timetable.isEmpty() -> error ?: "この駅の時刻表がありません"
                trains.isEmpty() -> "本日の電車は終了しました"
                !permitted -> "位置情報を許可してください"
                !here -> "現在地を測位中…"
                plan?.target == null -> "表示中の電車には間に合いません"
                else -> null
            },
            route,
        )
    }
}

/** 設定の保存と、よく使う駅の読み込み */
object Store {
    private val json = Json { ignoreUnknownKeys = true }
    fun stopToJson(stop: Stop) = json.encodeToString(Stop.serializer(), stop)
    fun stop(text: String): Stop? = runCatching { json.decodeFromString(Stop.serializer(), text) }.getOrNull()
    fun stops(text: String): List<Stop> = runCatching { json.decodeFromString(ListSerializer(Stop.serializer()), text) }.getOrDefault(emptyList())
    fun walkToJson(walk: WalkSettings) = json.encodeToString(WalkSettings.serializer(), walk)
    fun walk(text: String): WalkSettings? = runCatching { json.decodeFromString(WalkSettings.serializer(), text) }.getOrNull()
}
