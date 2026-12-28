package denten

import kotlin.math.*

/** 利用者から見た位置(東・北へ何 m か) */
data class Offset(val east: Double, val north: Double)

enum class RouteKind {
    /** 歩行空間データの道に沿った経路 */
    NETWORK,
    /** データの範囲に入るまでは直線、その先は経路 */
    PARTIAL,
    /** データが無いので、駅への直線の向きだけ */
    STRAIGHT,
}

data class Route(
    val kind: RouteKind,
    val meters: Double,
    /** 現在地から駅までの道筋。先頭は現在地 */
    val path: List<Offset>,
    /** 次に進む方角(北が 0、時計回り) */
    val bearing: Double,
    /** 次に曲がる場所までの距離。曲がらなければ null */
    val turnInMeters: Double?,
    /** 曲がる角度(右が正) */
    val turnDegrees: Double,
    val stairs: Boolean,
    val signals: Int,
)

/** 歩行空間ネットワークデータ(国土交通省)の1地域。形式は tools/walkdata.py を参照。 */
class WalkNetwork private constructor(
    private val lat: DoubleArray,
    private val lon: DoubleArray,
    private val links: List<Link>,
    private val stopLat: Double,
    private val stopLon: Double,
) {
    private class Link(val a: Int, val b: Int, val mark: String, val lat: DoubleArray, val lon: DoubleArray) {
        val along = DoubleArray(lat.size) // 始点からの距離
        val meters: Double

        init {
            for (i in 1 until lat.size) along[i] = along[i - 1] + Pace.meters(lat[i - 1], lon[i - 1], lat[i], lon[i])
            meters = along.last()
        }

        val oneWay get() = 'o' in mark
        fun cost(avoidStairs: Boolean, part: Double = meters) = part + if (avoidStairs && ('s' in mark || 'e' in mark)) STAIR_PENALTY else 0.0
    }

    /** 節点ごとの、駅までの道のりと次に通るリンク */
    private class Tree(val cost: DoubleArray, val next: Array<Link?>)

    private class Snap(val link: Link, val index: Int, val lat: Double, val lon: Double, val away: Double, val along: Double)

    private val byNode: Array<MutableList<Link>> = Array(lat.size) { mutableListOf() }
    private val trees = HashMap<Boolean, Tree>()

    init {
        for (l in links) {
            byNode[l.a] += l
            byNode[l.b] += l
        }
    }

    private fun stopMeters(n: Int) = Pace.meters(lat[n], lon[n], stopLat, stopLon)

    /** 駅から逆向きにたどり、全節点の最短経路を1度だけ求める。 */
    private fun tree(avoidStairs: Boolean) = trees.getOrPut(avoidStairs) {
        val cost = DoubleArray(lat.size) { Double.POSITIVE_INFINITY }
        val next = arrayOfNulls<Link>(lat.size)
        val heap = Heap()
        val nearest = lat.indices.minOf(::stopMeters)
        for (n in lat.indices) if (stopMeters(n) <= nearest + ENTRANCE) { // どちら側の出入口からでも入れるように
            cost[n] = stopMeters(n)
            heap.push(cost[n], n)
        }
        while (true) {
            val (c, n) = heap.pop() ?: break
            if (c > cost[n]) continue
            for (l in byNode[n]) {
                val from = if (l.b == n) l.a else if (l.oneWay) continue else l.b
                val x = c + l.cost(avoidStairs)
                if (x < cost[from]) {
                    cost[from] = x
                    next[from] = l
                    heap.push(x, from)
                }
            }
        }
        Tree(cost, next)
    }

    private fun snap(link: Link, la: Double, lo: Double): Snap {
        val kx = cos(la * PI / 180)
        var best: Snap? = null
        for (i in 1 until link.lat.size) {
            val x1 = (link.lon[i - 1] - lo) * kx
            val y1 = link.lat[i - 1] - la
            val dx = (link.lon[i] - link.lon[i - 1]) * kx
            val dy = link.lat[i] - link.lat[i - 1]
            val d2 = dx * dx + dy * dy
            val t = if (d2 == 0.0) 0.0 else (-(x1 * dx + y1 * dy) / d2).coerceIn(0.0, 1.0)
            val pa = link.lat[i - 1] + dy * t
            val po = link.lon[i - 1] + (link.lon[i] - link.lon[i - 1]) * t
            val away = Pace.meters(la, lo, pa, po)
            if (best == null || away < best.away) best = Snap(link, i, pa, po, away, link.along[i - 1] + (link.along[i] - link.along[i - 1]) * t)
        }
        return best!!
    }

    fun route(la: Double, lo: Double, detour: Double, avoidStairs: Boolean): Route {
        val tree = tree(avoidStairs)
        val path = ArrayList<Pair<Double, Double>>()
        path += la to lo
        var meters: Double
        var node: Int
        val used = ArrayList<Link>()

        val snaps = links.map { snap(it, la, lo) }
        val near = snaps.minOf { it.away }
        val inside = near <= INSIDE
        if (inside) {
            // 最寄りのリンクとほぼ同じ近さのものを比べ、駅まで最も短くなる進み方を選ぶ
            var best = Double.POSITIVE_INFINITY
            var pick: Snap? = null
            var toB = true
            for (s in snaps) if (s.away <= near + SNAP) {
                val b = tree.cost[s.link.b] + s.link.cost(avoidStairs, s.link.meters - s.along) + s.away * 2
                val a = if (s.link.oneWay) Double.POSITIVE_INFINITY else tree.cost[s.link.a] + s.link.cost(avoidStairs, s.along) + s.away * 2
                if (min(a, b) < best) {
                    best = min(a, b)
                    pick = s
                    toB = b <= a
                }
            }
            if (pick == null) return straight(la, lo, stopLat, stopLon, detour)
            val l = pick.link
            path += pick.lat to pick.lon
            if (toB) for (i in pick.index until l.lat.size) path += l.lat[i] to l.lon[i]
            else for (i in pick.index - 1 downTo 0) path += l.lat[i] to l.lon[i]
            meters = pick.away + if (toB) l.meters - pick.along else pick.along
            node = if (toB) l.b else l.a
            used += l
        } else {
            val far = DoubleArray(lat.size) { Pace.meters(la, lo, lat[it], lon[it]) }
            val limit = far.min() + ENTRY
            node = lat.indices.filter { far[it] <= limit }.minBy { far[it] * detour + tree.cost[it] }
            // 駅まで直線で行くほうが近ければ、遠回りしてまでデータの道には乗らない
            if (tree.cost[node].isInfinite() || Pace.meters(la, lo, stopLat, stopLon) <= far[node]) return straight(la, lo, stopLat, stopLon, detour)
            path += lat[node] to lon[node]
            meters = far[node] * detour
        }
        while (true) {
            val l = tree.next[node] ?: break
            val forward = l.a == node
            if (forward) for (i in 1 until l.lat.size) path += l.lat[i] to l.lon[i]
            else for (i in l.lat.size - 2 downTo 0) path += l.lat[i] to l.lon[i]
            node = if (forward) l.b else l.a
            meters += l.meters
            used += l
        }
        path += stopLat to stopLon
        meters += stopMeters(node)
        return build(if (inside) RouteKind.NETWORK else RouteKind.PARTIAL, path, meters, used.any { 's' in it.mark }, used.count { 't' in it.mark })
    }

    private class Heap {
        private val a = ArrayList<Pair<Double, Int>>()
        fun push(c: Double, n: Int) {
            a += c to n
            var i = a.lastIndex
            while (i > 0 && a[(i - 1) / 2].first > a[i].first) {
                val p = (i - 1) / 2
                a[i] = a[p].also { a[p] = a[i] }
                i = p
            }
        }

        fun pop(): Pair<Double, Int>? {
            val top = a.firstOrNull() ?: return null
            val last = a.removeAt(a.lastIndex)
            if (a.isEmpty()) return top
            a[0] = last
            var i = 0
            while (true) {
                var m = i
                for (c in 2 * i + 1..min(2 * i + 2, a.lastIndex)) if (a[c].first < a[m].first) m = c
                if (m == i) return top
                a[i] = a[m].also { a[m] = a[i] }
                i = m
            }
        }
    }

    companion object {
        private const val INSIDE = 40.0 // 道からこれ以上離れていれば、データの範囲外とみなす
        private const val SNAP = 12.0 // GPS の誤差で隣の道に吸い付くのを和らげる
        private const val ENTRY = 120.0 // 広げると、道を無視して奥の地点へ直線で向かってしまう
        private const val ENTRANCE = 60.0
        private const val STATION = 150.0
        private const val STAIR_PENALTY = 400.0
        private const val AHEAD = 20.0
        private const val TURN = 40.0
        private const val WINDOW = 30.0

        /** index.txt から、この地点を含む地域のファイル名を広い順に返す。 */
        fun areas(index: String, lat: Double, lon: Double): List<String> = index.lines().mapNotNull { line ->
            val f = line.split(' ')
            if (f.size != 5) return@mapNotNull null
            val b = f.drop(1).map { it.toInt() / 1e6 }
            f[0].takeIf { lat in b[0] - 0.001..b[2] + 0.001 && lon in b[1] - 0.001..b[3] + 0.001 }
        }

        /** 駅の近くに道のデータが無ければ null */
        fun parse(text: String, stopLat: Double, stopLon: Double): WalkNetwork? {
            val rows = text.split('\n')
            val h = rows[0].split(' ').map { it.toInt() }
            val la = DoubleArray(h[0])
            val lo = DoubleArray(h[0])
            for (i in 0 until h[0]) {
                val r = rows[1 + i]
                val s = r.indexOf(' ')
                la[i] = (r.substring(0, s).toInt() + h[2]) / 1e6
                lo[i] = (r.substring(s + 1).toInt() + h[3]) / 1e6
            }
            if (la.indices.none { Pace.meters(la[it], lo[it], stopLat, stopLon) <= STATION }) return null
            val links = List(h[1]) { k ->
                val f = rows[1 + h[0] + k].split(' ')
                val a = f[0].toInt()
                val b = f[1].toInt()
                val mid = (f.size - 3) / 2
                Link(
                    a, b, f[2],
                    DoubleArray(mid + 2) { if (it == 0) la[a] else if (it > mid) la[b] else (f[1 + it * 2].toInt() + h[2]) / 1e6 },
                    DoubleArray(mid + 2) { if (it == 0) lo[a] else if (it > mid) lo[b] else (f[2 + it * 2].toInt() + h[3]) / 1e6 },
                )
            }
            return WalkNetwork(la, lo, links, stopLat, stopLon)
        }

        fun straight(la: Double, lo: Double, stopLat: Double, stopLon: Double, detour: Double) =
            build(RouteKind.STRAIGHT, listOf(la to lo, stopLat to stopLon), Pace.meters(la, lo, stopLat, stopLon) * detour, false, 0)

        private fun build(kind: RouteKind, points: List<Pair<Double, Double>>, meters: Double, stairs: Boolean, signals: Int): Route {
            val (la, lo) = points[0]
            val m = 6371000 * PI / 180
            val path = ArrayList<Offset>()
            for ((a, o) in points) {
                val p = Offset((o - lo) * m * cos(la * PI / 180), (a - la) * m)
                if (path.isEmpty() || dist(path.last(), p) > 0.5) path += p
            }
            val turn = nextTurn(path)
            return Route(kind, meters, path, direction(path[0], at(path, AHEAD)), turn?.first, turn?.second ?: 0.0, stairs, signals)
        }

        private fun dist(a: Offset, b: Offset) = hypot(b.east - a.east, b.north - a.north)
        private fun direction(a: Offset, b: Offset) = (atan2(b.east - a.east, b.north - a.north) * 180 / PI + 360) % 360

        /** 道筋を s m 進んだ地点 */
        private fun at(p: List<Offset>, s: Double): Offset {
            var rest = max(0.0, s)
            for (i in 1 until p.size) {
                val d = dist(p[i - 1], p[i])
                if (rest <= d) {
                    val t = if (d == 0.0) 0.0 else rest / d
                    return Offset(p[i - 1].east + (p[i].east - p[i - 1].east) * t, p[i - 1].north + (p[i].north - p[i - 1].north) * t)
                }
                rest -= d
            }
            return p.last()
        }

        /** 前後 30m の向きを比べて、最初の曲がり角を探す(横断のための小さなずれは数えない)。角が細かく分かれていれば最も急な点にまとめる。 */
        private fun nextTurn(p: List<Offset>): Pair<Double, Double>? {
            var s = 0.0
            var best: Pair<Double, Double>? = null
            for (i in 1 until p.size - 1) {
                s += dist(p[i - 1], p[i])
                if (best != null && s > best.first + WINDOW) return best
                if (s < 8) continue // 道に乗る前のずれは、曲がり角として扱わない
                val turn = turnBetween(direction(at(p, s - WINDOW), p[i]), direction(p[i], at(p, s + WINDOW)))
                if (abs(turn) >= TURN && (best == null || abs(turn) > abs(best.second))) best = s to turn
            }
            return best
        }
    }
}

