package denten

import java.io.File
import kotlin.test.*

/** 変換した実データが読めて、常識的な道のりになること */
class WalkDataTest {
    private val dir = File("../walkdata/walk")
    private val index = File(dir, "index.txt").readText()

    @Test fun allAreas() {
        for (line in index.trim().lines()) {
            val f = line.split(' ')
            val rows = File(dir, f[0] + ".txt").readLines()
            val h = rows[0].split(' ').map { it.toInt() }
            assertEquals(1 + h[0] + h[1], rows.size, f[0])
            // 地域の中ほどの節点を駅に見立てる
            val at = rows.subList(1, 1 + h[0]).map { r -> r.split(' ').map { it.toInt() }.let { (it[0] + h[2]) / 1e6 to (it[1] + h[3]) / 1e6 } }
            val (la, lo) = at[h[0] / 2]
            val net = WalkNetwork.parse(rows.joinToString("\n"), la, lo)!!
            val t0 = System.nanoTime()
            val ratios = (0 until h[0] step h[0] / 40 + 1).mapNotNull { i ->
                val r = net.route(at[i].first, at[i].second, 1.3, false)
                val d = Pace.meters(at[i].first, at[i].second, la, lo)
                assertTrue(r.meters >= d - 1, "${f[0]} $i ${r.meters} < $d")
                (r.meters / d).takeIf { d > 200 }
            }.sorted()
            println("${f[0]}: 直線比 中央 ${decimal(ratios[ratios.size / 2], 2)} 最大 ${decimal(ratios.last(), 2)} / ${(System.nanoTime() - t0) / 1000000 / 40.0}ms")
            assertTrue(ratios[ratios.size / 2] in 1.0..1.9, f[0])
        }
    }

    @Test fun akabane() {
        val la = 35.7780
        val lo = 139.7208
        assertEquals("akabane_station", WalkNetwork.areas(index, la, lo).single())
        val net = WalkNetwork.parse(File(dir, "akabane_station.txt").readText(), la, lo)!!
        // 100m 先の交差点を渡るずれではなく、その先の左折を案内する
        val turn = net.route(35.78445, 139.72118, 1.3, false)
        assertEquals(240.0, turn.turnInMeters!!, 15.0)
        assertTrue(turn.turnDegrees < -40)
        for ((a, o) in listOf(35.7850 to 139.7215, 35.7780 to 139.7100, 35.7730 to 139.7230, 35.7900 to 139.7150)) {
            val r = net.route(a, o, 1.3, false)
            println("赤羽 $a,$o ${r.kind} ${r.meters.toInt()}m(直線 ${Pace.meters(a, o, la, lo).toInt()}m) ${r.bearing.toInt()}° ${r.guide()} ${r.note()}")
            assertNotEquals(RouteKind.STRAIGHT, r.kind)
        }
    }
}
