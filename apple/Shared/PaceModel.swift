import CoreLocation
import DentenCore
import SwiftUI

/// 測位と通信を担当する。計算と判定は DentenCore の Session に任せる。
@MainActor
final class PaceModel: NSObject, ObservableObject, @preconcurrency CLLocationManagerDelegate {
    @Published private(set) var stop: Stop?
    @Published private(set) var walk: WalkSettings
    @Published private(set) var snapshot = Snapshot(now: 0, trains: [], plan: nil, live: false, currentKmh: nil, averageKmh: nil, pinned: nil, problem: nil)
    @Published private(set) var info: LineInfo?
    @Published private(set) var here: CLLocationCoordinate2D?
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
        walk = d.string(forKey: "walk").flatMap { Store.shared.walk(text: $0) } ?? WalkSettings(normalKmh: 4.8, platformSec: 90, detour: 1.3)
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
        if permitted { manager.startUpdatingLocation() }
        tasks = [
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

    func setWalk(normalKmh: Double? = nil, platformSec: Int32? = nil, detour: Double? = nil) {
        walk = WalkSettings(normalKmh: normalKmh ?? walk.normalKmh, platformSec: platformSec ?? walk.platformSec, detour: detour ?? walk.detour)
        UserDefaults.standard.set(Store.shared.walkToJson(walk: walk), forKey: "walk")
        refresh()
    }

    func locationManager(_ m: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        for l in locations where l.horizontalAccuracy >= 0 {
            here = l.coordinate
            let at = elapsed + l.timestamp.timeIntervalSinceNow // 測位した時点の経過秒
            session?.addFix(elapsed: at, lat: l.coordinate.latitude, lon: l.coordinate.longitude, accuracy: l.horizontalAccuracy,
                            gpsMps: l.speed >= 0 ? KotlinDouble(value: l.speed) : nil)
        }
        refresh()
    }

    func locationManager(_ m: CLLocationManager, didFailWithError error: Error) {}

    func locationManagerDidChangeAuthorization(_ m: CLLocationManager) {
        authorization = m.authorizationStatus
        if permitted, !tasks.isEmpty { m.startUpdatingLocation() }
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
