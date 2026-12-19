# Dashboard の構造と、どこを触ると何が動くか

コードと実機の動作の両方を読んだうえでまとめたもの。「あるコードを変えたら他のものも変わる」箇所を
はっきりさせることを目的にしている。

---

## 1. 全体の形

タブレットの画面（カード・設定・ブラウズ）は **Jetpack Compose のネイティブ画面**。
データは常駐サービスが集めてプロセス内に持ち、画面はそれを直接読む（HTTP は通さない）。
アプリ内蔵の HTTP サーバーは、**PC や他の端末のブラウザから開く設定画面**のためだけにある。

```
┌─ Android プロセス (app.dashboard) ───────────────────────────────────┐
│                                                                     │
│  MainActivity（Compose）                                            │
│   ├ DashboardScreen … カード 12 枚・フッター・通知バナー・ハムスター │
│   ├ SettingsPanel   … 設定（「全て保存」でまとめて保存）            │
│   └ BrowserScreen   … 簡易ブラウザ（WebView はここだけ）             │
│        ▲ 2 秒ごとに AppGraph.snapshot() を読む（DashboardViewModel）│
│                                                                     │
│  AppGraph（プロセスに 1 つ）                                        │
│   ├ ConfigStore（filesDir/config.json、StateFlow で変化を配る）      │
│   ├ Weather / Disaster / Feed / Memo / Spotify の各 Repository      │
│   ├ WifiMonitor / DeviceStatsMonitor                                │
│   ├ SettingsController（設定の書き換えの唯一の入口）                 │
│   ├ NoticePlayer（通知音の合成と、鳴らす間だけのメディア音量）       │
│   └ DashboardServer（Ktor CIO, :8080）… Web の設定画面と /api/*     │
│                                                                     │
│  DashboardService（前面サービス）… サーバー起動と定期取得の見回り    │
└─────────────────────────────────────────────────────────────────────┘
        ▲ adb forward tcp:8080（USB の PC）     ▲ 外向き HTTPS/HTTP のみ
        ▲ LAN（LAN 公開 ON のときだけ）          Open-Meteo / 気象庁 / 防災科研 /
                                                 RSS / Cloudflare Worker / Spotify
```

開発時の検証端末:

| 項目 | 値 |
|---|---|
| 端末 | Lenovo TB-X306F、Android 10（API 29） |
| 画面 | 横向きで 1280 x 800 dp（density 160） |
| メモリ | 1.8 GB |

地点・SSID・連携先などの実際の設定値は端末内の `filesDir/config.json` にあり、リポジトリには含まれない。

---

## 2. ファイルの役割

### Kotlin（`app/src/main/kotlin/app/dashboard/`）

