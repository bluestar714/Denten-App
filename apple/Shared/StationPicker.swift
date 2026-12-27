import DentenCore
import SwiftUI

/// よく使う駅 → 近くの駅 → 路線の順に並べ、最後に方向を選ぶ。
struct StationPicker: View {
    @ObservedObject var model: PaceModel
    var done: () -> Void
    @State private var railways: [Railway] = []
    @State private var nearby: [Nearby] = []
    @State private var error: String?

    var body: some View {
        List {
            if let error { Text(error).foregroundStyle(Color.run) }
            if !Repository.favorites.isEmpty {
                Section("よく使う駅") {
                    ForEach(Repository.favorites, id: \.self) { f in
                        Button { model.select(f); done() } label: { row(f.stationTitle + "駅", "\(f.railwayTitle) \(f.directionTitle)", f.color) }
                    }
                }
            }
            if !nearby.isEmpty {
                Section("近くの駅") {
                    ForEach(nearby, id: \.station.id) { n in
                        NavigationLink { directions(n.railway, n.station) } label: {
                            row(n.station.title + "駅", "\(n.railway.title)  \(fmtDistance(n.meters))", n.railway.color)
                        }
                    }
                }
            }
            Section("路線から選ぶ") {
                if railways.isEmpty && error == nil { ProgressView() }
                ForEach(railways, id: \.id) { r in
                    NavigationLink { stations(r) } label: { row(r.title, nil, r.color) }
                }
            }
        }
        .navigationTitle("駅を選ぶ")
        .task {
            do { railways = try await model.repo.railways() } catch let e as AppError { error = "路線の一覧: " + e.text } catch {}
        }
        .task(id: model.here != nil) {
            if let h = model.here { nearby = (try? await model.repo.nearby(lat: h.latitude, lon: h.longitude)) ?? [] }
        }
    }

    private func stations(_ r: Railway) -> some View {
        List(r.stations, id: \.id) { s in
            NavigationLink(s.title) { directions(r, s) }
        }
        .navigationTitle(r.title)
    }

    private func directions(_ r: Railway, _ s: StationRef) -> some View {
        List {
            Section("\(r.title) \(s.title)駅") {
                ForEach(r.directions, id: \.id) { d in
                    Button(d.title) {
                        Task {
                            do { model.select(try await model.repo.makeStop(r, s, d)); done() } catch let e as AppError { error = e.text } catch {}
                        }
                    }
                }
            }
            if let error { Text(error).foregroundStyle(Color.run) }
        }
        .navigationTitle("方向")
    }

    private func row(_ title: String, _ sub: String?, _ color: String) -> some View {
        HStack {
            RoundedRectangle(cornerRadius: 2).fill(Color(hex: color)).frame(width: 5, height: 26)
            VStack(alignment: .leading) {
                Text(title).foregroundStyle(Color.primary)
                if let sub { Text(sub).font(.caption).foregroundStyle(Color.sub) }
            }
        }
    }
}
