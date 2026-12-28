import CoreLocation
import DentenCore
import SwiftUI

/// 測位と通信を担当する。計算と判定は DentenCore の Session に任せる。
@MainActor
final class PaceModel: NSObject, ObservableObject, @preconcurrency CLLocationManagerDelegate {
    @Published private(set) var stop: Stop?
    @Published private(set) var walk: WalkSettings
    @Published private(set) var snapshot = Snapshot(now: 0, trains: [], plan: nil, live: false, currentKmh: nil, averageKmh: nil, pinned: nil, problem: nil, route: nil)
    @Published private(set) var info: LineInfo?
    @Published private(set) var here: CLLocationCoordinate2D?
    /// 端末が向いている方角(真北が 0)。コンパスが使えないときは歩いている向き
    @Published private(set) var heading: Double?
    @Published private(set) var compassReliable = true
    private var compassAt = Date.distantPast
    @Published private(set) var authorization: CLAuthorizationStatus = .notDetermined

    let repo = Repository()
    private let manager = CLLocationManager()
    private var session: Session?
    private var tasks: [Task<Void, Never>] = []
    private var allowed = false
    var onChange: ((_ before: Option, _ after: Option) -> Void)?

    override init() {
        let d = UserDefaults.standard
        stop = d.string(forKey: "stop").flatMap { Store.shared.stop(text: $0) }
        walk = d.string(forKey: "walk").flatMap { Store.shared.walk(text: $0) } ?? WalkSettings(normalKmh: 4.8, platformSec: 90, detour: 1.3, avoidStairs: false)
        super.init()
        session = stop.map { Session(stop: $0) }
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.activityType = .fitness
        authorization = manager.authorizationStatus
    }

    var permitted: Bool { authorization == .authorizedWhenInUse || authorization == .authorizedAlways }
    private var elapsed: Double { ProcessInfo.processInfo.systemUptime }

    /// 画面が見えている間だけ、測位と通信を行う。
    func start() {
        stopUpdates()
        if authorization == .notDetermined { manager.requestWhenInUseAuthorization() }
        if permitted { startSensors() }
        tasks = [
            Task { [weak self] in await self?.loadNetwork() },
            every(1) { $0.refresh() },
            every(60) { await $0.updateTimetable() },
            every(60) { await $0.updateDelays() },
            every(120) { await $0.updateInfo() },
        ]
    }

    func stopUpdates() {
        tasks.forEach { $0.cancel() }
        tasks = []
        manager.stopUpdatingLocation()
        manager.stopUpdatingHeading()
        heading = nil
    }

    private func startSensors() {
        manager.startUpdatingLocation()
        if CLLocationManager.headingAvailable() {
            manager.headingFilter = 2
            manager.startUpdatingHeading()
        }
    }

    private func loadNetwork() async {
        guard let s = session, s.network == nil else { return }
        s.network = await repo.network(s.stop)
    }

    private func every(_ sec: Double, _ work: @escaping @MainActor (PaceModel) async -> Void) -> Task<Void, Never> {
        Task { [weak self] in
            while !Task.isCancelled {
                guard let self else { return }
                await work(self)
                try? await Task.sleep(for: .seconds(sec))
            }
        }
    }

    private func updateTimetable() async {
        guard let s = session else { return }
        let today = CalendarKt.serviceDate(epochSec: Repository.now)
        allowed = await repo.allowed()
        if !allowed { await repo.purgeIfExpired() }
        guard s.needsTimetable(today: today, allowed: allowed) else { return }
        var odpt: [Departure]?
        var error: String?
        if allowed {
            do { odpt = try await repo.timetable(s.stop, today) } catch let e as AppError { error = e.text } catch { return }
        }
        s.setTimetable(today: today, odpt: odpt, local: Repository.localTimetable(s.stop, today), error: error)
        refresh()
    }

    private func updateDelays() async {
        guard let s = session, let d = try? await repo.delays(s.stop) else { return }
        s.setDelays(delays: d, elapsed: elapsed)
        refresh()
    }

    private func updateInfo() async {
        guard let s = session else { return }
        let i = try? await repo.info(s.stop)
        if s === session { info = i }
    }

