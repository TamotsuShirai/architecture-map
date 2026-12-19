# Architecture Map

ネット上の公開建築データ（Wikidata / Wikipedia）と OpenStreetMap を組み合わせた、自分用のオフライン対応 Android 建築マップアプリ用リポジトリです。

## ディレクトリ構成

- `pipeline/`: Python製のデータ収集・整形スクリプト（Wikidata SPARQL + Wikipedia API）
- `data/`: 生成された静的マスターデータ（`buildings.json`, `manifest.json`）。GitHub Raw URL から Android アプリへ配信
- `android-app/`: Kotlin + Jetpack Compose 製 Android アプリ（OpenStreetMap 表示・オフライン SQLite 保存・検索・手動同期）

## データ収集スクリプト（`pipeline/fetch_architecture.py`）

Python の標準ライブラリのみで動作するため、追加パッケージのインストールは不要です（Python 3.10+ 推奨）。

### 処理の流れ

1. **Wikidata SPARQL へ問い合わせ**
   - プリセット条件に合う建築物を抽出し、名称・設計者・座標・竣工年・様式・国・行政区画（`P131` を最大4階層まで遡り）・Wikipediaリンクを取得します。
   - `LIMIT` はサブクエリ内の対象建築物に対してかかるため、複数設計者や複数様式を持つ建築が途中で欠けにくくなっています。
2. **重複統合と行政区画の正規化**
   - Wikidata の QID（`id`）単位で複数行を1件に統合し、`architects` や `styles` を重複のない配列にまとめます。
   - `P131` の階層ラベルから、日本の47都道府県（`prefecture`）と市区町村（`municipality`：政令指定都市は「仙台市青葉区」のように市＋区を結合）を抽出します。
3. **Wikipedia 導入文の一括取得**
   - MediaWiki Action API（`prop=extracts&exintro=1&explaintext=1`）を使い、最大20件ずつまとめてプレーンテキストの概要（`summary`）を取得します（日本語版を優先し、日本語記事がない場合のみ英語版にフォールバック）。
   - `P131` だけで都道府県・市区町村が埋まらなかった場合は、Wikipedia 導入文から正規表現で補完し、`location` を整形します。
4. **JSON・マニフェスト出力**
   - 指定ディレクトリに `buildings.json` と `manifest.json`（SHA-256 ハッシュ付き）を出力します。

### 実行例

```bash
# 日本の建築物（サンプル50件）を取得
python pipeline/fetch_architecture.py --preset japan --limit 50

# 日本の建築物を200件取得（現在の data/ に含まれる件数に近い設定）
python pipeline/fetch_architecture.py --preset japan --limit 200

# 日本の建築物を全件取得（--limit 0）
python pipeline/fetch_architecture.py --preset japan --limit 0

# プリツカー賞受賞建築家の作品を100件取得し、別フォルダへ出力
python pipeline/fetch_architecture.py --preset pritzker --limit 100 --out-dir data/pritzker
```

### プリセット一覧（`--preset`）

| プリセット名 | 対象となる建築物の条件 |
| --- | --- |
| `japan`（既定） | 国が日本（`P17 = Q17`）、座標（`P625`）と設計者（`P84`）があり、日本語版 Wikipedia 記事が存在するもの |
| `pritzker` | プリツカー賞（`P166 = Q133160`）受賞建築家が設計（`P84`）し、座標（`P625`）があり、日本語版または英語版 Wikipedia 記事が存在するもの |

### コマンドラインオプション

| オプション | 既定値 | 説明 |
| --- | --- | --- |
| `--preset` | `japan` | 取得対象プリセット（`japan` または `pritzker`） |
| `--limit` | `100` | サブクエリで取得する建築物の上限件数（`0` を指定すると上限なし） |
| `--out-dir` | `data` | `buildings.json` と `manifest.json` の出力先ディレクトリ |
| `--skip-wikipedia` | なし | Wikipedia 導入文の取得をスキップします（高速化・確認用。ただし導入文からの都道府県/市区町村補完もスキップされます） |
| `--max-summary-chars` | `400` | Wikipedia 概要文の最大文字数（超過分は末尾を `…` で省略） |

> **補足（レート制限対策）**: Wikidata SPARQL エンドポイントから `HTTP 429` が返った場合は、`Retry-After` ヘッダー（なければ62秒）に従って自動待機してリトライします。一時的な `5xx` や通信タイムアウトも最大3回までリトライします。

### 取得できるデータ（`data/buildings.json`）

ファイル全体はメタデータ（`schema_version`, `generated_at`, `preset`, `count`）と `buildings` 配列で構成されます。各要素の項目は以下の通りです。

