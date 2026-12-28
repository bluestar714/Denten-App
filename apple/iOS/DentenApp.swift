import DentenCore
import SwiftUI

@main
struct DentenApp: App {
    var body: some Scene { WindowGroup { MainView().preferredColorScheme(.dark) } }
}

private let panel = Color(argb: 0x1C232D)

struct MainView: View {
    @StateObject private var model = PaceModel()
    @Environment(\.scenePhase) private var phase
    @State private var picking = false
    @State private var settings = false

    var body: some View {
        let s = model.snapshot
        NavigationStack {
            ScrollView {
                VStack(spacing: 10) {
                    PaceCard(model: model)
                    if let r = s.route, s.plan?.target?.level != Level.arrived {
                        RouteCard(route: r, heading: model.heading, reliable: model.compassReliable, color: s.plan?.target?.level.color ?? Color(argb: 0x5AB0FF))
                    }
                    if let i = model.info {
                        Text(i.text).font(.footnote).frame(maxWidth: .infinity, alignment: .leading).padding(12)
                            .background(i.abnormal ? Color(argb: 0xB3261E) : panel, in: .rect(cornerRadius: 12))
                    }
                    HStack {
                        Text("電車を選ぶ(もう一度押すと自動)").foregroundStyle(Color.sub)
                        Spacer()
                        Text(s.live ? "リアルタイム" : "時刻表のみ").foregroundStyle(s.live ? Color.good : .sub)
                    }.font(.footnote)
                    ForEach(s.trains, id: \.id) { t in
                        Button { model.pin(t.id) } label: { TrainRow(train: t, snapshot: s) }.buttonStyle(.plain)
                    }
                    Text(FormatKt.CREDIT).font(.caption2).foregroundStyle(Color.sub)
                }.padding()
            }
            .background(Color(argb: 0x10141A))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    Button { picking = true } label: {
                        VStack {
                            Text(model.stop.map { $0.stationTitle + "駅 ▾" } ?? "駅を選ぶ").font(.headline)
                            Text(model.stop.map { "\($0.railwayTitle) \($0.directionTitle)" } ?? "").font(.caption).foregroundStyle(Color.sub)
                        }
                    }.buttonStyle(.plain)
                }
                ToolbarItem(placement: .topBarTrailing) { Button("設定") { settings = true } }
            }
        }
        .sheet(isPresented: $picking) {
            NavigationStack {
                StationPicker(model: model) { picking = false }
                    .toolbar { if model.stop != nil { Button("閉じる") { picking = false } } }
            }
            .interactiveDismissDisabled(model.stop == nil)
        }
        .sheet(isPresented: $settings) {
            NavigationStack { WalkSettingsView(model: model).toolbar { Button("閉じる") { settings = false } } }
        }
        .onAppear { if model.stop == nil { picking = true } }
        .onChange(of: phase, initial: true) {
            if phase == .background { model.stopUpdates() } else if phase == .active { model.start() }
            UIApplication.shared.isIdleTimerDisabled = phase == .active // 歩きながら見るため
        }
    }
}

private struct PaceCard: View {
    @ObservedObject var model: PaceModel

    var body: some View {
        let s = model.snapshot
        VStack(spacing: 8) {
            if let plan = s.plan, let target = plan.target {
                Text(target.level.title()).font(.title2.bold()).foregroundStyle(target.level.color)
                if target.level.hasPace() {
                    HStack(alignment: .firstTextBaseline) {
                        Text(fmtKmh(target.requiredKmh)).font(.system(size: 72, weight: .bold, design: .rounded)).monospacedDigit()
                        Text("km/h").font(.title3).foregroundStyle(Color.sub)
                    }
                    SpeedBar(current: s.currentKmh?.doubleValue, required: target.requiredKmh, normal: model.walk.normalKmh, color: target.level.color)
                }
                Text(plan.advice()).font(.title3.bold())
                Text("\(target.train.clock) \(target.train.label())  \(target.train.wait(now: s.now))")
                Text("駅まで約\(fmtDistance(plan.walkMeters))").font(.subheadline).foregroundStyle(Color.sub)
                if let r = plan.runFor {
                    Text("走れば \(r.train.clock) 発(\(fmtKmh(r.requiredKmh)) km/h)").font(.footnote).foregroundStyle(Color.run)
                }
            } else {
                Text(s.problem ?? "駅を選んでください").padding(.vertical, 24)
                if model.authorization == .denied {
                    Button("設定で位置情報を許可") { UIApplication.shared.open(URL(string: UIApplication.openSettingsURLString)!) }.buttonStyle(.borderedProminent)
                }
            }
        }
        .frame(maxWidth: .infinity).padding(20).background(panel, in: .rect(cornerRadius: 20))
    }
}

