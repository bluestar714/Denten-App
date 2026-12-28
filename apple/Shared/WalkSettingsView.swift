import DentenCore
import SwiftUI

struct WalkSettingsView: View {
    @ObservedObject var model: PaceModel

    var body: some View {
        let w = model.walk
        List {
            step("普段の歩く速さ", "\(fmtKmh(w.normalKmh)) km/h") { model.setWalk(normalKmh: min(7, max(3, w.normalKmh + 0.1 * $0))) }
            if let avg = model.snapshot.averageKmh?.doubleValue {
                Button("今回の実測 \(fmtKmh(avg)) km/h を使う") { model.setWalk(normalKmh: avg) }
            }
            step("駅の入口からホームまで", "\(w.platformSec / 60)分\(w.platformSec % 60)秒") { model.setWalk(platformSec: min(360, max(0, w.platformSec + Int32(15 * $0)))) }
            Section {
                step("道のりの倍率", FormatKt.decimal(v: w.detour, digits: 2) + "倍") { model.setWalk(detour: min(2, max(1, w.detour + 0.05 * $0))) }
            } footer: {
                Text("直線距離の何倍歩くか。\(model.snapshot.plan.map { "今は駅まで約\(fmtDistance($0.walkMeters))として計算しています。" } ?? "")経路データの無い区間の概算に使います。")
            }
            Toggle("階段・エスカレーターを避ける", isOn: Binding(get: { w.avoidStairs }, set: { model.setWalk(avoidStairs: $0) }))
            #if os(iOS)
            Section {
                Link("使い方", destination: URL(string: "https://bluestar714.github.io/Denten-App/manual.html")!)
                Link("プライバシーポリシー", destination: URL(string: "https://bluestar714.github.io/Denten-App/privacy.html")!)
            }
            #endif
        }
        .navigationTitle("歩き方の設定")
    }

    private func step(_ title: String, _ value: String, _ change: @escaping (Double) -> Void) -> some View {
        VStack(alignment: .leading) {
            Text(title).font(.caption).foregroundStyle(Color.sub)
            HStack {
                Button("−") { change(-1) }
                Text(value).bold().lineLimit(1).minimumScaleFactor(0.6).frame(maxWidth: .infinity)
                Button("+") { change(1) }
            }
            .buttonStyle(.bordered)
        }
    }
}
