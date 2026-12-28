package denten

import kotlin.math.abs
import kotlin.test.*

class CoreTest {
    private val noon = serviceEpoch(Date(2026, 12, 25), 12 * 60)

    @Test fun dates() {
        assertEquals(Date(2026, 12, 26), jstDate(1798279200)) // 2026-12-26 19:00 JST
        assertEquals("19:00", jstClock(1798279200))
        assertEquals(4, Date(2026, 12, 24).weekday)
        for (d in -800000L..800000L step 997) assertEquals(d, Date.ofEpochDay(d).epochDay)
        val late = serviceEpoch(Date(2026, 12, 31), 24 * 60 + 30)
        assertEquals(Date(2027, 1, 1), jstDate(late))
        assertEquals(Date(2026, 12, 31), serviceDate(late))
    }

    @Test fun holidays() {
        listOf(Date(2026, 5, 6), Date(2026, 9, 22), Date(2027, 3, 22), Date(2027, 1, 11)).forEach { assertTrue(isJapaneseHoliday(it), it.iso) }
        assertFalse(isJapaneseHoliday(Date(2026, 5, 7)))
        assertEquals(18, (0..364).count { isJapaneseHoliday(Date(2026, 1, 1).plus(it)) })
        assertTrue(isHolidaySchedule(Date(2026, 12, 30)))
        assertFalse(isHolidaySchedule(Date(2026, 12, 28)))
    }

    @Test fun period() {
        val lastDay = serviceEpoch(Date(2027, 3, 12), 23 * 60 + 59)
        assertTrue(odptAllowed("t", "2027-03-12", lastDay))
        assertFalse(odptAllowed("t", "2027-03-12", lastDay + 60))
        assertFalse(odptAllowed("", "2027-03-12", lastDay))
        assertFalse(odptAllowed("t", "2027/03/12", 0))
    }

    @Test fun textTimetable() {
        val t = "dest: 大船 # 既定\r\n[weekday]\r\n5: 30 02/快速・蒲田 xx 61\n0: 10\n[holiday]\n5: 11"
        val w = parseTextTimetable(t, false)
        assertEquals(listOf(302, 330, 1450), w.map { it.minute })
        assertEquals(Departure(302, "蒲田", "快速"), w[0])
        assertEquals("大船", w[1].dest)
        assertEquals(1, parseTextTimetable(t, true).size)
    }

    private val railways = """[{"owl:sameAs":"odpt.Railway:JR-East.A","odpt:railwayTitle":{"ja":"A線"},"odpt:color":"#00AC84",
        "odpt:ascendingRailDirection":"odpt.RailDirection:Northbound","odpt:descendingRailDirection":"odpt.RailDirection:Southbound",
        "odpt:stationOrder":[{"odpt:index":2,"odpt:station":"odpt.Station:JR-East.A.Kita","odpt:stationTitle":{"ja":"北"}},
        {"odpt:index":1,"odpt:station":"odpt.Station:JR-East.A.Minami","odpt:stationTitle":{"ja":"南"}}]},
        {"owl:sameAs":"odpt.Railway:JR-East.B","dc:title":"B線","odpt:stationOrder":[]}]"""

    @Test fun odpt() {
        val r = Odpt.parseRailways(railways)
        assertEquals(1, r.size)
        assertEquals(listOf("北方面(北行)", "南方面(南行)"), r[0].directions.map { it.title })
        val at = Odpt.parseLocations("""[{"owl:sameAs":"odpt.Station:JR-East.A.Kita","geo:lat":35.01,"geo:long":139.0},
            {"owl:sameAs":"odpt.Station:JR-East.A.Minami","geo:lat":35.001,"geo:long":139.0},{"owl:sameAs":"x"}]""")
        assertEquals(2, at.size)
        assertEquals(listOf("南", "北"), Odpt.nearby(35.0, 139.0, r, at).map { it.station.title })
        assertEquals(1, Odpt.nearby(35.0, 139.0, r, at, radius = 500.0).size)
        val json = """[{"odpt:calendar":"odpt.Calendar:SaturdayHoliday","odpt:stationTimetableObject":[{"odpt:departureTime":"09:00"}]},
            {"odpt:calendar":"odpt.Calendar:Weekday","odpt:stationTimetableObject":[
            {"odpt:departureTime":"00:12","odpt:trainNumber":"2","odpt:destinationStation":["odpt.Station:TWR.Rinkai.ShinKiba"]},
            {"odpt:arrivalTime":"10:00"},
            {"odpt:departureTime":"23:58","odpt:trainNumber":"1","odpt:trainType":"odpt.TrainType:JR-East.Rapid","odpt:destinationStation":["odpt.Station:JR-East.A.Kita"]}]}]"""
        val t = Odpt.parseTimetable(json, Date(2026, 12, 25), r)
        assertEquals(listOf(Departure(1438, "北", "快速", "1"), Departure(1452, "新木場", "", "2")), t)
        assertEquals(1, Odpt.parseTimetable(json, Date(2026, 12, 26), r).size)
        assertEquals(mapOf("1" to 120), Odpt.parseDelays("""[{"odpt:trainNumber":"1","odpt:delay":120},{"odpt:trainNumber":"2"}]"""))
        val info = """[{"odpt:railway":"X","odpt:trainInformationStatus":{"ja":"お知らせ"},"odpt:trainInformationText":{"ja":"工事"}},
            {"odpt:railway":"Y","odpt:trainInformationText":{"ja":"平常運転"}},{"odpt:railway":"Z","odpt:trainInformationStatus":{"ja":"遅延"}}]"""
        assertEquals(LineInfo(false, true, "お知らせ 工事"), Odpt.parseInfo(info, "X"))
        assertFalse(Odpt.parseInfo(info, "Y")!!.abnormal)
        assertTrue(Odpt.parseInfo(info, "Z")!!.abnormal)
        assertNull(Odpt.parseInfo(info, "W"))
        assertFails { Odpt.parseDelays("Invalid acl:consumerKey.") }
    }

