package denten

import kotlinx.serialization.Serializable

/** 利用者が選んだ「駅・路線・方向」。 */
@Serializable
data class Stop(
    val railway: String,
    val railwayTitle: String,
    val color: String,
    val station: String,
    val stationTitle: String,
    val direction: String,
    val directionTitle: String,
    val lat: Double,
    val lon: Double,
    /** 手入力の時刻表ファイル名。無ければ空 */
    val timetable: String = "",
)

/** minute は運行日 0:00 からの分(深夜は 24 時以降)。 */
data class Departure(val minute: Int, val dest: String, val type: String = "", val train: String = "")

/** 手入力の時刻表。書式は M5Stack 版(Denten)と同じ。壊れた項目は読み飛ばす。 */
fun parseTextTimetable(text: String, holiday: Boolean): List<Departure> {
    val out = mutableListOf<Departure>()
    var dest = ""
    var inSection = false
    for (raw in text.lines()) {
        val line = raw.substringBefore('#').trim()
        if (line.isEmpty()) continue
        if (line.startsWith("[")) {
            inSection = line == if (holiday) "[holiday]" else "[weekday]"
            continue
        }
        val key = line.substringBefore(':', "").trim()
        val rest = line.substringAfter(':', "").trim()
        if (key == "dest") {
            dest = rest
            continue
        }
        val hour = key.toIntOrNull()?.takeIf { it in 0..27 } ?: continue
        if (!inSection) continue
        for (token in rest.split(' ', '\t').filter { it.isNotEmpty() }) {
            val minute = token.substringBefore('/').toIntOrNull()?.takeIf { it in 0..59 } ?: continue
            val label = token.substringAfter('/', dest)
            out += Departure(
                (if (hour < DAY_START_HOUR) hour + 24 else hour) * 60 + minute,
                dest = label.substringAfter('・'),
                type = label.substringBefore('・', ""),
            )
        }
    }
    return out.sortedBy { it.minute }
}

/** 発車予定の列車。delaySec は不明なら null。 */
data class Train(
    val id: String,
    val scheduledAt: Long,
    val delaySec: Int?,
    val dest: String,
    val type: String,
) {
    val departAt: Long get() = scheduledAt + (delaySec ?: 0)
    val clock: String get() = jstClock(scheduledAt)
}

fun upcomingTrains(
    timetable: List<Departure>,
    delays: Map<String, Int>,
    service: Date,
    now: Long,
    limit: Int = 12,
): List<Train> = timetable.map {
    val at = serviceEpoch(service, it.minute)
    Train("$at|${it.train}|${it.type}|${it.dest}", at, delays[it.train].takeIf { _ -> it.train.isNotEmpty() }, it.dest, it.type)
}.filter { it.departAt >= now }.sortedBy { it.departAt }.take(limit)