| フィールド | 型 | 取得元 | 内容・例 |
| --- | --- | --- | --- |
| `id` | `string` | Wikidata エンティティ | Wikidata の QID（例: `"Q988508"`） |
| `name` | `string` | Wikidata ラベル（`ja` 優先 / `en`） | 建築物の名称（例: `"せんだいメディアテーク"`） |
| `name_en` | `string \| null` | Wikidata 英語ラベル | 英語名（例: `"Sendai Mediatheque"`） |
| `architects` | `string[]` | Wikidata `P84` | 設計者・設計組織の一覧（例: `["伊東豊雄"]`） |
| `inception_year` | `int \| null` | Wikidata `P571` | 竣工・設立年（西暦、紀元前は負数。例: `2001`） |
| `latitude` | `float` | Wikidata `P625` | 緯度（小数第6位で丸め。例: `38.265556`） |
| `longitude` | `float` | Wikidata `P625` | 経度（小数第6位で丸め。例: `140.865556`） |
| `country` | `string \| null` | Wikidata `P17` | 国名（例: `"日本"`） |
| `prefecture` | `string \| null` | Wikidata `P131` 階層 / Wikipedia 補完 | 都道府県（例: `"宮城県"`, `"東京都"`） |
| `municipality` | `string \| null` | Wikidata `P131` 階層 / Wikipedia 補完 | 市区町村（例: `"仙台市青葉区"`, `"渋谷区"`） |
| `location` | `string \| null` | 上記から整形（海外は最下位 `P131`） | 表示用所在地（例: `"宮城県仙台市青葉区"`） |
| `styles` | `string[]` | Wikidata `P149` | 建築様式・ジャンルの一覧（例: `["ブルータリズム"]`） |
| `summary` | `string \| null` | Wikipedia API（`ja` 優先 / `en`） | 記事導入文のプレーンテキスト概要 |
| `wikipedia_url` | `string \| null` | Wikidata sitelink | Wikipedia 記事URL（日本語版優先、なければ英語版） |
| `wikidata_url` | `string` | QID から生成 | Wikidata ページURL |

> ※ 容量節約と表示のシンプル化のため、画像URL（Wikidata `P18`）は取得・表示していません。  
> ※ Wikidata 側に未登録の項目は `null` または空配列 `[]` になります。また `P84`（設計者）を持つ構造物であれば、高層ビル・美術館・競技場のほかに橋梁やテーマパーク等も含まれることがあります。

### 配信用マニフェスト（`data/manifest.json`）

Android アプリが更新の有無を軽量に判定するためのメタデータです。

| フィールド | 型 | 説明 |
| --- | --- | --- |
| `schema_version` | `int` | JSONスキーマのバージョン |
| `data_version` | `string` | 生成日時ベースのデータバージョン（UTC `YYYYMMDD-HHMMSS`） |
| `generated_at` | `string` | 生成日時（ISO 8601 UTC） |
| `preset` | `string` | 生成時に使ったプリセット名 |
| `count` | `int` | 収録建築件数 |
| `data_file` | `string` | 本体ファイル名（`buildings.json`） |
| `sha256` | `string` | `buildings.json` の SHA-256 ハッシュ（変更検知・破損チェック用） |

### データを更新してアプリに反映する手順

1. PCでスクリプトを再実行して `data/` を更新する
   ```bash
   python pipeline/fetch_architecture.py --preset japan --limit 200
   ```
2. GitHub へコミット・プッシュする
   ```bash
   git add data/
   git commit -m "Update architecture data"
   git push
   ```
3. Android アプリ右上の「更新」ボタンを押すと、GitHub 上の `manifest.json` を確認し、SHA-256 が異なっていれば最新の `buildings.json` をダウンロードして端末内 DB を更新します。

## Android アプリ（`android-app/`）の主な機能

- OpenStreetMap（`osmdroid`）上での画面内範囲限定ピン描画・タイルキャッシュ・現在地移動・全体表示
- 個別ピン（赤色・デフォルト）と都道府県クラスタピン（青色）の切り替えボタン、および描画上限値（既定1000件）超過時の自動クラスタ切替
- 端末内 SQLite による完全オフライン閲覧（初期データは `app/src/main/assets/` に同梱）
- 建物名・英語名・設計者・都道府県・市区町村・地域・様式・竣工年によるスペース区切り AND 検索（固定高さの1行検索欄）
- 右上ハンバーガーメニュー（マップ / 一覧の切替、クラスタ切替、最新データの更新、描画ピンの上限値設定、情報・ライセンス）
- 詳細シート（設計者・年代・地域・様式のタップ検索、「Google検索」ボタン、Wikipedia / Wikidata 外部リンク）
- GitHub Raw URL からの手動データ同期（SHA-256 整合性チェック付き）

## 出典・ライセンス

- 地図データ: © OpenStreetMap contributors
- 建築メタデータ: Wikidata（CC0）
- 建築概要文: Wikipedia（CC BY-SA）