/** from から to へ向き直る角度(-180..180、右が正) */
fun turnBetween(from: Double, to: Double): Double = ((to - from) % 360 + 540) % 360 - 180

/** 方位センサーの細かい揺れをならす。 */
fun smoothHeading(previous: Double?, value: Double, weight: Double = 0.25): Double =
    if (previous == null) (value + 360) % 360 else (previous + turnBetween(previous, value) * weight + 360) % 360

/**
 * 略図用の道筋。heading の方角を上にし、全体が -1..1 に収まるようそろえる(north が上)。
 * 先頭が現在地、末尾が駅。
 */
fun Route.sketch(heading: Double): List<Offset> {
    val c = cos(heading * PI / 180)
    val s = sin(heading * PI / 180)
    val p = path.map { Offset(it.east * c - it.north * s, it.east * s + it.north * c) }
    val e0 = p.minOf { it.east }
    val e1 = p.maxOf { it.east }
    val n0 = p.minOf { it.north }
    val n1 = p.maxOf { it.north }
    val half = max(max(e1 - e0, n1 - n0), 20.0) / 2
    return p.map { Offset((it.east - (e0 + e1) / 2) / half, (it.north - (n0 + n1) / 2) / half) }
}

fun Route.guide(): String {
    val t = turnInMeters
    return when {
        kind == RouteKind.STRAIGHT -> "駅はこの方向(直線)"
        t == null -> "道なりに進む"
        else -> (if (t < 15) "すぐ" else "${distance(t)}先を") + when {
            abs(turnDegrees) > 150 -> "折り返す"
            abs(turnDegrees) < 60 -> if (turnDegrees > 0) "斜め右" else "斜め左"
            else -> if (turnDegrees > 0) "右へ" else "左へ"
        }
    }
}

/** 経路の根拠と、途中にあるもの */
fun Route.note(): String = listOfNotNull(
    when (kind) {
        RouteKind.NETWORK -> "歩行空間データの経路"
        RouteKind.PARTIAL -> "途中までは直線の向き"
        RouteKind.STRAIGHT -> "この付近は経路データなし"
    },
    if (signals > 0) "信号${signals}か所" else null,
    if (stairs) "階段あり" else null,
).joinToString("・")