| ファイル | 役割 |
|---|---|
| `AppGraph.kt` | プロセスに 1 つだけ持つ部品の置き場。サービス・画面・サーバーが同じ実体を使う。`snapshot()` が画面と Web の設定画面が読む全データ |
| `SettingsController.kt` | 設定の書き換え。アプリの設定画面と `/api/*` の両方がここを通る（全て保存・背景画像・PIN・LAN 公開・ホームアプリ・再取得） |
| `MainActivity.kt` | Compose の画面の重ね方、全画面化、消灯防止、明るさ（通常時／無操作時／通知中）、権限の確認 |
| `DashboardService.kt` | 前面サービス。サーバーを立て、15 秒（Spotify は 5 秒）ごとに各 Repository に声をかける |
| `BootReceiver.kt` / `LauncherMode.kt` | 起動・更新時のサービス起動 / ホームアプリ登録（`HomeAlias` の有効化） |
| `data/Models.kt` | **全データ構造**。`@Serializable` なので、変えると `config.json`・`/api/*`・Web の設定画面・モックが連動する |
| `data/Choices.kt` | アクセント色と通知音の候補。アプリと Web の設定画面の両方がこの一覧を使う |
| `data/CardLayout.kt` | カードの幅と並べ方（`Card`・`pack()`）、画面に収まるかの判定（3-2） |
| `data/TrainRepository.kt` | 運行情報（ODPT の本番とチャレンジの 2 つの API）、路線の一覧（`train-railways.json`、1 日 1 回） |
| `data/TodayRepository.kt` | 今日は何の日（Wikipedia の日付の記事の「記念日・年中行事」「できごと」をウィキ記法から地の文にする） |
| `data/CalendarRepository.kt` / `data/Ics.kt` | 予定表（iCloud の CalDAV か公開 URL）/ iCalendar の読み取りと繰り返しの展開 |
| `data/StocksRepository.kt` | 株価（Yahoo Finance のチャート API、非公式） |
| `data/CryptoRepository.kt` | 暗号通貨（CoinGecko の公開 API。値は `coins/markets`、チャートは折れ線なら `market_chart`・ろうそく足なら `ohlc`。期間・描き方ごとの結果を覚え、更新の間隔のうちは取り直さない） |
| `data/PhotoRepository.kt` | 写真（iCloud の共有アルバムを、新しい URL（photos.icloud.com/shared/album/…）は CloudKit の `records/resolve` → `records/query` で、古い URL は `sharedstreams` の `webstream` / `webasseturls` で読む。330 の置き場の変更に従う。画像の URL は署名付きで切れるので 30 分ごとに取り直し、`/api/state` には出さない） |
| `data/LyricsRepository.kt` | Spotify の全画面の歌詞（LRCLIB。時刻付きを優先し、無ければ曲の長さから目安の時刻を振る。503 は試し直し、`/api/get` がだめなら `/api/get-cached`、探し方ごとに失敗を切り離す。LRCLIB に時刻付きが無ければ NetEase Cloud Music。見つけた歌詞は `filesDir/lyrics/` に保存） |
| `data/HolidayRepository.kt` | 国民の祝日（内閣府の CSV、`holidays.csv`、週 1 回） |
| `data/Astro.kt` / `data/Countdown.kt` | 月の満ち欠け（Meeus の式）/ カウントダウンの行事の日時 |
| `data/WallpaperStore.kt` | 背景画像（`filesDir/wallpaper.jpg`）。縮小と写真の向きの補正をしてから置く |
| `data/ConfigStore.kt` | `config.json` の読み書き、`configVersion` の +1、`sanitize*`（値域の固定）、`flow`（StateFlow） |
| `data/*Repository.kt` | 各データ源。自分の取得間隔とバックオフを持つ。1 つ失敗しても他は止まらない |
| `data/JmaAreaLocator.kt` | 緯度経度 → 気象庁の市町村（3-8） |
| `data/Words.kt` | 今日の単語の辞書（同梱） |
| `server/DashboardServer.kt` / `server/Auth.kt` | Web の設定画面の配信、API、PIN・セッション・loopback 判定・CSRF |
| `sound/NoticePlayer.kt` | 通知音の合成（AudioTrack）とメディア音量の一時変更（3-4） |
| `ui/theme/Theme.kt` | 色（ダーク・ホワイトの `Palette`、3-3）・アクセント色（`LocalAccent`）・文字サイズ（`tu`・`vh`） |
| `ui/common/Common.kt` | カードの枠（`WdCard`）、アイコン（SVG パスから作る）、数字の桁揃え |
| `ui/dashboard/DashboardViewModel.kt` | 2 秒ごとの取得、防災通知・充電の検知、タイマー、強震モニタとジャケット画像 |
| `ui/dashboard/DashboardScreen.kt` | カードの並べ方（3-2）、フッター、通知バナー、焼き付き防止のずらし |
| `ui/dashboard/SimpleCards.kt` / `ChartCards.kt` / `RichCards.kt` | 各カード |
| `ui/dashboard/RadarScreen.kt` / `CryptoScreen.kt` / `Fullscreen.kt` | 雨雲レーダー・暗号通貨の全画面と、その共通の枠（戻る・「暗くしない」） |
| `data/RainForecast.kt` | 降り始めの予報（気象庁の降水ナウキャストの地点の画素。読めなければ時間別予報）。通知に使う |
| `ui/dashboard/CryptoCard.kt` | 暗号通貨（値・変化率・高値と安値、折れ線かろうそく足のチャートを 1 つ。見出しの右の「−」「＋」で期間を変える） |
| `ui/dashboard/InfoCards.kt` / `SkyCards.kt` / `AnalogClock.kt` | 運行情報・今日は何の日・予定表・株価・カウントダウン / 雨雲レーダー・日の出と月 / アナログ時計 |
| `ui/dashboard/CalculatorCard.kt` / `PhotoCard.kt` | 計算機（上に横長の表示、下に鍵盤。`Calc` は BigDecimal で掛け算・割り算を先に計算）/ 写真 |
| `ui/dashboard/NowPlaying.kt` / `BigClock.kt` / `TyphoonScreen.kt` | 全画面: Spotify（ジャケットを押すと歌詞）/ 時刻 / 台風の進路図（気象庁の `forecast.json` と `specifications.json`、`DisasterRepository.typhoonTrack()`） |
| `ui/settings/SpotifyEditor.kt` | Spotify の全画面の編集画面（設定の「全画面モードを編集する」）。見本の `NowPlayingScreen` を編集モードで描き、部品のドラッグで位置・右上の＋で大きさ・左下の歯車で右にその部品の設定を開く。見た目は `spotify.layout`（`SpotifyLayout`。位置は「はみ出さない範囲の割合」なので、画面の大きさが違っても外に出ない）。終えるときに保存するか尋ねる。歌詞の出典の文字だけは変えられない |
| `ui/dashboard/WeatherIcon.kt` / `Hamster.kt` / `GlobeData.kt` | 天気アイコン、回し車のハムスター、Wi-Fi カードの地球儀の海岸線 |
| `ui/settings/SettingsScreen.kt` / `SettingsWidgets.kt` | アプリの設定画面と部品 |
| `ui/browser/BrowserScreen.kt` | ブラウズとお気に入り（3-9） |
| `data/Widgets.kt` | 自作カードの設定と値の形（`WidgetDef`・`WidgetData`）、値の場所 `JsonPick`、応答・送られた本文の読み取り `WidgetRead`、しきい値 `WidgetLevel`、書式、設定の整え `WidgetSanitize`、ひな形（3-18） |
| `data/WidgetRepository.kt` / `data/LanHttp.kt` | 自作カードの取得（URL・死活監視）・送られた値の取り込み・履歴（`widgets-data.json`）・しきい値の通知 / LAN の機器だけに使う平文 HTTP/1.1 の GET（3-18） |
| `ui/dashboard/WidgetCard.kt` / `WidgetScreen.kt` / `ui/settings/WidgetsPane.kt` | 自作カード（数値・メーター・一覧・文字・監視）/ 24 時間の履歴の全画面 / 設定の面（「試しに取得」と JSON の木） |

### Web（`app/src/main/assets/web/`）— PC・LAN から開く設定画面だけ

| ファイル | 役割 |
|---|---|
| `settings.html` / `js/settings.js` / `css/settings.css` | 設定画面（左メニュー + 面、左下に「全て保存」） |
| `js/widgets.js` | 「自作カード」の面（入力欄は JS で組み立て、文は `L()`。`settings.js` の `collect()` / `render()` から呼ぶ） |
| `login.html` | LAN から PIN でログインする画面 |
| `css/tokens.css` | 色などの変数 |

---

## 3. 「ここを変えると、あれも変わる」一覧

### 3-1. 新しいカードを足すとき

