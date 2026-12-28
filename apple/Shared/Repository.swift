import DentenCore
import Foundation

struct AppError: Error { let text: String }

/// ODPT からの取得と、端末内の保存。
actor Repository {
    private struct Config: Decodable { var token = ""; var until = "" }

    private let config: Config
    private let session: URLSession
    private let cache = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("odpt")
    private var railwayList: [Railway]?
    private var locations: [String: KotlinPair<KotlinDouble, KotlinDouble>]?

    init() {
        config = Bundle.main.url(forResource: "odpt", withExtension: "json", subdirectory: "Local")
            .flatMap { try? Data(contentsOf: $0) }.flatMap { try? JSONDecoder().decode(Config.self, from: $0) } ?? Config()
        let c = URLSessionConfiguration.ephemeral // トークン入りの URL を端末に残さない
        c.timeoutIntervalForRequest = 20
        session = URLSession(configuration: c)
    }

    nonisolated static var now: Int64 { Int64(Date.now.timeIntervalSince1970) }

    func allowed() -> Bool { CalendarKt.odptAllowed(token: config.token, until: config.until, epochSec: Self.now) }

    /// 利用期間が過ぎたら、保存した ODPT のデータを消す。
    func purgeIfExpired() {
        guard !allowed() else { return }
        try? FileManager.default.removeItem(at: cache)
        railwayList = nil
        locations = nil
    }

    // エラーには URL(=トークン)が入り得るので、そのまま外に出さない。
    private func get(_ url: String) async throws -> String {
        guard allowed() else { throw AppError(text: "ODPT の利用期間外です") }
        guard let u = URL(string: url) else { throw AppError(text: "通信できません") }
        do {
            let (data, response) = try await session.data(from: u)
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            guard code == 200 else { throw AppError(text: "HTTP \(code)") }
            return String(decoding: data, as: UTF8.self)
        } catch let e as AppError {
            throw e
        } catch {
            if Task.isCancelled { throw CancellationError() }
            throw AppError(text: "通信できません")
        }
    }

    private func parse<T>(_ f: () throws -> T) throws -> T {
        do { return try f() } catch { throw AppError(text: "データを読み取れません") }
    }

    /// 1日1回だけ取得する。正しく解析できた応答だけを保存する。
    private func daily<T>(_ name: String, _ url: String, _ f: (String) throws -> T) async throws -> T {
        guard allowed() else { throw AppError(text: "ODPT の利用期間外です") }
        let suffix = "-\(CalendarKt.serviceDate(epochSec: Self.now).iso).json"
        let file = cache.appendingPathComponent(name + suffix)
        if let text = try? String(contentsOf: file, encoding: .utf8), let v = try? f(text) { return v }
        let text = try await get(url)
        let v = try parse { try f(text) }
        let fm = FileManager.default
        try? fm.createDirectory(at: cache, withIntermediateDirectories: true)
        for old in (try? fm.contentsOfDirectory(at: cache, includingPropertiesForKeys: nil)) ?? [] where !old.lastPathComponent.hasSuffix(suffix) {
            try? fm.removeItem(at: old)
        }
        try? text.write(to: file, atomically: true, encoding: .utf8)
        return v
    }

    func railways() async throws -> [Railway] {
        if let r = railwayList, allowed() { return r }
        let r = try await daily("railways", Odpt.shared.railwaysUrl(token: config.token)) { try Odpt.shared.parseRailways(json: $0) }
        railwayList = r
        return r
    }

    private func stationLocations() async throws -> [String: KotlinPair<KotlinDouble, KotlinDouble>] {
        if let l = locations, allowed() { return l }
        let l = try await daily("stations", Odpt.shared.stationsUrl(token: config.token)) { try Odpt.shared.parseLocations(json: $0) }
        locations = l
        return l
    }

    /// 現在地は外部に送らず、端末内で距離を計算する。
    func nearby(lat: Double, lon: Double) async throws -> [Nearby] {
        let r = try await railways()
        let l = try await stationLocations()
        return Odpt.shared.nearby(lat: lat, lon: lon, railways: r, locations: l, radius: 3000, limit: 8)
    }

    func makeStop(_ r: Railway, _ s: StationRef, _ d: DirectionRef) async throws -> Stop {
        guard let p = try await stationLocations()[s.id], let lat = p.first, let lon = p.second else { throw AppError(text: "駅の位置が分かりません") }
        return Stop(railway: r.id, railwayTitle: r.title, color: r.color, station: s.id, stationTitle: s.title, direction: d.id,
                    directionTitle: d.title, lat: lat.doubleValue, lon: lon.doubleValue, timetable: "")
    }

    func timetable(_ stop: Stop, _ date: DentenCore.Date) async throws -> [Departure] {
        let names = try await railways()
        let key = "tt-\(stop.station)-\(stop.direction.split(separator: ":").last ?? "")"
        return try await daily(key, Odpt.shared.timetableUrl(stop: stop, token: config.token)) {
            let t = try Odpt.shared.parseTimetable(json: $0, date: date, railways: names)
            if t.isEmpty { throw AppError(text: "") }
            return t
        }
    }

    func delays(_ stop: Stop) async throws -> [String: KotlinInt] {
        let text = try await get(Odpt.shared.trainsUrl(stop: stop, token: config.token))
        return try parse { try Odpt.shared.parseDelays(json: text) }
    }

    func info(_ stop: Stop) async throws -> LineInfo? {
        let text = try await get(Odpt.shared.infoUrl(token: config.token))
        return try parse { try Odpt.shared.parseInfo(json: text, railway: stop.railway) }
    }

    private nonisolated static func personal(_ path: String) -> String? {
        try? String(contentsOf: Bundle.main.bundleURL.appendingPathComponent("personal/" + path), encoding: .utf8)
    }

    /// personal/stations.json に書いた、よく使う駅
    nonisolated static let favorites: [Stop] = personal("stations.json").map { Store.shared.stops(text: $0) } ?? []

    /// 駅の周辺の歩行空間データ。無ければ nil
    func network(_ stop: Stop) -> WalkNetwork? {
        let dir = Bundle.main.bundleURL.appendingPathComponent("walk")
        guard let index = try? String(contentsOf: dir.appendingPathComponent("index.txt"), encoding: .utf8) else { return nil }
        for name in WalkNetwork.companion.areas(index: index, lat: stop.lat, lon: stop.lon) {
            if let text = try? String(contentsOf: dir.appendingPathComponent(name + ".txt"), encoding: .utf8),
               let n = WalkNetwork.companion.parse(text: text, stopLat: stop.lat, stopLon: stop.lon) { return n }
        }
        return nil
    }

    nonisolated static func localTimetable(_ stop: Stop, _ date: DentenCore.Date) -> [Departure] {
        guard let f = favorites.first(where: { $0.station == stop.station && $0.direction == stop.direction }), !f.timetable.isEmpty,
              let text = personal("tt/" + f.timetable) else { return [] }
        return TimetableKt.parseTextTimetable(text: text, holiday: CalendarKt.isHolidaySchedule(d: date))
    }
}
