import DentenCore
import SwiftUI
import WatchKit

@main
struct DentenWatchApp: App {
    var body: some Scene { WindowGroup { WatchMainView() } }
}

struct WatchMainView: View {
    @StateObject private var model = PaceModel()
    @Environment(\.scenePhase) private var phase
    @State private var picking = false
    @State private var settings = false
    @State private var buzzedAt = Date.distantPast

    var body: some View {
        let s = model.snapshot
        NavigationStack {
            TabView {
                PaceFace(model: model)
                if let r = s.route, s.plan?.target?.level != Level.arrived {
                    VStack(spacing: 6) {
                        DirectionArrow(route: r, heading: model.heading, color: s.plan?.target?.level.color ?? Color(argb: 0x5AB0FF)).frame(maxHeight: 84)
                        Text(r.guide()).font(.headline)
                        Text(model.heading == nil ? "上が北" : model.compassReliable ? r.note() : "手首を8の字に動かして調整")
                            .font(.caption2).foregroundStyle(Color.sub).multilineTextAlignment(.center)
                    }
                }
                List {
                    if let i = model.info, i.abnormal || i.notice { Text(i.text).font(.caption2).foregroundStyle(i.abnormal ? Color.run : .primary) }
                    ForEach(s.trains, id: \.id) { t in
                        let o = s.plan?.options.first { $0.train.id == t.id }
                        Button { model.pin(t.id) } label: {
                            VStack(alignment: .leading) {
                                Text((s.pinned == t.id ? "● " : "") + "\(t.clock) \(t.label())").lineLimit(1)
                                HStack {
                                    if let o { Text(o.level.short() + (o.level.hasPace() ? " " + fmtKmh(o.requiredKmh) : "")).foregroundStyle(o.level.color) }
                                    if let d = t.delayLabel() { Text(d).foregroundStyle(t.isLate() ? Color.late : .good) }
                                }.font(.caption2)
                            }
                        }
                    }
                    Button("駅を変える") { picking = true }
                    Button("歩き方の設定") { settings = true }
                    Text(FormatKt.CREDIT).font(.system(size: 9)).foregroundStyle(Color.sub).listRowBackground(Color.clear)
                }
            }
            .tabViewStyle(.verticalPage)
        }
        .sheet(isPresented: $picking) { NavigationStack { StationPicker(model: model) { picking = false } } }
        .sheet(isPresented: $settings) { NavigationStack { WalkSettingsView(model: model) } }
        .onAppear {
            if model.stop == nil { picking = true }
            model.onChange = buzz
        }
        .onChange(of: phase, initial: true) {
            if phase == .background { model.stopUpdates() } else if phase == .active { model.start() }
        }
    }

    /// 目標の電車が変わったときと、急ぐ必要が出たときに振動で知らせる。
    private func buzz(_ before: Option, _ after: Option) {
        guard Date.now.timeIntervalSince(buzzedAt) > 15 else { return }
        if before.train.id != after.train.id {
            WKInterfaceDevice.current().play(.notification)
        } else if after.level.ordinal > before.level.ordinal, after.level.ordinal >= Level.brisk.ordinal {
            WKInterfaceDevice.current().play(.directionUp)
        } else {
            return
        }
        buzzedAt = .now
    }
}

/// 最初の1画面。横棒は「必要な速さに対する今の速さ」(端まで来れば足りている)。
private struct PaceFace: View {
    @ObservedObject var model: PaceModel

    var body: some View {
        let s = model.snapshot
        if let plan = s.plan, let target = plan.target {
            VStack(spacing: 1) {
                Text(target.level.title()).font(.headline).foregroundStyle(target.level.color)
                if target.level.hasPace() {
                    HStack(alignment: .firstTextBaseline, spacing: 2) {
                        Text(fmtKmh(target.requiredKmh)).font(.system(size: 46, weight: .bold, design: .rounded)).monospacedDigit()
                        Text("km/h").font(.caption2).foregroundStyle(Color.sub)
                    }
                    ProgressView(value: min(1, (s.currentKmh?.doubleValue ?? 0) / max(0.1, target.requiredKmh))).tint(target.level.color).padding(.horizontal)
                }
                HStack(spacing: 5) {
                    if let r = s.route, model.heading != nil, target.level != Level.arrived {
                        DirectionArrow(route: r, heading: model.heading, color: target.level.color).frame(width: 15)
                    }
                    Text(plan.advice()).font(.headline)
                }
                Text("\(target.train.clock) \(target.train.dest)行").font(.footnote).lineLimit(1)
                HStack(spacing: 4) {
                    Text("\(target.train.wait(now: s.now))・\(fmtDistance(plan.walkMeters))").foregroundStyle(Color.sub)
                    if let d = target.train.delayLabel() { Text(d).foregroundStyle(target.train.isLate() ? Color.late : .good) }
                }.font(.caption2)
            }
        } else {
            VStack {
                Text((model.stop?.stationTitle ?? "") + "駅").foregroundStyle(Color.sub)
                Text(s.problem ?? "駅を選んでください").multilineTextAlignment(.center)
            }
        }
    }
}