1. `Models.kt` … `DisplayConfig` に `showFoo: Boolean = true`
2. `CardLayout.kt` … `Card` に `FOO(幅, 最小の幅, "名前", "English name", "showFoo", …)` を足す。`DashboardScreen.kt` の `Card()` の `when` に 1 行
3. `SettingsScreen.kt` … `Pane` に項目（日本語と英語の名前）を足し、`PaneContent()` に面を書く（文はすべて `L("日本語", "English")`）
4. `settings.html` … メニュー（`<i class="dot" data-w="showFoo">`）と面、面の中に `<input type="checkbox" data-w="showFoo" data-card>`
   （`data-card` を付けると、表示に切り替えたときに画面に収まるかを確かめる）。書いた日本語の対訳を `js/i18n-en.js` に足す
5. `tools/mock-server.mjs` … `config.display` に `showFoo`、`CARDS` に幅と名前、`CARD_EN` に英語の名前

Web 側の真偽値は `data-w` を書くだけで保存対象になる（`settings.js` の `collect()` が全部拾う）。
`select` と配列は `collect()` と `render()` の両方に 1 行ずつ足す。

### 3-2. カードの幅と並び

自動で並べるときの幅は `CardLayout.kt` の `Card` の `span`（24 列中いくつ分か）で決まる。
`min` はそれ以上縮めると中身が崩れる幅で、1280x800dp の横向きのタブレットで実際に縮めて決めた
（例: 日の出・月 7、防災 7、天気 7、今日の単語 4。日の出・月は幅が狭いと月の円盤が右の文字を潰していたので、円盤を幅からも制限した）。

| 行 | カード（列数） |
|---|---|
| 1 | 時刻 8 ・ 天気 8 ・ 防災 8 |
| 2 | LINE メモ 10 ・ 時間別予報 9 ・ Spotify 5 |
| 3 | Wi-Fi 6 ・ 端末 10 ・ ニュース 8 |
| 4 | 週間予報 12 ・ タイマー 6 ・ 今日の単語 6 |
| （追加） | アナログ時計 6 ・ 予定表 9 ・ 運行情報 9 ・ 雨雲レーダー 8 ・ 日の出と月 8 ・ カウントダウン 8 ・ 今日は何の日 8 ・ 株価 10 ・ 暗号通貨 8 |

追加のカードは既定で非表示（`DisplayConfig.show*` の既定が false）。既定の 12 枚で横向きの画面がちょうど 4 行埋まるため、
既定で出すと更新しただけで画面に収まらなくなる。表示するには、先にほかのカードを非表示にする。

非表示のカードが空けた列は `pack()` が同じ行に残ったカードへ比例配分する（端数は最大剰余法）。
縦向きと、横でも幅が 840dp 未満の端末では 2 列（時間別予報だけ全幅）にして縦にスクロールさせる。

**画面に収まるかの判定**（`CardLayout.fit()`）: 横向きでは 1 行に最低 `minRowDp()`（画面の高さの 20%、120〜160dp）を要り、
カードを並べられる高さ（ダッシュボードが実測して `CardLayout.measured` に入れる）に入る行数を上限にする。
カードの文字や図は画面の高さに比例させている（`vh`）ので、下限も高さに比例させた。
高さ 800dp の横向きのタブレットで 4 行（既定の全カード）まで。縦向き・幅の狭い端末は元からスクロールするので判定しない。

**週間予報を縮めて詰める**（`CardLayout.rows()`）: 横向きで上限の行数を超えるときは、週間予報の幅を 12 列から
`DAILY_MIN_SPAN`（元の半分の 6 列）まで 1 列ずつ縮め、空いた列に後ろのカードを並べる。縮める幅はできるだけ小さくし、
まず並び順のまま詰め、それでも入らなければ `pack(backfill = DAILY)` で、今の行に入らなかった後ろのカードを週間予報の行へ戻す。
半分まで縮めても収まらないときだけ「収まらない」とし、設定画面が理由を出して止める（メッセージにもその旨を書く）。
縮めた週間予報は中身（1 日 92dp の列）を横にスクロールさせ、続きのある側の端をぼかし、凡例を短くする。
例: 既定の 12 枚にアナログ時計（6 列）を足すと、4 行目が「週間予報 6 ・ タイマー 6 ・ 今日の単語 6 ・ アナログ時計 6」になる。

| どこで | 何をする |
|---|---|
| アプリの設定画面（`SettingsPanel.update()`） | カードを表示に切り替えて収まらなくなるなら、理由をダイアログで出して切り替えない |
| Web の設定画面（`input[data-card]`） | 同じ判定を `POST /api/layout/check` で問い合わせ、収まらなければ理由を出してチェックを戻す（収まれば返ってきた配置を下書きにする） |
| `SettingsController.saveAll()` | 上の 2 つをすり抜けた保存を `cards_overflow` で断る |
| `DashboardScreen` | それでも収まらない設定（画面の小さい端末へ持ち込んだ等）は、詰め込まずに 1 行の高さを保って縦にスクロールし、フッターに注意を出す |

カードを増やさない変更（減らす・並びはそのまま）は、元から収まっていなくても止めない。

