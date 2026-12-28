package denten

import kotlin.math.roundToInt
import kotlin.math.roundToLong

// ---- 4機種で共通の文言と色 ----
fun Level.title() = when (this) {
    Level.ARRIVED -> "駅に着きました"
    Level.RELAX -> "ゆっくりでOK"
    Level.NORMAL -> "いつものペース"
    Level.BRISK -> "早歩き"
    Level.RUN -> "走れば間に合う"
    Level.MISS -> "間に合わない"
}

/** 電車の一覧に出す短い文言 */
fun Level.short() = if (this == Level.ARRIVED) "乗れます" else title()

fun Level.argb(): Long = when (this) {
    Level.ARRIVED, Level.RELAX -> 0xFF5AB0FF
    Level.NORMAL -> 0xFF5FD38D
    Level.BRISK -> 0xFFFFB454
    Level.RUN -> 0xFFFF6B5E
    Level.MISS -> 0xFF9AA7B5
}

/** 必要な速さの数字を出す意味があるか */
fun Level.hasPace() = this != Level.ARRIVED && this != Level.MISS

/** いま利用者がすべきこと */
fun Plan.advice(): String {
    val t = target ?: return ""
    if (t.level == Level.ARRIVED) return "ホームへ"
    return when (hint) {
        Hint.FASTER -> "もう少し速く"
        Hint.KEEP -> "このペースで"
        Hint.EASE -> "ゆるめてOK"
        Hint.NONE, Hint.STOPPED -> if (leaveInSec >= 60) "あと${leaveInSec / 60}分は待てます" else "いま出発"
    }
}

fun decimal(v: Double, digits: Int): String {
    var scale = 1L
    repeat(digits) { scale *= 10 }
    val n = (v * scale).roundToLong()
    return "${n / scale}.${(n % scale).toString().padStart(digits, '0')}"
}
fun kmh(v: Double) = decimal(v, 1)
fun distance(m: Double) = if (m < 995) "${(m / 10).roundToInt() * 10}m" else "${decimal(m / 1000, 1)}km"
fun Train.label() = (if (type.isEmpty()) "" else "$type・") + dest + "行"
fun Train.delayLabel(): String? = delaySec?.let { if (it < 60) "定刻" else "+${it / 60}分" }
fun Train.isLate() = (delaySec ?: 0) >= 60
fun countdown(sec: Long) = if (sec < 60) "まもなく" else "あと${sec / 60}分"
/** 遅れを含めた発車までの時間 */
fun Train.wait(now: Long) = countdown(departAt - now)

const val CREDIT = "歩行経路: 歩行空間ネットワークデータ(国土交通省)を加工して作成。通行できるとは限りません。現地の標識に従ってください。\n" +
    "鉄道: 公共交通オープンデータセンター。公共交通事業者により提供されたデータを元にしていますが、" +
    "正確性・完全性は保証されません。表示内容を事業者へ問い合わせないでください。\n" +
    "使い方・プライバシーポリシー: bluestar714.github.io/Denten-App\n" +
    "お問い合わせ: github.com/bluestar714/Denten-App/issues"
