package denten

import kotlinx.serialization.json.*

data class StationRef(val id: String, val title: String)
data class DirectionRef(val id: String, val title: String)
data class Railway(
    val id: String,
    val title: String,
    val color: String,
    val stations: List<StationRef>,
    val directions: List<DirectionRef>,
)

/** 現在地の近くの駅。同じ駅でも路線ごとに分かれる。 */
data class Nearby(val railway: Railway, val station: StationRef, val meters: Double)

data class LineInfo(val abnormal: Boolean, val notice: Boolean, val text: String)

/** 公共交通オープンデータセンターの API。通信は各 OS 側で行い、ここでは URL と解析だけを扱う。 */
object Odpt {
    private const val BASE = "https://api-challenge.odpt.org/api/v4/"
    const val OPERATOR = "odpt.Operator:JR-East"

    // URL にはトークンが含まれるので、ログやエラー表示に出さないこと。
    private fun url(type: String, query: String, token: String) = "$BASE$type?$query&acl:consumerKey=$token"
    fun railwaysUrl(token: String) = url("odpt:Railway", "odpt:operator=$OPERATOR", token)
    fun stationsUrl(token: String) = url("odpt:Station", "odpt:operator=$OPERATOR", token)
    fun timetableUrl(stop: Stop, token: String) =
        url("odpt:StationTimetable", "odpt:station=${stop.station}&odpt:railDirection=${stop.direction}", token)
    fun trainsUrl(stop: Stop, token: String) = url("odpt:Train", "odpt:railway=${stop.railway}", token)
    fun infoUrl(token: String) = url("odpt:TrainInformation", "odpt:operator=odpt.Operator:jre-is", token)

    private fun JsonElement?.str(): String = (this as? JsonPrimitive)?.contentOrNull ?: ""
    private fun JsonElement?.ja(): String = if (this is JsonObject) this["ja"].str() else str()
    private fun objects(json: String): List<JsonObject> = Json.parseToJsonElement(json).jsonArray.map { it.jsonObject }
    private fun last(id: String) = id.substringAfterLast('.').substringAfterLast(':')

    private val directionNames = mapOf(
        "Northbound" to "北行", "Southbound" to "南行", "Eastbound" to "東行", "Westbound" to "西行",
        "Inbound" to "上り", "Outbound" to "下り", "InnerLoop" to "内回り", "OuterLoop" to "外回り",
    )

    @Throws(Exception::class) // Swift から捕捉できるようにする
    fun parseRailways(json: String): List<Railway> = objects(json).mapNotNull { o ->
        val stations = (o["odpt:stationOrder"] as? JsonArray).orEmpty().map { it.jsonObject }
            .sortedBy { it["odpt:index"].str().toIntOrNull() ?: 0 }
            .map { StationRef(it["odpt:station"].str(), it["odpt:stationTitle"].ja()) }
            .filter { it.id.isNotEmpty() }
        if (stations.size < 2) return@mapNotNull null // 駅の情報が無い路線は選べない
        fun direction(key: String, end: StationRef): DirectionRef? {
            val id = o[key].str().ifEmpty { return null }
            val name = directionNames[last(id)] ?: last(id)
            return DirectionRef(id, if (last(id).endsWith("Loop")) name else "${end.title}方面($name)")
        }
        Railway(
            o["owl:sameAs"].str(),
            o["odpt:railwayTitle"].ja().ifEmpty { o["dc:title"].str() },
            o["odpt:color"].str().ifEmpty { "#808080" },
            stations,
            listOfNotNull(
                direction("odpt:ascendingRailDirection", stations.last()),
                direction("odpt:descendingRailDirection", stations.first()),
            ),
        )
    }.sortedBy { it.title }

    /** 駅 ID ごとの緯度・経度 */
    @Throws(Exception::class)
    fun parseLocations(json: String): Map<String, Pair<Double, Double>> = objects(json).mapNotNull {
        val lat = it["geo:lat"].str().toDoubleOrNull()
        val lon = it["geo:long"].str().toDoubleOrNull()
        if (lat != null && lon != null) it["owl:sameAs"].str() to (lat to lon) else null
    }.toMap()

    fun nearby(
        lat: Double, lon: Double, railways: List<Railway>, locations: Map<String, Pair<Double, Double>>,
        radius: Double = 3000.0, limit: Int = 8,
    ): List<Nearby> = railways.flatMap { r ->
        r.stations.mapNotNull { s -> locations[s.id]?.let { Nearby(r, s, Pace.meters(lat, lon, it.first, it.second)) } }
    }.filter { it.meters <= radius }.sortedBy { it.meters }.take(limit)

    private fun calendarRank(calendar: String, date: Date): Int {
        val order = when {
            !isHolidaySchedule(date) -> listOf("Weekday")
            date.weekday == 6 && !isJapaneseHoliday(date) -> listOf("Saturday", "SaturdayHoliday")
            else -> listOf("Holiday", "Sunday", "SaturdayHoliday")
        }
        return order.indexOf(last(calendar))
    }

    // JR東日本の路線一覧に無い直通先
    private val extraStations = mapOf("ShinKiba" to "新木場", "Ebina" to "海老名", "IzukyuShimoda" to "伊豆急下田")
    private val typeNames = mapOf(
        "Rapid" to "快速", "CommuterRapid" to "通勤快速", "SpecialRapid" to "特別快速",
        "CommuterSpecialRapid" to "通勤特快", "LimitedExpress" to "特急",
    )

    @Throws(Exception::class)
    fun parseTimetable(json: String, date: Date, railways: List<Railway>): List<Departure> {
        val names = extraStations + railways.flatMap { it.stations }.associate { last(it.id) to it.title }
        val table = objects(json).map { it to calendarRank(it["odpt:calendar"].str(), date) }
            .filter { it.second >= 0 }.minByOrNull { it.second }?.first ?: return emptyList()
        return (table["odpt:stationTimetableObject"] as? JsonArray).orEmpty().map { it.jsonObject }.mapNotNull { o ->
            val time = o["odpt:departureTime"].str().split(':').mapNotNull { it.toIntOrNull() }
            if (time.size != 2) return@mapNotNull null // 当駅止まり
            val dest = ((o["odpt:destinationStation"] as? JsonArray)?.firstOrNull()).str()
            Departure(
                (if (time[0] < DAY_START_HOUR) time[0] + 24 else time[0]) * 60 + time[1],
                names[last(dest)] ?: last(dest),
                typeNames[last(o["odpt:trainType"].str())] ?: "",
                o["odpt:trainNumber"].str(),
            )
        }.sortedBy { it.minute }
    }

    /** 列車番号ごとの遅れ(秒) */
    @Throws(Exception::class)
    fun parseDelays(json: String): Map<String, Int> = objects(json).mapNotNull { o ->
        val delay = o["odpt:delay"].str().toIntOrNull() ?: return@mapNotNull null
        o["odpt:trainNumber"].str().takeIf { it.isNotEmpty() }?.let { it to maxOf(0, delay) }
    }.toMap()

    @Throws(Exception::class)
    fun parseInfo(json: String, railway: String): LineInfo? =
        objects(json).firstOrNull { it["odpt:railway"].str() == railway }?.let { o ->
            val status = o["odpt:trainInformationStatus"].ja()
            val text = o["odpt:trainInformationText"].ja()
            val notice = status == "お知らせ"
            val s = status.ifEmpty { text }
            LineInfo(!notice && s.isNotEmpty() && "平常" !in s, notice, listOf(status, text).filter { it.isNotEmpty() }.joinToString(" "))
        }
}