**利用者の配置**（`DisplayConfig.cardLayout`）: 設定画面の「カードの配置」で、横向きの 4 行（`LAYOUT_ROWS`）を縮めて描き、
カードの右の壁をドラッグして幅を変える（`CardLayout.resize()`。右へは右隣を最小まで縮めてから行末の空きを使い、左へは自分を最小まで縮めて右隣へ渡す）。
カードを長押しして動かすと、別の行・同じ行の別の位置へ入れ替える（`CardLayout.move()`。行き先の行に空きが足りなければ `squeeze()` でその行のカードを最小の幅まで縮め、それでも入らなければ元に戻して理由を出す）。
途中の空の行はそのまま保存する（4 行のどこに置いたかを保つ。末尾の空の行だけ `trimEnd()` で落とし、ダッシュボードはカードの無い行を飛ばす）。
1 度でも動かすと `cardLayout` に行ごとの幅が入り、以後は `rows()` がその幅のまま並べる。行の合計が 24 列に満たなければ右端は空いたまま。
カードの下の壁をドラッグすると高さ（`CardSlot.height`、行の単位）が変わる（`CardLayout.setHeight()`）。縦に伸ばしたカードの下の行では、その列を飛ばして左から並べる（`positions()`）。
右端から押し出されるカードが出るか 4 行を越えるなら、入る所までしか伸ばさない。幅の変更・入れ替え・追加も `positions()` で成り立つかを確かめ、成り立たなければ止める（動かしたカードの高さは 1 に戻して再度試す）。
`DashboardScreen` は `grid()` の位置（行・列・幅・高さ）で 24 列の格子に置く（カードの掛かっていない行は詰める）。
カードを枠の外で離すと外し（`remove()` と表示の切り替え `Card.show`）、「使っていないカード」から枠へ動かすと足す（`insert()`）。どちらもアプリの `update()` を通るので `adjust()` の検査が効く。
空なら自動（上の計算）。「自動の並べ方に戻す」は、自動では収まらないとき（`autoMessage()`）は止める。縦向きでは配置の順番のまま 2 列に並べる。

**カードを増やすとき**（`CardLayout.adjust()`。アプリの `update()`・`/api/layout/check`・`saveAll()` が同じものを使う）:
自動のままで収まるなら自動のまま。収まらなければ、いまの自動の並びを利用者の配置に切り替えて `place()` で入れる。
`place()` は、元の幅が入る空き → 空いている行 → ほかのカードを最小の幅まで縮めれば入る行（いちばん余裕のある行。`squeeze()` で新しいカードにも幅を分ける）の順に探し、
どこにも入らなければ理由を返して追加を止める。非表示にしたカードは配置から抜く（その分は空く）。

### 3-3. アクセント色

候補は `Choices.kt` の `Accents.ALL`。`ConfigStore.sanitizeDisplay()` は候補に無い色を既定に戻す。
画面では `LocalAccent` として配り、グラフの線・メーター・ドラムの帯・設定画面のスイッチなどが追従する。
Web の設定画面は `/api/settings` の `choices.accents` から選択肢を作るので、HTML は触らなくてよい。

アクセント色に追従しない色（意味が色に紐づくもの）: 週間予報の気温バー（寒色→暖色）、
防災・Spotify・今日の単語・LINE メモの枠と見出し（琥珀／緑／赤／紫の役割色）。

**テーマ**（`display.theme` = `dark` / `light`）: `Theme.kt` の `DarkPalette` / `LightPalette` を `Wd.palette` に入れ替える。
`Wd.Text` などは毎回 `Wd.palette` から読む Compose の状態なので、テーマを変えると読んでいる所がすべて描き直される。
色を画面の外（トップレベルの `val`）に写し取ると追従しなくなるので、関数か getter にすること。
ホワイトでは強調色を少し濃くして配り（`LocalAccent`）、白に近い色（月・雪・地球儀の陸・強震モニタの地図の反転）は別の色にする。
強調色で塗ったボタンの文字は、テーマによらず `Wd.OnAccent`（暗い色）。

**背景画像**（`Config.wallpaper`）: 画像は `WallpaperStore` が `filesDir/wallpaper.jpg` に置き、設定には時刻（`imageSetAt`）だけを持つ。
ダッシュボードは `imageSetAt` が変わったときだけ読み直し、`display.cardOpacity` の不透明度でカードの面を透かす（`Wd.cardAlpha`）。
選ぶ・外すはその場で保存する操作で、「全て保存」の差分（`ConfigPatch`）には含めない。

### 3-4. 通知音

音はすべて `NoticePlayer` がその場で合成する（音源ファイルは持たない）。音色は `Choices.kt` の `Tones.ALL`、
どれを鳴らすかは `NotificationConfig`（`disasterTone` / `chargingTone` / `timerTone`）。

| 音 | 鳴らす所 |
|---|---|
| 防災の切り替わり | `DashboardViewModel.checkDisaster()` |
| 充電の抜き差し | `checkCharging()`（抜いたときは音の高さの並びを逆にする） |
| タイマー | `tickTimer()` → `NoticePlayer.startRing()`（2 秒ごと、約 40 秒） |
| 試聴 | アプリの設定画面、Web の設定画面（`POST /api/sound/preview`、タブレットから鳴る） |

音色は 22 種。id は英小文字だけにする（モックが正規表現 `Tone\("([a-z]+)"` で読むため）。

**音量は合成のゲインではなく端末のメディア音量で作る。** ゲインで絞ると端末の音量が小さいときに通知まで
小さくなるため。鳴らす直前に元の音量を 1 回だけ覚えてメディア音量を設定値へ動かし、
180ms 待ってから鳴らし（音量の変更は非同期に効く）、鳴り終わったら戻す。
重ねて鳴ったときは戻す時刻を延ばすだけ（戻す先を「通知のために上げた音量」にしないため）。
`MainActivity.onPause()` でも必ず戻す。

副作用として、ブラウズで動画を見ている最中に通知が鳴ると、その 1〜2 秒だけ動画の音量も変わる。

### 3-5. 設定の保存（「全て保存」）

どちらの設定画面も、各面の変更を溜めて 1 回にまとめて送る。

| | アプリ | Web |
|---|---|---|
| 溜める所 | `SettingsScreen.kt` の `Draft` | 画面上の入力そのもの（`collect()` が組み立てる） |
| 未保存の判定 | `Draft` が保存済みの値と違う | `collect()` が読み込み直後と違う |
| 閉じるとき | 「未保存の変更があります。」のダイアログ | ブラウザの `beforeunload` の確認 |
| 保存 | `SettingsController.saveAll()` | `POST /api/settings`（中身は `SaveAllRequest`） |

