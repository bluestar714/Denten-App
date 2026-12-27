# でんてん (Denten) — 歩くペース

最寄駅の電車に間に合うには、いまどれくらいの速さで歩けばよいかをリアルタイムで表示するアプリです。
M5Stack 版は [bluestar714/Denten](https://github.com/bluestar714/Denten)。

- 駅・路線・方向を選ぶだけで、走らずに間に合う最初の電車を自動で選択(手動でも選べる)
- GPS で測った残りの距離と発車時刻(遅れを反映)から、必要な速さを毎秒計算
- いまの速さと比べて「もう少し速く / このペースで / ゆるめてOK」を表示。時計は振動でも通知

## 構成

| フォルダ | 内容 |
|---|---|
| `core` | 時刻表・祝日・ODPT の解析・ペース計算(Kotlin Multiplatform)。画面や通信は含まない |
| `shared-android` | スマホと Wear OS で共通の通信・測位・状態管理 |
| `mobile` | Android スマホ版 |
| `wear` | Wear OS 版(スマホ無しで動く) |
| `apple` | iPhone 版(`iOS`)と Apple Watch 版(`Watch`)。`core` を XCFramework として使う |

## 準備

`local.properties`(git 管理外)に書きます。トークンは「チャレンジ2026専用アクセストークン」です。

```
sdk.dir=/path/to/Android/sdk
odpt.token=...
odpt.until=2027-03-12
```

トークンはアプリから取り出せるため、**ビルドしたアプリ(APK など)を人に渡さないでください**。

`personal/`(git 管理外)に `stations.json` と `tt/*.txt` を置くと、よく使う駅として一覧の先頭に出ます。
手入力の時刻表は、ODPT を使えないときと利用期限後に使います(書式は M5Stack 版と同じ)。

## ビルド

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :core:jvmTest                 # テスト
./gradlew :mobile:installDebug          # スマホ
./gradlew :wear:installDebug            # 時計
```

iPhone / Apple Watch は、先に `apple/setup.sh` を実行してから(初回は15分ほどかかります)
`apple/Denten.xcodeproj` を Xcode で開き、Signing & Capabilities で自分の Team を選んで実行します。
時計版は iPhone 版と一緒に入ります。

## ペースの計算

`必要な速さ = 直線距離 × 道のりの倍率 ÷ (発車時刻 + 遅れ − 現在時刻 − ホームまでの時間)`

普段の速さに対する比で「ゆっくりでOK / いつものペース / 早歩き / 走れば間に合う」に分けます。
道のりは概算です。地図アプリの徒歩距離と違うときは、設定の倍率で合わせてください。

## 出典

鉄道: 公共交通オープンデータセンター(「公共交通オープンデータチャレンジ2026」限定データ)。
公共交通事業者により提供されたデータを元にしていますが、正確性・完全性は保証されません。表示内容を事業者へ問い合わせないでください。
