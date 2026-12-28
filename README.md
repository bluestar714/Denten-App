# でんてん (Denten) — 歩くペース

最寄駅の電車に間に合うには、いまどれくらいの速さで歩けばよいかをリアルタイムで表示するアプリです。
M5Stack 版は [bluestar714/Denten-M5Stack](https://github.com/bluestar714/Denten-M5Stack)。

- 駅・路線・方向を選ぶだけで、走らずに間に合う最初の電車を自動で選択(手動でも選べる)
- GPS で測った残りの距離と発車時刻(遅れを反映)から、必要な速さを毎秒計算
- 歩行空間データのある駅では、駅までの最短経路と次の曲がり角を、コンパスに合わせた矢印で案内
- いまの速さと比べて「もう少し速く / このペースで / ゆるめてOK」を表示。時計は振動でも通知

紹介と入手方法: https://bluestar714.github.io/Denten-App/

## 構成

| フォルダ | 内容 |
|---|---|
| `core` | 時刻表・祝日・ODPT の解析・ペース計算(Kotlin Multiplatform)。画面や通信は含まない |
| `shared-android` | スマホと Wear OS で共通の通信・測位・状態管理 |
| `mobile` | Android スマホ版 |
| `wear` | Wear OS 版(スマホ無しで動く) |
| `relay` | ODPT への中継サーバー |
| `docs` | 紹介・使い方・プライバシーポリシーのページ(GitHub Pages 用) |
| `walkdata` | 歩行空間ネットワークデータを変換したもの(出典は中の README) |
| `tools` | データの変換と、アイコンの書き出し(`swift tools/icon.swift`) |
| `apple` | iPhone 版(`iOS`)と Apple Watch 版(`Watch`)。`core` を XCFramework として使う |

## 準備

`local.properties`(git 管理外)に Android SDK の場所を書きます。

```
sdk.dir=/path/to/Android/sdk
signing.dir=/path/to/keys   # 配布用の署名をするときだけ。denten.p12 と password.txt を置く
```

`personal/`(git 管理外)に `stations.json` と `tt/*.txt` を置くと、開発用(debug)のビルドにだけ入り、よく使う駅として一覧の先頭に出ます。
手入力の時刻表は、ODPT を使えないときと利用期限後に使います(書式は M5Stack 版と同じ)。

## 中継サーバー

アプリは ODPT に直接つながず、`relay`(Cloudflare Workers)を通します。ODPT のトークンはサーバーだけが持ち、アプリには入りません。
通すのは決まった5種類の問い合わせだけです。利用者の位置は受け取りません。

```sh
cd relay && npm install
npm test
npm exec wrangler login
npm exec wrangler secret put ODPT_TOKEN   # 「チャレンジ2026専用アクセストークン」
npm run deploy
```

公開後の URL を `core/src/commonMain/kotlin/denten/Odpt.kt` の `RELAY` に書きます。

## ビルド

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :core:jvmTest                 # テスト
./gradlew :mobile:installDebug          # スマホ
./gradlew :wear:installDebug            # 時計
```

iPhone / Apple Watch は、先に `apple/setup.sh` を実行してから(初回は15分ほどかかります)
`apple/Local.xcconfig`(git 管理外)に `DEVELOPMENT_TEAM = 自分のTeam ID` と書き、`apple/Denten.xcodeproj` を Xcode で開いて実行します。
時計版は iPhone 版と一緒に入ります。

## ペースの計算

`必要な速さ = 直線距離 × 道のりの倍率 ÷ (発車時刻 + 遅れ − 現在時刻 − ホームまでの時間)`

普段の速さに対する比で「ゆっくりでOK / いつものペース / 早歩き / 走れば間に合う」に分けます。
歩行空間データのある区間は、道に沿った距離を使います。無い区間は直線距離に倍率を掛けた概算で、矢印も直線の向きになります。

## 経路の案内

対象は、`walkdata/walk/index.txt` にある 23 地域(赤羽・上野・東京・新宿・渋谷・池袋・川崎など)の駅です。
範囲の外から向かうときは、データの入口までを直線、その先を道に沿って案内します。
設定で「階段・エスカレーターを避ける」を選べます。データに階段の情報が無い場所は避けられません。

元データを更新するときは、各データの `link.geojson` を `地域名.json` として1つのフォルダに置き、次を実行します。

```sh
python3 tools/walkdata.py フォルダ
```

## 出典

歩行経路: 歩行空間ネットワークデータ(国土交通省)を加工して作成。詳細は [walkdata/README.md](walkdata/README.md)。

鉄道: 公共交通オープンデータセンター(「公共交通オープンデータチャレンジ2026」限定データ)。
公共交通事業者により提供されたデータを元にしていますが、正確性・完全性は保証されません。表示内容を事業者へ問い合わせないでください。