- `display` などは差分ではなく**置き換え**。だから送る側は常に全項目を組み立てる
- LINE メモのトークンは書き込み専用。入力されたときだけ送り、読み出す経路は無い
- その場で効かせる操作（背景画像・ホームアプリ登録・PIN・LAN 公開・Spotify の連携と解除・再取得）は「全て保存」に含めない
- 取得先に関わる値（地点・単位・防災・ニュース・メモ・Spotify・運行情報・予定表・株価・暗号通貨）が変わったら、`saveAll()` が待たずに取り直す
- 秘密の値（メモの端末トークン、ODPT のトークン、iCloud の App 用パスワードと公開 URL）は書き込み専用。`PublicConfig` には「設定済みか」だけを出す
- アカウントの要らない取得先（今日は何の日・株価・暗号通貨・祝日）は、そのカードを表示しているときだけ通信する
- 値域は `ConfigStore.sanitize*` が固定する。許可リストに無い値は黙って既定に戻る

### 3-6. 設定の変化の伝わり方

`ConfigStore.update()` が保存のたびに `configVersion` を +1 し、`flow`（StateFlow）に流す。

- 画面（`DashboardScreen` / `SettingsPanel` / `BrowserScreen`）は `flow` を購読して描き直す
- `MainActivity` は `configVersion` の変化で明るさを当て直す
- Web の設定画面は読み込み時と保存の応答で最新を受け取る。アプリ側の設定画面は、手元で編集していなければ
  他の端末からの保存に追従する

### 3-7. 気象庁の警報エンドポイントは移動済み

**使うのは `bosai/warning/data/r8/{府県コード}.json`。**
以前の `bosai/warning/data/warning/{府県コード}.json` は**気象庁が更新を止めている**。
2026-09-21 に確認した時点で、全国どの府県も `last-modified` が 2026-05-28 のまま止まっており、
実際には大雨警報が出ている日に 4 か月前の濃霧注意報を壁に出し続けていた。
200 が返り JSON も正しい形なので、**取得の失敗としては検知できない**のが厄介な点。

新しい方は形がまったく違う:

| | 旧 `data/warning/` | 新 `data/r8/` |
|---|---|---|
| 最上位 | オブジェクト 1 つ | **文書の配列**（大雨・土砂災害・風・波・雷…） |
| 区域 | `areaTypes[0].areas[].code` | 一次細分 `warning.class10Items[].areaCode`、市町村 `warning.class20Items[].areaCode` |
| 種別 | `areas[].warnings[]` | `class20Items[].kinds[]`（一次細分も同じ形） |
| 見出し | 1 つ | **文書ごとに 1 つ** |

`DisasterRepository` は**全文書から対象の市町村の行を集めて束ねる**（3-8）。束ねないと最後に読んだ 1 種類しか出ない。

見出しは**文書 1 本だけ**を出す（5 本つなぐとカードから溢れる）。選ぶのは、その市町村に出ている文書のうち
**段階がいちばん高いもの**（同じ段階なら新しいもの）。

**種別コードは、どの文書から来たものも 1 つの表（`WARNING_KINDS`）で引く。**
表は気象庁の警報ページ（`bosai/warning/`）のスクリプトが持つ対応表を写したもの
（2026-09-21 確認、全 33 件）で、名前もページの表示に合わせてある。

| 種別 | レベル２ | レベル３ | レベル４ | レベル５ |
|---|---|---|---|---|
| 大雨 | 10 注意報 | 03 警報 | **43 危険警報** | 33 特別警報 |
| 土砂災害 | 29 注意報 | 09 警報 | **49 危険警報** | 39 特別警報 |
| 高潮 | 19 注意報 | 08 警報 | **48 危険警報** | 38 特別警報 |

それ以外（風・雪・波・雷など）は段階の付かない従来の名前。洪水（04/18）は表に無く、
気象庁のページでは河川ごとの氾濫情報として別に扱われている（Dashboard は未対応）。
表に無いコードは推測せず「コードNN」と出し、赤（警報扱い）にする。

エンドポイントを疑うときは、**気象庁の警報ページをブラウザで開いて通信を見る**のが早い
（`https://www.jma.go.jp/bosai/warning/#area_type=offices&area_code={府県コード}`。既定の東京都なら `130000`）。

### 3-8. 警報・注意報の対象は「天気の地点がある市町村」

防災の地域は設定に持たない。天気の地点（`Config.location`）の緯度経度から、
気象庁の市町村区分（`area.json` の `class20s`）を自動で決める。
天気と防災を別々に選ばせると、地点を変えたときに片方だけ古いまま残るため。

決め方は気象庁の警報ページにある「現在地」ボタンと同じ（`JmaAreaLocator`）:

1. `common/const/class20relm.json`（市町村ごとの外接矩形、約 140KB）で、点を含む候補に絞る
2. 候補の境界 `common/const/geojson/class20s/{コード}.json`（1 件数 KB）で、点が内側にあるかを偶奇判定する
3. どれの内側にもなければ（海岸線や湖の上の点）、矩形の中心がいちばん近い市町村。
   ただし 30km より遠ければ見つからない扱い（国外の地点で日本のどこかを返さないため）

府県予報区は `area.json` の親を `class20s → class15s → class10s → offices` とたどって決める。
結果は `filesDir/disaster-area.json` に、どの緯度経度について決めたかと一緒に保存し、地点が変わったときだけ決め直す。

一次細分区域（北部・南部など）は使わない。区域内のどこか 1 か所に出ていれば区域全体に出るので、
自分の市町村より強く出ることがある（実際に、市町村は強風注意報なのに区域では暴風警報と出ていた）。

### 3-9. ブラウズのお気に入り

