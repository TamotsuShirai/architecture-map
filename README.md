# Architecture Map

ネット上の公開建築データ（Wikidata / Wikipedia）と OpenStreetMap を組み合わせた、自分用のオフライン対応 Android 建築マップアプリ用リポジトリです。

## ディレクトリ構成

- `pipeline/`: Python製のデータ収集・整形スクリプト（Wikidata SPARQL + Wikipedia API）
- `data/`: 生成された静的マスターデータ（`buildings.json`, `manifest.json`）
- `android-app/`: Kotlin製 Android アプリ（※今後構築）

## データ収集スクリプトの使い方

標準ライブラリのみで動作するため追加パッケージは不要です（Python 3.10+ 推奨）。

```bash
# 日本の建築物（初期サンプル50件）を取得
python pipeline/fetch_architecture.py --preset japan --limit 50

# 日本の建築物を全件取得（--limit 0）
python pipeline/fetch_architecture.py --preset japan --limit 0

# プリツカー賞受賞建築家の作品を取得
python pipeline/fetch_architecture.py --preset pritzker --limit 100
```

### 出力ファイル

- `data/buildings.json`: 建築マスターデータ一覧（ID、名称、建築家、竣工年、緯度経度、様式、概要、画像URL、Wikipedia/Wikidataリンク）
- `data/manifest.json`: バージョン・件数・SHA-256ハッシュを含む配信用マニフェスト
