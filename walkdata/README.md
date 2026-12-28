# 歩行空間ネットワークデータ(加工済み)

`walk/` は、国土交通省「ほこナビ」の [オープンデータサイト](https://ckan.hokonavi.go.jp/) で公開されている
歩行空間ネットワークデータを、`tools/walkdata.py` でアプリ用の小さな形式に変換したものです。
加工の内容は、道のつながりと、階段・エスカレーター・エレベーター・横断・信号・一方通行の情報だけの抜き出しです。

出典: 下表の各データ([公共データ利用規約(第1.0版)](https://www.digital.go.jp/resources/open_data/public_data_license_v1.0))を加工して作成。2026-12-27 取得。

| ファイル | 元のデータ |
|---|---|
| `akabane_station.txt` | [歩行空間ネットワークデータ（赤羽駅周辺）](https://ckan.hokonavi.go.jp/dataset/nwd_akabane_station) |
| `ueno_station.txt` | [歩行空間ネットワークデータ（台東区上野駅周辺）](https://ckan.hokonavi.go.jp/dataset/nwd_ueno_station) |
| `suminodo_station.txt` | [歩行空間ネットワークデータ（大阪府大東市・住道駅周辺）](https://ckan.hokonavi.go.jp/dataset/nwd_suminodo_station) |
| `fuchu.txt` | [歩行空間ネットワークデータ（東京都府中市）](https://ckan.hokonavi.go.jp/dataset/nwd_fuchu) |
| `shibuya_sendagaya_shinjuku.txt` | [歩行空間ネットワークデータ（東京都渋谷区・渋谷駅、千駄ヶ谷駅周辺／東京都新宿区・新宿駅周辺）](https://ckan.hokonavi.go.jp/dataset/nwd_shibuya_sendagaya_shinjuku) |
| `shin-kiba_station.txt` | [歩行空間ネットワークデータ（東京都江東区・新木場駅周辺）](https://ckan.hokonavi.go.jp/dataset/nwd_shin-kiba_station) |
| `kokusai-tenjijo_station.txt` | [歩行空間ネットワークデータ（東京都江東区・国際展示場周辺）](https://ckan.hokonavi.go.jp/dataset/nwd_kokusai-tenjijo_station) |
| `ariake_tennis.txt` | [歩行空間ネットワークデータ（東京都江東区・有明テニスの森公園周辺）](https://ckan.hokonavi.go.jp/dataset/nwd_ariake_tennis) |
| `tokyo-teleport_station.txt` | [歩行空間ネットワークデータ（東京都江東区・東京テレポート駅周辺）](https://ckan.hokonavi.go.jp/dataset/nwd_tokyo-teleport_staion) |
| `mizonokuchi_station.txt` | [歩行空間ネットワークデータ（神奈川県川崎市溝口駅周辺地区）](https://ckan.hokonavi.go.jp/dataset/nwd_mizonokuchi_station) |
| `odaiba-kaihin-koen_station.txt` | [歩行空間ネットワークデータ（東京都港区・お台場海浜公園周辺）](https://ckan.hokonavi.go.jp/dataset/nwd_odaiba-kaihin-koen_station) |
| `takamatsu.txt` | [歩行空間ネットワークデータ（香川県高松市）](https://ckan.hokonavi.go.jp/dataset/nwd_takamatsu) |
| `sabae.txt` | [歩行空間ネットワークデータ（福井県鯖江市）](https://ckan.hokonavi.go.jp/dataset/nwd_sabae) |
| `shin-kawasaki_kashimada_station.txt` | [歩行空間ネットワークデータ（神奈川県川崎市新川崎・鹿島田駅周辺地区）](https://ckan.hokonavi.go.jp/dataset/nwd_shin-kawasaki_kashimada_station) |
| `shin-yurigaoka_station.txt` | [歩行空間ネットワークデータ（神奈川県川崎市新百合ヶ丘駅周辺地区）](https://ckan.hokonavi.go.jp/dataset/nwd_shin-yurigaoka_station) |
| `musashikosugi_station.txt` | [歩行空間ネットワークデータ（神奈川県川崎市武蔵小杉駅周辺地区）](https://ckan.hokonavi.go.jp/dataset/nwd_musashikosugi_station) |
| `daimon_station.txt` | [歩行空間ネットワークデータ（港区大門駅周辺）](https://ckan.hokonavi.go.jp/dataset/nwd_daimon_station) |
| `kawasaki_station.txt` | [歩行空間ネットワークデータ（神奈川県川崎市川崎駅周辺地区）](https://ckan.hokonavi.go.jp/dataset/nwd_kawasaki_station) |
| `ikebukuro.txt` | [歩行空間ネットワークデータ（池袋駅周辺）](https://ckan.hokonavi.go.jp/dataset/nwd_ikebukuro) |
| `tokyo.txt` | [歩行空間ネットワークデータ（東京駅周辺）](https://ckan.hokonavi.go.jp/dataset/nwd_tokyo) |
| `shin-yokohama.txt` | [歩行空間ネットワークデータ （新横浜地区）](https://ckan.hokonavi.go.jp/dataset/nwd_shin-yokohama) |
| `himeji.txt` | [歩行空間ネットワークデータ（姫路市）](https://ckan.hokonavi.go.jp/dataset/nwd_himeji) |
| `aizuwakamatsu.txt` | [歩行空間ネットワークデータ（会津若松市）](https://ckan.hokonavi.go.jp/dataset/nwd_aizuwakamatsu) |