お気に入りは `Config.browser.favorites` に入り、`ConfigStore.updateFavorites()` だけが書き換える
（重複・件数 30・名前 80 文字の上限が必ず効く）。`PublicConfig` には載せない（どこを見ているかは生活の様子が出るため）。

| 操作 | 場所 |
|---|---|
| ☆／★（登録・解除） | ツールバー。登録時は名前を聞く（題名かホスト名を全選択して出す） |
| ☰ → お気に入り | 一覧。名前を押すと移動、右端の **⋮** から「名前を変更」「削除」 |

- ページ内で履歴だけ書き換えるサイト（YouTube など）は `onPageStarted` を通らないので、`doUpdateVisitedHistory` でも URL を拾う
- 題名は `onPageFinished` の時点ではまだ入っていないことがあるので、`WebChromeClient.onReceivedTitle` を主に使う
- WebView が使えない端末では、落とさずに案内を出す

### 3-10. LAN 公開

`SettingsController.setLanEnabled()` → 設定を保存 → `DashboardServer.restartLater()`（300ms 後に `0.0.0.0` で張り直す）。
PIN が無ければ有効にできない。有効中は `lanSettingsUrl()`（Wi-Fi の IP から組み立てる）を設定画面に出す。

- loopback（タブレット自身・USB の PC）は認証不要。LAN の端末は PIN でログインしたセッションが必要
- `/api/*` はすべて認証が必要。ログインしていない LAN の端末にはログイン画面しか返さない
- XForwardedHeaders は入れない（`X-Forwarded-For` で loopback を偽装されないため）

以前の LAN 公開ボタンが効かなかったのは、タブレットの歯車の設定画面が WebView の中にあり、
その WebView が `confirm()` のダイアログを出せず（`WebChromeClient` が無いとキャンセル扱いになる）、
処理がそこで止まっていたため。いまは確認をアプリのダイアログで出す。

### 3-11. ポート 8080 は固定

変えると `adb forward`・ブラウザの URL・**Spotify の Redirect URI** が同時に壊れる。
Spotify は平文 HTTP の折り返しを 127.0.0.1 にしか認めないので、連携はタブレット本体か USB の PC から行う。

### 3-12. Android の版ごとの違い

| 版 | 違い | 対応している所 |
|---|---|---|
| 7.0（API 24） | Let's Encrypt のルート（ISRG Root X1/X2）を持たない。天気の Open-Meteo が該当 | `network_security_config.xml` で同梱のルートも信頼（`res/raw/isrg_root_x*.pem`） |
| 7.x（API 24/25） | PBKDF2WithHmacSHA256 が無い | `Auth` が SHA1 に落とす |
| 8.0（API 26） | 裏からのサービス起動の制限、通知チャネル | `startForegroundService()` → 5 秒以内に `startForeground()` |
| 9（API 28） | 平文 HTTP が既定で禁止 | 127.0.0.1 と強震モニタのホストだけ許可 |
| 10（API 29） | 裏から Activity を前面に出せない。SSID に位置情報の権限と位置情報サービスが要る | ホームアプリ登録、Wi-Fi カードの案内 |
| 12（API 31） | `WifiInfo` は `NetworkCapabilities.transportInfo` から。裏からの前面サービス開始の制限（起動時・更新時は例外） | `WifiMonitor`、`BootReceiver` |
| 12・12L（API 31・32） | 精密な位置情報（FINE）だけを求めると要求ごと無視される。COARSE も一緒に求める必要がある（SSID が出なくなっていた） | マニフェストと `MainActivity.requestNeededPermissions()` |
| 13（API 33） | 通知の実行時権限。SSID は「付近のデバイス」権限。テーマアイコン（単色） | `MainActivity.requestNeededPermissions()`、`ic_launcher_monochrome.xml` |
| 14（API 34） | 前面サービスの種別が必須 | `specialUse`（マニフェストに用途の説明も書く） |
| 15（API 35、いまの targetSdk） | 全画面表示の強制。起動時に始められない前面サービスの種別（`dataSync` など。`specialUse` は対象外） | システムバーを隠し、切り欠きの分だけ余白を取る |
| 15 以降 | 16KB ページサイズの端末 | 同梱のネイティブライブラリ（Compose の `libandroidx.graphics.path.so`）は 16KB 整列済み |
| 16（API 36） | targetSdk を 36 にすると、大画面での向き・サイズ固定の指定が無視される | いまは targetSdk 35。上げるときに確かめる |

メーカー独自の省電力（自動起動の管理など）は OS の版と関係なく常駐を止め得る。設定画面の
「電池の最適化から除外する」と、README の「メーカー独自の省電力制御」で扱う。

### 3-13. 表示の言語（日本語 / 英語）

`DisplayConfig.language`（"ja" | "en"）を `ConfigStore` が読み込み・保存のたびに `Lang.current` に入れる。

- **アプリ（Kotlin）** … 文は `L("日本語", "English")` で、使う場所に両方を並べて書く（strings.xml は使わない）。
  画面だけでなく、取得先のエラー・通知・Web の設定画面へ返す選択肢の名前（`SettingChoices.ALL`）も同じ仕組みで切り替えるため。
  `Lang` の値は Compose の状態なので、`L` を呼んだ画面は言語を変えると描き直される。
  **トップレベルや `object` の `val` に `L(...)` を入れた一覧を持たせない**（最初の 1 回の言語で固まる）。`val X get() = listOf(...)` にする
- **気象庁の値** … 判定（警報か注意報か・通知の比較）は日本語のまま行い、出す直前に `Jma` で英語に直す。
  震央（`en_anm`）・市町村と府県（`area.json` の `enName`）・台風の名前（`name.en`）は気象庁の英語を別の項目に持つ。
  台風の位置の表現（「小笠原近海」）は英語が無いので、英語では緯度経度にする
