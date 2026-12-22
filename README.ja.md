# Cycle & Weather Ratio Controller（日本語解説）

> **English documentation**: [README.md](README.md)

**Cycle & Weather Ratio Controller**（MOD ID: `cycleweather`）は、Minecraft Java Edition **26.x**（Fabric）向けのサーバー主導 MOD です。  
**1 日の合計時間（24,000 ティック＝現実時間 20 分）と朝夕の長さ（各 1,000 ティック）を維持したまま昼と夜の比率を自由に変更**でき、さらに **2 段階の重み付き天候抽選（晴れ：悪天候 → 雨：雷雨）** と **連続雷雨クールダウン** を制御できます。

---

## 1. 動作環境・前提 MOD

| 項目 | 要件 |
|---|---|
| **Minecraft** | `26.1` 〜 `26.x`（`>=26.1 <27.0` / `26.3` 実機検証・`26.4.1` ビルド確認済み） |
| **MOD ローダー** | Fabric Loader `>=0.18.4` |
| **必須前提 MOD** | **Fabric API** |
| **Java** | Java 25 以上 |
| **導入環境** | **サーバー必須・クライアント任意**（シングルプレイ／専用サーバー両対応） |

> **専用サーバーでのクライアント導入について**:  
> 時間進行や天候抽選はすべてサーバー側で制御されるため、**バニラクライアントのまま参加可能**です（コマンド返答は英語フォールバック付き）。クライアントにも本 MOD を入れると、コマンド結果が日本語で表示されます。

---

## 2. 導入手順

> 既存ワールドへ導入する前は、念のためワールドのバックアップを推奨します。

1. **Fabric Loader** と **Fabric API** を導入します。
2. [Releases](https://github.com/PLeeeX/cycle-weather-controller/releases)（または Modrinth）から `cycleweather-1.0.0+mc26.x.jar` をダウンロードします。
3. `mods/` フォルダへ配置して起動します。
4. 初回起動時に `config/cycleweather.json` とバックアップ `config/cycleweather.json.bak` が自動生成されます。

---

## 3. 主な機能

### ① 総時間 24,000 ティック維持の昼夜比率コントロール
- 1 日の総長はバニラと同じ **24,000 ティック（20 分）** のまま変えません。
- **夕暮れ（Sunset）= 1,000 ティック**、**夜明け（Sunrise）= 1,000 ティック** は固定し、残りの **22,000 ティック** を `dayWeight : nightWeight` の比率で昼と夜へ配分します。
  - 例：`dayWeight = 3, nightWeight = 1` にすると、昼が約 16,500 ティック（13 分 45 秒）、夜が約 5,500 ティック（4 分 35 秒）になります。
- 小数点以下の進行量を内部の **分数アキュムレータ（Fractional Accumulator）** で誤差なく蓄積するため、長時間稼働や設定変更・リロード時でも時間がズレません。

### ② 2 段階の重み付き天候抽選
バニラの天候切り替わり時に、2 段階で天候を決定します：
1. **第 1 段階（晴れ vs 悪天候）**: `clearWeight : badWeatherWeight`（デフォルト `8 : 2` → 晴れ 80%、悪天候 20%）
2. **第 2 段階（雨 vs 雷雨）**: 第 1 段階で悪天候になった場合、`rainWeight : thunderWeight`（デフォルト `3 : 1` → 悪天候のうち雨 75%、雷雨 25%）

各天候区間の長さ（`weatherSegmentMinTicks` 〜 `weatherSegmentMaxTicks`）を全天候で均等化しているため、設定した比率がそのまま実際の体感時間割合に一致します。

### ③ 連続雷雨クールダウン（任意）
`thunderCooldownEnabled` を `true` にすると、雷雨が発生した直後の指定回数（`thunderCooldownSegments`）の天候区間では雷雨が再抽選されても雨へ抑制され、連続雷雨を防げます。

---

## 4. コマンド一覧（OP 権限が必要）

> **シングルプレイでの注意**:  
> コマンドを実行するには **「コマンドの許可: ON」**（または「LAN に公開」→「コマンドの許可: ON」）が必要です。

| コマンド | 説明・使用例 |
|---|---|
| `/cycle ratio <dayWeight> <nightWeight>` | 昼夜の比率を即時変更して保存します（例：`/cycle ratio 3 1` で昼 3：夜 1）。分数アキュムレータは維持されます。 |
| `/cycle config reload` | `config/cycleweather.json` を再読み込み・検証します。 |
| `/cycle debug status` | 現在の時間帯フェーズ、進行レート、分数アキュムレータ、昼夜比率、天候比率、雷雨クールダウン残数、直近の天候抽選結果、設定健全性を表示します。 |
| `/weatherweight ratio <clearWeight> <badWeatherWeight>` | 第 1 段階（晴れ：悪天候）の比率を変更します（例：`/weatherweight ratio 8 2`）。 |
| `/weatherweight storm <rainWeight> <thunderWeight>` | 第 2 段階（雨：雷雨）の比率を変更します（例：`/weatherweight storm 3 1`）。 |
| `/weatherweight cooldown <enabled> [segments]` | 連続雷雨抑制の ON/OFF とクールダウン区間数を設定します（例：`/weatherweight cooldown true 2`）。 |

※ `0` 以下や数値以外の不正な値を入力した場合は自動で拒否され、直前の正常な設定と `.bak` バックアップが保護されます。

---

## 5. 設定ファイル（`config/cycleweather.json`）

| 設定キー | デフォルト値 | 説明 |
|---|---|---|
| `dayWeight` | `1.0` | 昼の重み（正の有限数） |
| `nightWeight` | `1.0` | 夜の重み（正の有限数） |
| `clearWeight` | `8.0` | 第 1 段階：晴れの重み |
| `badWeatherWeight` | `2.0` | 第 1 段階：悪天候の重み |
| `rainWeight` | `3.0` | 第 2 段階：雨の重み |
| `thunderWeight` | `1.0` | 第 2 段階：雷雨の重み |
| `thunderCooldownEnabled` | `false` | 連続雷雨クールダウンを有効にするか |
| `thunderCooldownSegments` | `1` | 雷雨後に雷雨を抑制する天候区間数 |
| `weatherSegmentMinTicks` | `12000` | 1 天候区間の最短時間（ティック、12,000＝10 分） |
| `weatherSegmentMaxTicks` | `24000` | 1 天候区間の最長時間（ティック、24,000＝20 分） |

---

## 6. よくある質問（FAQ）

- **Q. `doDaylightCycle`（ゲームルールの時間経過）をオフにしている場合はどうなりますか？**  
  A. バニラの時間停止・クロック一時停止を尊重し、停止中は時間を進めません。`/cycle debug status` の `advanceTime` / `paused` で状態を確認できます。
- **Q. 設定ファイルを書き間違えて保存してしまいました**  
  A. 不正な JSON や範囲外の値は自動で拒否され、直前の正常な設定および `config/cycleweather.json.bak` が維持されます。起動時に破損していた場合も `.bak` から自動復元されます。
- **Q. 他の MOD と併用できますか？**  
  A. はい。同作者の `spawnvillage`・`timbervein` や Sodium / Lithium / Iris 等と独立して共存できます。

---

## 7. AI 利用の開示とライセンス

- **AI 利用の開示**: 本 MOD は **yatztaki** が要件設計・仕様策定・実機検証・品質レビューを主導し、実装・リファクタリング・ドキュメント・アイコン作成に生成 AI（Google Antigravity）の補助を活用して開発しました。
- **ライセンス**: MIT License（詳細は [LICENSE](LICENSE) を参照してください）。
