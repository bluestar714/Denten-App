// アプリのアイコンを描き、Android 用の XML と Apple 用の PNG を書き出す。
// 使い方: swift tools/icon.swift   (リポジトリの一番上で実行)
import AppKit

let bg = "#10141A", green = "#5FD38D", yellow = "#FFC83D", white = "#F2F5F8", gray = "#4A5563"

struct Shape { var d: String; var fill: String? = nil; var stroke: String? = nil; var width = 0.0 }

func circle(_ x: Double, _ y: Double, _ r: Double) -> String {
    let k = r * 0.5523
    return "M\(x - r),\(y) C\(x - r),\(y - k) \(x - k),\(y - r) \(x),\(y - r) C\(x + k),\(y - r) \(x + r),\(y - k) \(x + r),\(y) "
        + "C\(x + r),\(y + k) \(x + k),\(y + r) \(x),\(y + r) C\(x - k),\(y + r) \(x - r),\(y + k) \(x - r),\(y) Z"
}

// 座標は 108×108。丸く切り抜かれても欠けないように、中心から 48 以内に収める
let shapes = [
    // 地面
    Shape(d: "M20,84 L88,84", stroke: gray, width: 4),
    // 駅の屋根と電車
    Shape(d: "M56,33 L75,23 L94,33", stroke: white, width: 5),
    Shape(d: "M67,38 L83,38 C86.3,38 89,40.7 89,44 L89,68 C89,71.3 86.3,74 83,74 L67,74 C63.7,74 61,71.3 61,68 L61,44 C61,40.7 63.7,38 67,38 Z", fill: green),
    Shape(d: "M65,44 L85,44 L85,57 L65,57 Z", fill: bg),
    Shape(d: circle(67.5, 65.5, 2.8), fill: yellow),
    Shape(d: circle(82.5, 65.5, 2.8), fill: yellow),
    Shape(d: "M68,75 L65,81 M82,75 L85,81", stroke: green, width: 3.5),
    // 歩く人
    Shape(d: circle(36, 29, 6.5), fill: yellow),
    Shape(d: "M34,42 L31,58", stroke: yellow, width: 8.5),
    Shape(d: "M31,58 L40,67 L42,79", stroke: yellow, width: 6.5),
    Shape(d: "M31,58 L27,69 L18,77", stroke: yellow, width: 6.5),
    Shape(d: "M34,42 L42,51 L50,52", stroke: yellow, width: 5.5),
    Shape(d: "M34,42 L23,47 L20,56", stroke: yellow, width: 5.5),
]

// Android
var xml = """
<!-- tools/icon.swift で書き出したもの -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">

"""
for s in [Shape(d: circle(54, 54, 54), fill: bg)] + shapes {
    var a = ""
    if let f = s.fill { a += " android:fillColor=\"\(f)\"" }
    if let c = s.stroke { a += " android:strokeColor=\"\(c)\" android:strokeWidth=\"\(s.width)\" android:strokeLineCap=\"round\" android:strokeLineJoin=\"round\"" }
    xml += "    <path\(a) android:pathData=\"\(s.d)\" />\n"
}
try! (xml + "</vector>\n").write(toFile: "shared-android/src/main/res/drawable/ic_launcher.xml", atomically: true, encoding: .utf8)

// Apple
func color(_ h: String) -> CGColor {
    let v = Int(h.dropFirst(), radix: 16)!
    return CGColor(srgbRed: CGFloat(v >> 16) / 255, green: CGFloat(v >> 8 & 255) / 255, blue: CGFloat(v & 255) / 255, alpha: 1)
}
func path(_ d: String) -> CGPath {
    let p = CGMutablePath(); var n: [CGPoint] = []; var cmd: Character = "M"
    for t in d.split(separator: " ") {
        var t = t
        if let c = t.first, c.isLetter { cmd = c; t = t.dropFirst(); n = [] }
        if cmd == "Z" { p.closeSubpath(); continue }
        let xy = t.split(separator: ",").map { Double($0)! }
        n.append(CGPoint(x: xy[0], y: xy[1]))
        if cmd == "M" { p.move(to: n[0]); n = [] }
        if cmd == "L" { p.addLine(to: n[0]); n = [] }
        if cmd == "C", n.count == 3 { p.addCurve(to: n[2], control1: n[0], control2: n[1]); n = [] }
    }
    return p
}
let g = CGContext(data: nil, width: 1024, height: 1024, bitsPerComponent: 8, bytesPerRow: 0,
                  space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
g.setFillColor(color(bg)); g.fill(CGRect(x: 0, y: 0, width: 1024, height: 1024))
g.translateBy(x: 0, y: 1024); g.scaleBy(x: 1024.0 / 108, y: -1024.0 / 108)
g.setLineCap(.round); g.setLineJoin(.round)
for s in shapes {
    g.addPath(path(s.d))
    if let f = s.fill { g.setFillColor(color(f)); g.fillPath() }
    if let c = s.stroke { g.setStrokeColor(color(c)); g.setLineWidth(s.width); g.strokePath() }
}
let png = NSBitmapImageRep(cgImage: g.makeImage()!).representation(using: .png, properties: [:])!
try! png.write(to: URL(fileURLWithPath: "apple/Shared/Assets.xcassets/AppIcon.appiconset/icon.png"))