- **英語の名前を持つ取得先** … 運行情報（ODPT の `{ja, en}`）・地名検索（Open-Meteo を日英両方で引き、`LocationConfig.nameEn` に入れる）・
  今日は何の日（英語では英語版 Wikipedia の onthisday）
- **Web の設定画面** … サーバーが `<html lang>` に言語を入れて返し、`js/i18n.js` が HTML に書いた日本語を `js/i18n-en.js` の対訳で置き換える
  （置き換えの単位は「文字と文中の要素だけを含む要素」の innerHTML）。`settings.js` が組み立てる文は `L("日本語", "English")`
- 言語を変えて保存すると、取得先を取り直す（`SettingsController.sourcesChanged`）。常駐の通知も出し直す

### 3-14. 動かせる地図（飛行機・船舶）

`ui/map/TileMap.kt` の `TileMapController` が、ドラッグ・「＋」「−」・「現在地に戻る」・タイルの取得を受け持つ（雨雲レーダーと同じ動き）。
画面に依らない作りなので単体テストしてある。飛行機は `FlightTracker`（地図の中心のまわりを 15 秒ごと、大きく動かしたらすぐ）、
船舶は `ShipStream`（aisstream.io の WebSocket に地図の範囲を伝える）。どちらもカードが見えている間だけ動く（`DashboardViewModel.mapTick()`）。
雨雲レーダーは雨雲の重ね方が違うので、いまは `DashboardViewModel` の中の別の実装のまま。

### 3-15. 設計の方針（2026-10-04 の見直し）

| 案 | 判断 | 理由 |
|---|---|---|
| Jetpack Compose への統一 | 済（元から） | XML のレイアウトは無い（`res/layout` が無い）。残る XML はアイコン・テーマ・ネットワーク設定だけ |
| MVVM + Clean Architecture、Hilt による DI | Hilt は入れない。新しい機能は「取得（Repository）・状態（Controller / Tracker）・画面」に分け、依存はコンストラクタで渡す | 部品は `AppGraph`（手書きの DI）がサービス・画面・内蔵サーバーで同じ実体を共有しており、Hilt に移しても得るものが少ない（1 つのプロセス・1 人の開発）。KSP とアノテーション処理でビルドが重くなり、古いタブレットに向けた構成を崩す危険が大きい |
| テストの拡充 | 済 | 単体テスト（JUnit・Coroutines Test・Turbine・Ktor MockEngine）と Compose UI テスト。README の「テスト」 |

### 3-16. プリセット

- 使用中のプリセットの中身は、いまの `Config` そのもの。切り替えるときに `PresetController` が、いまの設定を使用中のプリセットの控え（`Preset.config`）に書き、切り替え先の控えを `Config` に戻す。設定の保存の経路（`saveAll()`・Web の設定画面）はプリセットを知らなくてよい
- 切り替えても変わらないもの（`PresetController.keep()`）: ブラウズのお気に入り・LAN 公開と PIN・設定の PIN・プリセットの一覧。LAN と設定の PIN を含めないのは、PIN の無いプリセットへ切り替えるだけで守りが外れるのを防ぐため
- 背景画像は `filesDir/presets/{id}.jpg` に控える（`WallpaperStore.stash()` / `restore()`）
- `Config` を足したら、プリセットにも自動で入る。切り替えても変えたくないものは `keep()` と `strip()` に足す
- Todo（`filesDir/todo.json`）は設定ではなくデータなので、プリセットに入らない

### 3-17. 焼き付き防止のずらしと全画面

ずらし（`burnInShift()`）は、カードだけでなく全画面（Spotify・時刻・雨雲レーダー・暗号通貨・飛行機・船舶・台風・写真のスクリーンセーバー）と通知のバナーを含む `Box` に掛ける。以前はカードの `Column` だけに掛けていて、全画面の間は止まっていた。

2026-10-08 から、全画面の層は別の `Box` にして、`display.fullscreenShiftEnabled`（設定 → 画面の「全画面表示でもシフトする」）がオフのときはずらさない（カードの層はずらし続ける）。時刻の全画面の位置ずらし（`BigClock.kt` の `DRIFT`）も同じ設定に従う。通知のバナーは、全画面が開いていれば全画面の層と同じだけずらす。

### 3-18. 自作カード

- カードは `WIDGET1`〜`WIDGET4` の 4 枚に固定（配置・プリセット・時刻での切り替えは他のカードと同じ仕組みに乗せるため。数を可変にすると `CardLayout` の `enum` と配置の保存の形が変わる）。設定は `Config.widgets`
- **取った値の意味が変わる設定**（取得のしかた・見せ方・URL・値の場所・倍率など、`WidgetDef.dataKey`）を変えたら、前の値と履歴を捨てる。見出し・しきい値・通知の変更では捨てない
- **平文の http:// は LAN だけ**: `network_security_config.xml` はアプリ全体の平文を禁じている（localhost と強震モニタだけ例外）。Home Assistant などの LAN の機器のために全体の平文を許すと、ほかの取得先がまちがって平文になっても気づけなくなる。そこで `LanHttp`（Socket で HTTP/1.1）を別に持ち、名前を引いたアドレスが**すべて**プライベートなときだけ、引いたアドレスへそのままつなぐ（引き直しで外へ向ける DNS rebinding を避ける）。`https://` はこれまでどおり共有の Ktor（OkHttp）
- 死活監視の `tcp://` はつながるかだけを見る（Socket の connect。平文の HTTP の規則とは関係ない）
- ヘッダーの値（トークン）は書き込み専用（`PublicConfig` には `headerSet` だけ）。URL のホストを変えたら消す（保存済みのトークンを新しい送り先へ送らない。LINE メモの送り先と同じ考え）。「試しに取得」も、同じホストのときだけ保存済みの値を使う
- 外から送る口（`POST /api/widgets/{id}`）は `NotifyGate` の別の実体で守る（トークン違い 10 回で 10 分締め出し）。間隔は 50 ms（4 枚へ続けて送れるように）。トークンは「外からの通知」と別
- 取得はカードごとのコルーチンで、遅い 1 枚が見回り（15 秒）や他のカードを止めない。失敗したら 2 分（間隔がそれより短ければ間隔）で試し直す
- しきい値の通知は `AppGraph.externalNotices`（外からの通知と同じ受け口）に流し、画面がバナーと音を出す。起動して最初の値では知らせない（再起動のたびに鳴らないように）
- 履歴は 5 分の区切りに 1 点（同じ区切りの中は新しい値で置き換え）、24 時間ぶん。`filesDir/widgets-data.json` に 10 秒まとめて書く（サービスの終了時にも書く）
- プリセット: `keep()` が外から送る口（オン・オフとトークン）をいまのものに保ち、ヘッダーの値は同じ送り先・同じ名前のときだけいまの値を引き継ぐ