    private fun trains(vararg min: Int, delays: Map<String, Int> = emptyMap()) =
        upcomingTrains(min.map { Departure(12 * 60 + it, "北", train = "$it") }, delays, Date(2026, 12, 25), noon)

    @Test fun delayedTrainStaysListed() {
        val t = upcomingTrains(listOf(Departure(715, "北", train = "a"), Departure(716, "北", train = "b")), mapOf("a" to 600), Date(2026, 12, 25), noon)
        assertEquals(1, t.size)
        assertEquals(noon + 300, t[0].departAt)
    }

    // 直線 500m x 1.2 = 600m、ホームまで 60 秒、普段 4.8km/h(=7.5分)
    private val s = WalkSettings(4.8, 60, 1.2)
    private fun plan(t: List<Train>, now: Long = noon, m: Double = 500.0, v: Double? = null, pin: String? = null, prev: String? = null) =
        Pace.plan(m, t, now, s, v, pin, prev)

    @Test fun levels() {
        val p = plan(trains(1, 3, 5, 7, 9, 20))
        assertEquals(listOf(Level.MISS, Level.MISS, Level.RUN, Level.BRISK, Level.NORMAL, Level.RELAX), p.options.map { it.level })
        assertTrue(abs(p.options[4].requiredKmh - 4.5) < 1e-6)
        assertEquals(p.options[3], p.target) // 走らずに間に合う最初の電車
        assertEquals(p.options[2], p.runFor)
        assertEquals(-90, p.leaveInSec)
        assertEquals(600.0, p.walkMeters)
    }

    @Test fun pinAndSticky() {
        val t = trains(5, 7, 9)
        assertEquals(t[0], plan(t, pin = t[0].id).target!!.train)
        assertEquals(t[1], plan(trains(1, 7, 9), pin = trains(1)[0].id).target!!.train) // 間に合わない指定は無効
        // 早歩きの上限をわずかに超えても、直前の目標は維持する
        assertEquals(t[2], plan(t, now = noon + 30).target!!.train)
        assertEquals(t[1], plan(t, now = noon + 30, prev = t[1].id).target!!.train)
        assertEquals(t[2], plan(t, now = noon + 60, prev = t[1].id).target!!.train)
        assertNull(plan(trains(1)).target)
    }

    @Test fun hints() {
        val t = trains(9)
        assertEquals(Hint.NONE, plan(t).hint)
        assertEquals(Hint.STOPPED, plan(t, v = 0.3).hint)
        assertEquals(Hint.FASTER, plan(t, v = 4.0).hint)
        assertEquals(Hint.KEEP, plan(t, v = 4.5).hint)
        assertEquals(Hint.EASE, plan(t, v = 6.0).hint)
    }

    @Test fun arrived() {
        val p = plan(trains(0, 1), now = noon + 10, m = 40.0, v = 4.0)
        assertEquals(Level.ARRIVED, p.target!!.level)
        assertEquals(Hint.NONE, p.hint)
        assertEquals(noon + 60, p.target!!.train.departAt)
    }

    @Test fun distanceAndSpeed() {
        assertTrue(abs(Pace.meters(35.0, 139.0, 35.001, 139.0) - 111.2) < 0.2)
        val v = SpeedTracker()
        // 毎秒約 1.33m 北へ(4.8km/h)
        for (i in 0..130) v.add(i.toDouble(), 35.0 + i * 1.3333 / 111195, 139.0, 5.0, null)
        assertTrue(abs(v.currentKmh(130.0)!! - 4.8) < 0.05)
        assertTrue(abs(v.walkingAverageKmh!! - 4.8) < 0.15)
        assertNull(v.currentKmh(150.0))
        v.add(131.0, 36.0, 139.0, 500.0, null) // 精度の悪い位置は無視
        assertTrue(v.currentKmh(131.0)!! < 5)
    }