/// 進む方向の矢印と、道筋の略図。どちらも端末の向いている方を上にする。
private struct RouteCard: View {
    let route: Route, heading: Double?, reliable: Bool, color: Color

    var body: some View {
        HStack(spacing: 12) {
            DirectionArrow(route: route, heading: heading, color: color).padding(14).frame(width: 76).background(Color(argb: 0x10141A), in: .circle)
            VStack(alignment: .leading, spacing: 2) {
                Text(route.guide()).font(.headline)
                Text(route.note()).font(.caption).foregroundStyle(Color.sub)
                if heading == nil { Text("上が北").font(.caption).foregroundStyle(Color.sub) }
                else if !reliable { Text("方角が不正確です。端末を8の字に動かしてください").font(.caption).foregroundStyle(Color.late) }
            }.frame(maxWidth: .infinity, alignment: .leading)
            Canvas { c, size in
                let half = size.width / 2 - 6
                let p = route.sketch(heading: heading ?? 0).map { CGPoint(x: size.width / 2 + $0.east * half, y: size.height / 2 - $0.north * half) }
                c.stroke(Path { $0.addLines(p) }, with: .color(color), style: .init(lineWidth: 3, lineCap: .round, lineJoin: .round))
                let dot = { (p: CGPoint, r: Double) in Path(ellipseIn: CGRect(x: p.x - r, y: p.y - r, width: r * 2, height: r * 2)) }
                if let first = p.first, let last = p.last {
                    c.fill(dot(last, 5), with: .color(Color(argb: 0xFFC83D)))
                    c.fill(dot(first, 4), with: .color(.white))
                }
            }.frame(width: 64, height: 64)
        }
        .padding(16).background(panel, in: .rect(cornerRadius: 20))
    }
}

/// 今の速さ(棒)と、必要な速さ(白い線)
private struct SpeedBar: View {
    let current: Double?, required: Double, normal: Double, color: Color

    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Color(argb: 0x10141A)
                color.frame(width: g.size.width * min(1, (current ?? 0) / (normal * 2)))
                Color.white.frame(width: 4).offset(x: g.size.width * min(0.98, required / (normal * 2)))
            }.clipShape(.capsule)
        }.frame(height: 14)
        Text(current.map { "いま \(fmtKmh($0)) km/h" } ?? "速さを計測中…").font(.footnote).foregroundStyle(Color.sub)
    }
}

private struct TrainRow: View {
    let train: Train
    let snapshot: Snapshot

    var body: some View {
        let o = snapshot.plan?.options.first { $0.train.id == train.id }
        HStack {
            Text(train.clock).font(.title2.bold()).monospacedDigit()
            VStack(alignment: .leading) {
                Text((snapshot.pinned == train.id ? "● " : "") + train.label()).lineLimit(1)
                HStack {
                    Text(train.wait(now: snapshot.now)).foregroundStyle(Color.sub)
                    if let d = train.delayLabel() { Text(d).foregroundStyle(train.isLate() ? Color.late : .good) }
                }.font(.footnote)
            }
            Spacer()
            if let o {
                VStack(alignment: .trailing) {
                    Text(o.level.short()).foregroundStyle(o.level.color)
                    if o.level.hasPace() { Text("\(fmtKmh(o.requiredKmh)) km/h").foregroundStyle(Color.sub) }
                }.font(.footnote)
            }
        }
        .padding(14)
        .background(snapshot.plan?.target?.train.id == train.id ? Color(argb: 0x2A3542) : panel, in: .rect(cornerRadius: 12))
        .contentShape(.rect)
    }
}
