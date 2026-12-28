package com.bluestar714.denten.shared

import android.content.Context
import denten.*
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Repository(private val context: Context) {
    private val token = BuildConfig.ODPT_TOKEN
    private val cache = File(context.cacheDir, "odpt")
    private val prefs = context.getSharedPreferences("denten", Context.MODE_PRIVATE)
    private var railways: List<Railway>? = null
    private var locations: Map<String, Pair<Double, Double>>? = null

    fun now() = System.currentTimeMillis() / 1000
    fun odptAllowed() = odptAllowed(token, BuildConfig.ODPT_UNTIL, now())

    /** 利用期間が過ぎたら、保存した ODPT のデータを消す。 */
    fun purgeIfExpired() {
        if (!odptAllowed()) {
            cache.deleteRecursively()
            railways = null
            locations = null
        }
    }

    // 例外の文言には URL(=トークン)が入り得るので、そのまま外に出さない。
    private fun get(url: String): String {
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            try {
                val code = c.responseCode
                if (code != 200) throw IOException("HTTP $code")
                return c.inputStream.bufferedReader().readText()
            } finally {
                c.disconnect()
            }
        } catch (e: IOException) {
            throw IOException(e.message?.takeIf { it.startsWith("HTTP ") } ?: "通信できません")
        }
    }

    /** 1日1回だけ取得する。正しく解析できた応答だけを保存する。 */
    private fun <T> daily(name: String, url: String, parse: (String) -> T): T {
        val day = serviceDate(now()).iso
        val file = File(cache, "$name-$day.json")
        if (file.exists()) runCatching { return parse(file.readText()) }
        val text = get(url)
        val value = parse(text)
        cache.mkdirs()
        cache.listFiles()?.filter { !it.name.endsWith("-$day.json") }?.forEach { it.delete() }
        file.writeText(text)
        return value
    }

    private fun checkAllowed() {
        if (!odptAllowed()) throw IOException("ODPT の利用期間外です")
    }

    suspend fun railways(): List<Railway> = withContext(Dispatchers.IO) {
        checkAllowed()
        railways ?: daily("railways", Odpt.railwaysUrl(token), Odpt::parseRailways).also { railways = it }
    }

    private suspend fun locations() = withContext(Dispatchers.IO) {
        checkAllowed()
        locations ?: daily("stations", Odpt.stationsUrl(token), Odpt::parseLocations).also { locations = it }
    }

    /** 現在地は外部に送らず、端末内で距離を計算する。 */
    suspend fun nearby(lat: Double, lon: Double): List<Nearby> {
        val r = railways()
        val l = locations()
        return withContext(Dispatchers.Default) { Odpt.nearby(lat, lon, r, l) }
    }

    suspend fun makeStop(railway: Railway, station: StationRef, direction: DirectionRef): Stop = withContext(Dispatchers.IO) {
        val (lat, lon) = locations()[station.id] ?: throw IOException("駅の位置が分かりません")
        Stop(railway.id, railway.title, railway.color, station.id, station.title, direction.id, direction.title, lat, lon)
    }

    suspend fun odptTimetable(stop: Stop, date: Date): List<Departure> {
        val names = railways()
        return withContext(Dispatchers.IO) {
            daily("tt-${stop.station}-${stop.direction.substringAfter(':')}", Odpt.timetableUrl(stop, token)) {
                Odpt.parseTimetable(it, date, names).ifEmpty { throw IOException("時刻表がありません") }
            }
        }
    }

    suspend fun delays(stop: Stop): Map<String, Int> =
        withContext(Dispatchers.IO) { checkAllowed(); Odpt.parseDelays(get(Odpt.trainsUrl(stop, token))) }

    suspend fun info(stop: Stop): LineInfo? =
        withContext(Dispatchers.IO) { checkAllowed(); Odpt.parseInfo(get(Odpt.infoUrl(token)), stop.railway) }

    /** personal/stations.json に書いた、よく使う駅 */
    val favorites: List<Stop> by lazy { runCatching { Store.stops(asset("stations.json")) }.getOrDefault(emptyList()) }

    private fun asset(path: String) = context.assets.open(path).bufferedReader().use { it.readText() }

    fun localTimetable(stop: Stop, date: Date): List<Departure> {
        val file = favorites.firstOrNull { it.station == stop.station && it.direction == stop.direction }?.timetable
        if (file.isNullOrEmpty()) return emptyList()
        return runCatching { parseTextTimetable(asset("tt/$file"), isHolidaySchedule(date)) }.getOrDefault(emptyList())
    }

    /** 駅の周辺の歩行空間データ。無ければ null */
    suspend fun network(stop: Stop): WalkNetwork? = withContext(Dispatchers.Default) {
        runCatching {
            WalkNetwork.areas(asset("walk/index.txt"), stop.lat, stop.lon)
                .firstNotNullOfOrNull { WalkNetwork.parse(asset("walk/$it.txt"), stop.lat, stop.lon) }
        }.getOrNull()
    }

    var stop: Stop?
        get() = prefs.getString("stop", null)?.let(Store::stop)
        set(v) = prefs.edit().putString("stop", v?.let(Store::stopToJson)).apply()

    var settings: WalkSettings
        get() = prefs.getString("walk", null)?.let(Store::walk) ?: WalkSettings()
        set(v) = prefs.edit().putString("walk", Store.walkToJson(v)).apply()
}