    @Test fun session() {
        val stop = Stop("r", "R", "#0", "s", "S", "d", "D", 35.0045, 139.0) // 約500m 北
        val day = Date(2026, 12, 25)
        val x = Session(stop)
        fun snap(at: Long, e: Double, allowed: Boolean = true) = x.snapshot(at, e, allowed, true, s)
        assertEquals("時刻表を取得中…", snap(noon, 0.0).problem)
        assertTrue(x.needsTimetable(day, true))
        val table = listOf(Departure(729, "北", train = "a"), Departure(740, "北", train = "b"))
        x.setTimetable(day, table, emptyList(), null)
        assertFalse(x.needsTimetable(day, true))
        assertTrue(x.needsTimetable(day, false)) // 期限が切れたら手入力へ
        assertTrue(x.needsTimetable(day.plus(1), true))
        assertEquals("現在地を測位中…", snap(noon, 0.0).problem)
        x.addFix(1.0, 35.0, 139.0, 5.0, 0.0)
        x.setDelays(mapOf("a" to 120), 1.0)
        val a = snap(noon, 2.0)
        assertNull(a.problem)
        assertTrue(a.live)
        assertEquals("+2分", a.plan!!.target!!.train.delayLabel())
        assertFalse(snap(noon, 2.0, allowed = false).live)
        x.togglePin(a.trains[1].id)
        assertEquals(a.trains[1].id, snap(noon, 2.0).plan!!.target!!.train.id)
        x.togglePin(a.trains[1].id)
        assertEquals("a", table[0].train)
        assertEquals(a.trains[0].id, snap(noon, 2.0).plan!!.target!!.train.id)
        assertNull(snap(noon, 70.0).plan) // 古い位置は使わない
        x.setTimetable(day, null, emptyList(), "HTTP 403")
        assertEquals("HTTP 403", snap(noon, 2.0).problem)
        assertEquals(stop, Store.stop(Store.stopToJson(stop)))
        assertNull(Store.stop("x"))
    }

    @Test fun format() {
        assertEquals("4.8", kmh(4.8))
        assertEquals("10.0", kmh(9.96))
        assertEquals("1.05", decimal(1.05, 2))
        assertEquals("670m", distance(674.0))
        assertEquals("1.0km", distance(996.0))
        assertEquals("まもなく", countdown(59))
    }

    // 駅(35.002,139)へ、東回り(階段)か西回りで行ける小さな道
    //   3 ── 4(駅)── 5      1度 = 111,195m、東西は約 91,100m
    //   │            │
    //   1 ── 0(現在地) ── 2
    private fun net(east: String = "s", link: String = "2 5 $east") = WalkNetwork.parse(
        "6 6 35000000 138997000\n0 3000\n0 0\n0 5000\n2000 0\n2000 3000\n2000 5000\n" +
            "0 1 -\n0 2 t\n1 3 -\n$link\n3 4 -\n5 4 -\n", 35.002, 139.0)!!

    @Test fun walkRoute() {
        val r = net().route(35.0, 139.0, 1.3, false)
        assertEquals(RouteKind.NETWORK, r.kind)
        assertEquals(182.0 + 222 + 182, r.meters, 3.0)
        assertEquals(90.0, r.bearing, 1.0)
        assertEquals(182.0, r.turnInMeters!!, 2.0)
        assertEquals(-90.0, r.turnDegrees, 2.0)
        assertEquals("180m先を左へ", r.guide())
        assertEquals("歩行空間データの経路・信号1か所・階段あり", r.note())
        val sk = r.sketch(90.0) // 東を上にすると、最初は上へ、次に左へ進む
        assertEquals(-1.0, sk.last().east, 0.01)
        assertEquals(1.0, sk.first().east, 0.01)
        assertTrue(sk[1].north > sk[0].north && abs(sk[1].east - sk[0].east) < 0.01)
        val flat = net().route(35.0, 139.0, 1.3, true)
        assertFalse(flat.stairs)
        assertEquals(270.0, flat.bearing, 1.0)
        assertEquals(273.0 + 222 + 273, flat.meters, 3.0)
    }

    @Test fun walkOneWayAndOutside() {
        assertEquals(90.0, net("o").route(35.0, 139.0, 1.3, false).bearing, 1.0)
        assertEquals(270.0, net(link = "5 2 o").route(35.0, 139.0, 1.3, false).bearing, 1.0) // 南向き専用なので西回り
        val out = net().route(34.998, 139.0, 1.3, false)
        assertEquals(RouteKind.PARTIAL, out.kind)
        assertEquals(287.5 * 1.3 + 222 + 182, out.meters, 5.0) // 真北の 0 より、少し先の 2 から入るほうが近い
        assertEquals(RouteKind.STRAIGHT, net().route(35.004, 139.0, 1.3, false).kind)
        assertNull(WalkNetwork.parse("1 0 35000000 139000000\n0 0\n", 35.1, 139.0))
        assertEquals(listOf("a"), WalkNetwork.areas("a 35000000 139000000 35010000 139010000\nb 36000000 139000000 36010000 139010000\n", 35.005, 139.005))
    }

    @Test fun headings() {
        assertEquals(20.0, turnBetween(350.0, 10.0))
        assertEquals(-20.0, turnBetween(10.0, 350.0))
        assertEquals(355.0, smoothHeading(350.0, 10.0), 0.01)
        assertEquals(355.0, smoothHeading(null, -5.0), 0.01)
    }
}