    private func refresh() {
        guard let s = session else { return }
        let before = snapshot.plan?.target
        snapshot = s.snapshot(now: Repository.now, elapsed: elapsed, allowed: allowed, permitted: permitted, settings: walk)
        if let before, let after = snapshot.plan?.target { onChange?(before, after) }
    }

    func select(_ s: Stop) {
        UserDefaults.standard.set(Store.shared.stopToJson(stop: s), forKey: "stop")
        stop = s
        session = Session(stop: s)
        info = nil
        start()
    }

    func pin(_ id: String) {
        session?.togglePin(id: id)
        refresh()
    }

    func setWalk(normalKmh: Double? = nil, platformSec: Int32? = nil, detour: Double? = nil, avoidStairs: Bool? = nil) {
        walk = WalkSettings(normalKmh: normalKmh ?? walk.normalKmh, platformSec: platformSec ?? walk.platformSec, detour: detour ?? walk.detour,
                            avoidStairs: avoidStairs ?? walk.avoidStairs)
        UserDefaults.standard.set(Store.shared.walkToJson(walk: walk), forKey: "walk")
        refresh()
    }

    func locationManager(_ m: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        for l in locations where l.horizontalAccuracy >= 0 {
            here = l.coordinate
            if Date.now.timeIntervalSince(compassAt) > 10, l.course >= 0, l.speed > 0.7 { heading = l.course }
            let at = elapsed + l.timestamp.timeIntervalSinceNow // 測位した時点の経過秒
            session?.addFix(elapsed: at, lat: l.coordinate.latitude, lon: l.coordinate.longitude, accuracy: l.horizontalAccuracy,
                            gpsMps: l.speed >= 0 ? KotlinDouble(value: l.speed) : nil)
        }
        refresh()
    }

    func locationManager(_ m: CLLocationManager, didUpdateHeading h: CLHeading) {
        guard h.headingAccuracy >= 0 else { return }
        heading = CompassHeading.smooth(Date.now.timeIntervalSince(compassAt) > 10 ? nil : heading, h.trueHeading >= 0 ? h.trueHeading : h.magneticHeading)
        compassAt = .now
        compassReliable = h.headingAccuracy <= 30
    }

    #if os(iOS)
    func locationManagerShouldDisplayHeadingCalibration(_ m: CLLocationManager) -> Bool { true }
    #endif

    func locationManager(_ m: CLLocationManager, didFailWithError error: Error) {}

    func locationManagerDidChangeAuthorization(_ m: CLLocationManager) {
        authorization = m.authorizationStatus
        if permitted, !tasks.isEmpty { startSensors() }
    }
}

enum CompassHeading {
    static func smooth(_ before: Double?, _ value: Double) -> Double {
        WalkKt.smoothHeading(previous: before.map { KotlinDouble(value: $0) }, value: value, weight: 0.4)
    }
}

/// 進む方向の矢印。上が、端末の向いている方
struct DirectionArrow: View {
    let route: Route, heading: Double?, color: Color

    var body: some View {
        GeometryReader { g in
            let w = min(g.size.width, g.size.height)
            Path { p in
                p.addLines([(0.5, 0), (0.88, 0.42), (0.63, 0.42), (0.63, 1), (0.37, 1), (0.37, 0.42), (0.12, 0.42)].map { CGPoint(x: w * $0.0, y: w * $0.1) })
                p.closeSubpath()
            }.fill(color).frame(width: w, height: w)
                .rotationEffect(.degrees(WalkKt.turnBetween(from: heading ?? 0, to: route.bearing)))
        }
        .aspectRatio(1, contentMode: .fit)
        .accessibilityLabel(route.guide())
    }
}

extension Color {
    init(argb: Int64) {
        self.init(red: Double(argb >> 16 & 255) / 255, green: Double(argb >> 8 & 255) / 255, blue: Double(argb & 255) / 255)
    }
    init(hex: String) { self.init(argb: Int64(hex.dropFirst(), radix: 16) ?? 0x808080) }
    static let sub = Color(argb: 0x9AA7B5)
    static let good = Color(argb: 0x5FD38D)
    static let run = Color(argb: 0xFF6B5E)
    static let late = Color(argb: 0xFFB454)
}

extension Level { var color: Color { Color(argb: argb()) } }
func fmtKmh(_ v: Double) -> String { FormatKt.kmh(v: v) }
func fmtDistance(_ v: Double) -> String { FormatKt.distance(m: v) }