---

### 3-19. 追加した仕組み（2026-12-19）

- **APK の署名**: `ApkSignature.verify()`（Tink の `Ed25519Verify`。`java.security` の Ed25519 は API 33 以降なので使わない）。`AppUpdater.download()` が SHA-256 の後に `.sig` を取り、合わなければ APK を消して失敗にする。鍵・署名は `tools/sign-apk.mjs`、`build-apk.sh` が呼ぶ。公開鍵を変えると古い版から更新できなくなる。
- **プライバシーモード**: 3 段（そのまま / `privacyMasked` = ぼかす / `privacyCards` = 全部伏せる）。`PrivacyState.covers()` を、全画面を開く・閉じる、通知の本文、カメラの取得の判定に使う。自動（`privacyAuto`）は `PrivacyState.tick()` を `DashboardService` の 15 秒ごとの見回りが呼ぶ。新しいカードを足すときは、伏せるべきなら `DEFAULT_PRIVACY_CARDS` に足す（既存の設定は変えない）。
- **カメラ**: `CameraRepository`（https は Ktor、LAN の http は `LanHttp`）。取得は `DashboardViewModel.cameraTick()`（表示中・伏せていないときだけ）。一覧は「全て保存」を通さず `/api/camera/config` へその場で保存（パスワードは書き込み専用）。`PresetController.keep()` はカメラ・Webhook を引き継ぐ。
- **声の操作**: `VoiceCommands.parse()`（純粋な関数）→ `DashboardViewModel.voiceCommand()`。全画面の開閉は `openRequests` を `DashboardScreen` が受ける。
- **Webhook**: `HookRouter`（純粋な部分）と `DashboardServer` の `/api/hook/{name}`。口ごとに `NotifyGate`。
- **写真の全画面**: `photos.screensaverStyle`。コラージュのときだけ `DashboardViewModel` が 4 枚を持つ。

## 4. 設定画面の構造

左にメニュー、右に選んだ項目の設定だけを出す。ダッシュボードのカードは 1 枚 = 1 項目で、
そのカードに効く設定を同じ面に置く。メニュー項目の左の点は、いまそのカードを表示しているかを表す。

```
全体   … 言語 / 配色 / テーマ（色の基調・背景画像・カードの不透明度）/ 画面の明るさ / 場所 / 通知
カード … 時刻 天気 防災 LINE メモ 時間別予報 Spotify
         Wi-Fi 端末状態 ニュース 週間予報 タイマー 今日の単語
         アナログ時計 予定表 運行情報 雨雲レーダー 日の出・月 カウントダウン 今日は何の日 株価 暗号通貨
         飛行機 船舶 GitHub Todo 空気・体調 六曜・旧暦 今日の一句・名言 スマートホーム 自作カード ハムスター
端末   … ホームアプリ（電池の最適化を含む）/ ネットワーク（LAN 公開）
```

**「表示する」と「取得する」は別物**（防災・ニュース・LINE メモ・Spotify）:
「表示する」はカードを出すかどうか、「取得する」は通信するかどうか。

| Web の API | 扱うもの |
|---|---|
| `POST /api/settings` | 「全て保存」（`SaveAllRequest`: 公開設定・LINE メモ・Spotify・運行情報・予定表・写真・船舶（API キー）・GitHub・スマートホーム・自作カード） |
| `GET/POST /api/widgets/config` / `POST /api/widgets/test` | 自作カードの外から送る口（オン・オフ・トークン）/ 下書きのまま 1 回だけ取りに行く「試しに取得」 |
| `POST /api/widgets/{w1〜w4}` | 自作カードへ値を送る（`Authorization: Bearer`。CSRF は見ない） |
| `GET /remote` / `GET /api/remote/state` / `POST /api/remote/preset`・`timer`・`privacy` | スマホ向けリモコン（プリセット・タイマー・プライバシーモード。LAN 公開と PIN が要る） |
| `POST /api/layout/check` | カードの表示を切り替える前の「画面に収まるか」の確認と、合わせ直した配置・「カードの配置」に描く並び（横向きと縦向き。3-2） |
| `POST /api/wallpaper` / `POST /api/wallpaper/clear` | 背景画像の設定（本文は画像ファイル、25 MB まで）・解除 |
| `GET /api/train/railways` / `POST /api/train/railways/reload` | 運行情報の路線の一覧（設定画面で選ぶ）/ 読み直し |
| `POST /api/lan` | PIN と LAN 公開（PIN は PBKDF2 + ソルト、平文は保持しない） |
| `POST /api/device` | ホームアプリ登録 |
| `POST /api/sound/preview` | 通知音の試聴（タブレットから鳴る） |
| `GET /api/spotify/start` / `POST /api/spotify/disconnect` | Spotify の連携・解除 |
| `POST /api/refresh` | 全データの取り直し |
