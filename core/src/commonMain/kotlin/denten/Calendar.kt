package denten

/** 日付。端末のタイムゾーンに左右されないよう、常に日本時間で計算する。 */
data class Date(val year: Int, val month: Int, val day: Int) {
    val iso: String get() = "${year.toString().padStart(4, '0')}-${two(month)}-${two(day)}"

    val epochDay: Long
        get() {
            val y = if (month <= 2) year - 1 else year
            val era = y.floorDiv(400)
            val yoe = y - era * 400
            val doy = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
            return era * 146097L + (yoe * 365 + yoe / 4 - yoe / 100 + doy) - 719468
        }

    /** 0 = 日曜 */
    val weekday: Int get() = (epochDay + 4).mod(7L).toInt()

    fun plus(days: Int) = ofEpochDay(epochDay + days)

    companion object {
        fun ofEpochDay(epochDay: Long): Date {
            val z = epochDay + 719468
            val era = z.floorDiv(146097L)
            val doe = (z - era * 146097).toInt()
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val month = if (mp < 10) mp + 3 else mp - 9
            return Date((yoe + era * 400).toInt() + (if (month <= 2) 1 else 0), month, doy - (153 * mp + 2) / 5 + 1)
        }
    }
}

internal fun two(n: Int) = n.toString().padStart(2, '0')

private const val JST = 9 * 3600L
const val DAY_START_HOUR = 4

fun jstDate(epochSec: Long): Date = Date.ofEpochDay((epochSec + JST).floorDiv(86400L))
fun jstClock(epochSec: Long): String {
    val s = (epochSec + JST).mod(86400L).toInt()
    return "${two(s / 3600)}:${two(s / 60 % 60)}"
}

/** 終電は日付をまたぐので、4:00 までは前日のダイヤとして扱う。 */
fun serviceDate(epochSec: Long): Date = jstDate(epochSec - DAY_START_HOUR * 3600)
fun serviceEpoch(date: Date, minute: Int): Long = date.epochDay * 86400 - JST + minute * 60L

/** 振替休日・国民の休日を除いた祝日(2022年以降の祝日法) */
private fun baseHoliday(d: Date): Boolean {
    val monday = d.weekday == 1
    val nth = (d.day - 1) / 7 + 1
    val k = d.year - 1980
    return when (d.month) {
        1 -> d.day == 1 || (monday && nth == 2)
        2 -> d.day == 11 || d.day == 23
        3 -> d.day == (20.8431 + 0.242194 * k).toInt() - k / 4
        4 -> d.day == 29
        5 -> d.day in 3..5
        7 -> monday && nth == 3
        8 -> d.day == 11
        9 -> (monday && nth == 3) || d.day == (23.2488 + 0.242194 * k).toInt() - k / 4
        10 -> monday && nth == 2
        11 -> d.day == 3 || d.day == 23
        else -> false
    }
}

fun isJapaneseHoliday(d: Date): Boolean {
    if (baseHoliday(d)) return true
    var p = d.plus(-1)
    while (baseHoliday(p)) {
        if (p.weekday == 0) return true // 振替休日
        p = p.plus(-1)
    }
    return d.weekday != 0 && baseHoliday(d.plus(-1)) && baseHoliday(d.plus(1)) // 国民の休日
}

/** 年末年始は平日でも土休日ダイヤで動く(JR東日本の例年の扱い)。 */
private val YEAR_END = setOf("12-30", "12-31", "01-02", "01-03")

fun isHolidaySchedule(d: Date): Boolean =
    d.weekday == 0 || d.weekday == 6 || isJapaneseHoliday(d) || d.iso.substring(5) in YEAR_END

/** ODPT を使ってよいか。until は利用できる最終日(YYYY-MM-DD)。 */
fun odptAllowed(token: String, until: String, epochSec: Long): Boolean =
    token.isNotEmpty() && Regex("""\d{4}-\d{2}-\d{2}""").matches(until) && jstDate(epochSec).iso <= until
