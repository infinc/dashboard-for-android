package app.dashboard.data

import app.dashboard.i18n.L
import app.dashboard.i18n.Lang
import kotlinx.serialization.Serializable

/**
 * SSID が取得できない理由をそのまま UI に出すためのコード。
 * ダッシュボード上で欄を空白にせず、「なぜ出ないか」と「どうすれば出るか」を示すために使う。
 */
object SsidStatus {
    const val OK = "ok"
    const val PERMISSION_REQUIRED = "permission_required"
    const val LOCATION_SERVICES_OFF = "location_services_off"
    const val UNAVAILABLE = "unavailable"
}

/**
 * Wi-Fi の現在状態。
 *
 * リンク速度はいずれも Wi-Fi の物理リンクレートであり、実効スループットではない。
 * 実効スループット測定（スピードテスト）は本アプリでは行わない。
 */
@Serializable
data class WifiState(
    val connected: Boolean = false,
    val ssid: String? = null,
    val ssidStatus: String = SsidStatus.UNAVAILABLE,
    val linkSpeedMbps: Int? = null,
    /** 下り（受信）方向のリンク速度。API 29 未満では取れないので null。 */
    val rxLinkSpeedMbps: Int? = null,
    /** 上り（送信）方向のリンク速度。API 29 未満では取れないので null。 */
    val txLinkSpeedMbps: Int? = null,
    val rssiDbm: Int? = null,
    /** 0..4 に正規化した強度。バー表示用。 */
    val signalLevel: Int = 0,
    val band: String? = null,
    val frequencyMhz: Int? = null,
    val ipAddress: String? = null,
    val updatedAt: Long = 0L,
)

@Serializable
data class WeatherCurrent(
    val temperature: Double? = null,
    val apparentTemperature: Double? = null,
    val humidity: Int? = null,
    val windSpeed: Double? = null,
    /** 風向（風が吹いてくる方角）0..359 度。UI 側で N/NE などに変換する。 */
    val windDirection: Int? = null,
    val precipitationProbability: Int? = null,
    /** 直近 1 時間の降水量 (mm)。降水確率とは別の指標なので併記する。 */
    val precipitation: Double? = null,
    /** UV 指数。Open-Meteo の current には無いので時間別から現在時刻の値を拾う。 */
    val uvIndex: Double? = null,
    /** 視程 (m)。UI では km に直して出す。 */
    val visibilityMeters: Double? = null,
    /** European AQI（0 が最良）。Air Quality API から取るため天気とは別系統で失敗し得る。 */
    val aqi: Int? = null,
    /** PM2.5 (μg/m³)。AQI と同じ Air Quality API から取る。 */
    val pm25: Double? = null,
    val weatherCode: Int? = null,
    val isDay: Boolean = true,
)

@Serializable
data class WeatherHour(
    val time: String,
    val temperature: Double? = null,
    val precipitationProbability: Int? = null,
    val weatherCode: Int? = null,
)

@Serializable
data class WeatherDay(
    val date: String,
    val tempMax: Double? = null,
    val tempMin: Double? = null,
    val weatherCode: Int? = null,
    /** 1 日の降水量合計 (mm)。 */
    val precipitationSum: Double? = null,
    /** その日の降水確率の最大値 (%)。 */
    val precipitationProbabilityMax: Int? = null,
    val sunrise: String? = null,
    val sunset: String? = null,
)

@Serializable
data class WeatherState(
    val available: Boolean = false,
    val placeName: String? = null,
    val timezone: String? = null,
    val current: WeatherCurrent = WeatherCurrent(),
    val hourly: List<WeatherHour> = emptyList(),
    val daily: List<WeatherDay> = emptyList(),
    /** 最終取得成功時刻(epoch ms)。0 なら一度も取得できていない。 */
    val fetchedAt: Long = 0L,
    val lastError: String? = null,
)

// ---------------------------------------------------------------- 端末状態

@Serializable
data class DeviceStats(
    val batteryPercent: Int? = null,
    val charging: Boolean = false,
    val batteryTemperatureC: Double? = null,
    /** CPU 使用率 0..100。cpuidle が読めない端末では null。 */
    val cpuPercent: Int? = null,
    val storageFreeBytes: Long = 0,
    val storageTotalBytes: Long = 0,
    val memoryAvailableBytes: Long = 0,
    val memoryTotalBytes: Long = 0,
    /**
     * いま流れている通信量（bit/秒）。リンク速度と違い実際に出ている速度。
     * 起動直後は前回値が無く差分を取れないので null。
     */
    val rxBitsPerSec: Long? = null,
    val txBitsPerSec: Long? = null,
)

// ---------------------------------------------------------------- 防災（気象庁）

@Serializable
data class WarningArea(
    val code: String,
    val name: String,
    val count: Int,
    /** 発表中の種別名。例: ["濃霧注意報", "雷注意報"]。 */
    val kinds: List<String> = emptyList(),
    /** 1 つでも「警報」以上が含まれるか。UI の色分けに使う。 */
    val severe: Boolean = false,
)

@Serializable
data class QuakeInfo(
    val occurredAt: String? = null,
    val epicenter: String? = null,
    /** 震央地名の英語（気象庁の en_anm）。 */
    val epicenterEn: String? = null,
    val magnitude: String? = null,
    val maxIntensity: String? = null,
    val title: String? = null,
)

/**
 * 気象庁の警報・注意報と地震情報。
 *
 * 警報・注意報は天気の地点がある市町村のものだけを持つ（[activeAreas] は 0 か 1 件）。
 * 種別名は気象庁の警報ページと同じ表記（例: レベル４土砂災害危険警報）。
 */
@Serializable
data class DisasterState(
    val available: Boolean = false,
    /** 天気の地点が属する府県予報区。例: 東京都 */
    val officeName: String? = null,
    /**
     * 天気の地点がある市町村（気象庁の市町村区分の名前）。例: 新宿区
     * [available] なのに null なら、地点から市町村を決められなかった（国外の地点など）。
     */
    val areaName: String? = null,
    /** 府県予報区と市町村の英語の名前（気象庁の area.json の enName）。 */
    val officeNameEn: String? = null,
    val areaNameEn: String? = null,
    val headline: String? = null,
    val reportedAt: String? = null,
    val activeAreas: List<WarningArea> = emptyList(),
    /** 設定した震度以上で直近の 1 件だけ。過去の一覧は持たない。 */
    val quakes: List<QuakeInfo> = emptyList(),
    /** 発表中の津波警報・注意報。無ければ空。 */
    val tsunami: List<TsunamiInfo> = emptyList(),
    /** 発生中の台風。複数同時に存在し得る。 */
    val typhoons: List<TyphoonInfo> = emptyList(),
    /** 噴火警報・予報が出ている火山（全国）。 */
    val volcanoes: List<VolcanoInfo> = emptyList(),
    val fetchedAt: Long = 0,
    val lastError: String? = null,
)

/**
 * 津波情報。
 *
 * 気象庁の一覧 JSON は平常時から空配列なので、中身の形を実データで確認できない。
 * 取れたものだけ入れ、題名が取れなくても「津波情報」として出せるようにしておく。
 */
@Serializable
data class TsunamiInfo(
    /** 地点の近くの予報区でいちばん強い種別（「津波予報（若干の海面変動）」など）。 */
    val title: String? = null,
    val reportedAt: String? = null,
    val titleEn: String? = null,
    /** 該当した予報区の名前（「〇〇県」「〇〇湾」など。複数なら「・」でつなぐ）。 */
    val area: String? = null,
    val areaEn: String? = null,
)

/** 台風。数値はすべて気象庁の文字列表記のまま持つ（単位換算はしない）。 */
@Serializable
data class TyphoonInfo(
    /** 気象庁の熱帯低気圧の識別子（"TC2632" など）。全画面の進路図を取りに行くのに使う。 */
    val id: String? = null,
    /** 「台風25号」。番号が取れなければ null。 */
    val number: String? = null,
    /** アジア名。例: ドゥージェン */
    val name: String? = null,
    /** アジア名の英語。例: Doksuri */
    val nameEn: String? = null,
    /** 中心の緯度・経度（英語のときの位置の表現に使う）。 */
    val lat: Double? = null,
    val lon: Double? = null,
    /** 大きさ。例: 大型。小さい台風では付かない。 */
    val scale: String? = null,
    /** 強さ。例: 強い。発達していない台風では付かない。 */
    val intensity: String? = null,
    /** 中心位置の表現。例: 日本の南 */
    val location: String? = null,
    val pressureHpa: String? = null,
    val maxWindMps: String? = null,
    val gustMps: String? = null,
    val course: String? = null,
    val speedKmh: String? = null,
    val reportedAt: String? = null,
)

/**
 * 台風の進路図（全画面）に描くもの。気象庁の forecast.json（位置・円）と specifications.json（文字の情報）をまとめたもの。
 * 緯度・経度は度、半径は km。
 */
@Serializable
data class TyphoonTrack(
    val id: String,
    val number: String? = null,
    val name: String? = null,
    val nameEn: String? = null,
    val reportedAt: String? = null,
    /** 台風になってからの経路（古い順）。 */
    val track: List<LatLon> = emptyList(),
    /** 台風になる前（熱帯低気圧）の経路。 */
    val preTrack: List<LatLon> = emptyList(),
    /** 実況（[TyphoonPoint.hours] = 0）と、12・24・48…時間後の予報。 */
    val points: List<TyphoonPoint> = emptyList(),
    /** 実況の強風域（風速 15 m/s 以上）。中心は台風の中心とずれることがある。 */
    val gale: Circle? = null,
    /** 実況の暴風域（風速 25 m/s 以上）。 */
    val storm: Circle? = null,
)

@Serializable
data class LatLon(val lat: Double, val lon: Double)

@Serializable
data class Circle(val center: LatLon, val radiusKm: Double)

@Serializable
data class TyphoonPoint(
    /** 0 = 実況、12 = 12 時間後の予報…。 */
    val hours: Int,
    /** その時刻（"2026-09-29T03:00:00+09:00"）。 */
    val validTime: String? = null,
    val center: LatLon,
    /** 予報円の半径（予報だけ）。 */
    val circleKm: Double? = null,
    /** 予報は暴風警戒域の半径、実況は暴風域の半径。暴風域が無ければ null。 */
    val stormKm: Double? = null,
    val category: String? = null,
    val scale: String? = null,
    val intensity: String? = null,
    val location: String? = null,
    val pressureHpa: String? = null,
    val maxWindMps: String? = null,
    val gustMps: String? = null,
    val course: String? = null,
    val speedKmh: String? = null,
    /** 実況の強風域の書き方（"南東 220km ・ 北西 165km" / "全域 300km"）。 */
    val galeText: String? = null,
)

/** 噴火警報・予報が出ている火山 1 つ。 */
@Serializable
data class VolcanoInfo(
    val name: String,
    /** 例: レベル３（入山規制） / 火口周辺危険 */
    val level: String,
    val reportedAt: String? = null,
    /** レベル 3 以上、または立入危険。UI で赤く出す。 */
    val severe: Boolean = false,
)

// ---------------------------------------------------------------- フィード

@Serializable
data class FeedItem(
    val title: String,
    val source: String? = null,
    val publishedAt: String? = null,
    /** 記事の要約（description・summary を [FeedText.clean] で整えたもの。全画面のリーダーが使う）。 */
    val summary: String? = null,
    /** 記事の URL（http・https のみ）。 */
    val link: String? = null,
)

@Serializable
data class FeedState(
    val items: List<FeedItem> = emptyList(),
    val fetchedAt: Long = 0,
    val lastError: String? = null,
)

// ---------------------------------------------------------------- メモ（LINE）

/** LINE から届いたメモ 1 件。 */
@Serializable
data class MemoItem(
    /** 中継側で振る識別子。ダッシュボードが再描画の要否を判断するのに使う。 */
    val id: String = "",
    val text: String = "",
    val senderName: String? = null,
    val receivedAt: Long = 0,
)

/**
 * LINE メモの現在状態。
 *
 * [items] が新しい順の本体で、[text] 以下は中継が 1 件しか返さない旧応答との互換用。
 */
@Serializable
data class MemoState(
    val items: List<MemoItem> = emptyList(),
    val text: String? = null,
    val senderName: String? = null,
    val receivedAt: Long = 0,
    val fetchedAt: Long = 0,
    val lastError: String? = null,
)

// ---------------------------------------------------------------- Spotify

/**
 * Spotify で再生中の曲。
 *
 * 取得できるのは「いま鳴っているもの」だけで、履歴や再生操作は扱わない。
 * 壁に出すのはジャケットと曲名なので、必要な項目だけ持つ。
 */
@Serializable
data class SpotifyState(
    /** 連携済みで、Spotify から応答を得られている。 */
    val available: Boolean = false,
    val playing: Boolean = false,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    /** ジャケット画像の URL（Spotify の CDN、HTTPS）。 */
    val albumImageUrl: String? = null,
    val progressMs: Long? = null,
    val durationMs: Long? = null,
    val fetchedAt: Long = 0,
    val lastError: String? = null,
    /** 再生中の曲の ID（「いいね」の確認と登録に使う）。 */
    val trackId: String? = null,
    /** キューの先頭（次に流れる曲）の「曲名 ・ アーティスト名」。取れないときは null。 */
    val nextTrack: String? = null,
    /** 「いいね」（ライブラリへの保存）済みか。権限が無い・確かめられないときは null。 */
    val liked: Boolean? = null,
    /** ライブラリの権限が無い（連携をやり直すと使える）。 */
    val likeNeedsReauth: Boolean = false,
)

// ---------------------------------------------------------------- 設定

@Serializable
data class LanConfig(
    val enabled: Boolean = false,
    val pinHash: String? = null,
    val pinSalt: String? = null,
    val pinIterations: Int = 0,
    /**
     * PBKDF2 の擬似乱数関数。API 26 未満は PBKDF2WithHmacSHA256 が無いため SHA1 になる。
     * 端末を跨いで設定を持ち運ばないが、OS 更新後も既存 PIN を検証できるよう保存する。
     */
    val pinAlgorithm: String = "PBKDF2WithHmacSHA256",
    /**
     * Web の設定画面を開くときの、IP 以外の名前（dashboard.local など）。サーバーは Host ヘッダーがこの端末の
     * IP・loopback・ここに書いた名前のどれかでなければ断る（DNS rebinding 対策、server/HostPolicy.kt）。画面からは編集しない。
     */
    val extraHosts: List<String> = emptyList(),
)

@Serializable
data class LocationConfig(
    val configured: Boolean = false,
    val name: String = "東京",
    val latitude: Double = 35.6895,
    val longitude: Double = 139.6917,
    val timezone: String = "Asia/Tokyo",
    /** 地点の英語の名前（地名検索で選んだときに入る。表示の言語が英語のときに使う）。 */
    val nameEn: String? = null,
) {
    /**
     * いまの言語での地点の名前。英語の名前を持たない古い設定では、[fallbackEn]（気象庁の市町村の英語名など）を使う。
     */
    fun displayName(fallbackEn: String? = null): String =
        if (!Lang.en) name else nameEn ?: (if (!configured) "Tokyo" else null) ?: fallbackEn ?: name
}

@Serializable
data class UnitsConfig(
    /** "c" | "f" */
    val temperature: String = "c",
    /** "kmh" | "ms" */
    val wind: String = "kmh",
    val clock24h: Boolean = true,
    val showSeconds: Boolean = true,
)

@Serializable
data class DisplayConfig(
    val showClock: Boolean = true,
    val showWifi: Boolean = true,
    val showWeather: Boolean = true,
    val showHourly: Boolean = true,
    val showDaily: Boolean = true,
    val showSun: Boolean = true,
    /** アクセント色（CSS の色文字列） */
    val accent: String = "#4DD4FF",
    /** 全体の色の基調。"dark" | "light" */
    val theme: String = "dark",
    /** 表示の言語。"ja" | "en"（[app.dashboard.i18n.Lang]）。アプリの画面・Web の設定画面・通知のすべてが切り替わる。 */
    val language: String = "ja",
    /**
     * 背景画像を設定しているときのカードの不透明度 0.2..1.0。小さいほど背景が透けて見える。
     * 背景画像が無いときは使わない（カードは常に不透明）。
     */
    val cardOpacity: Double = 0.6,
    /** カードの背景色（[CardColors] のどれか。空文字は既定）。カード全体で 1 色。不透明度は [cardOpacity] のまま。 */
    val cardColor: String = "",
    /**
     * 操作があるときの画面の明るさ 0.05..1.0。
     * CSS で暗く見せるのではなく、ウィンドウのバックライト輝度として適用する。
     */
    val normalBrightness: Double = 1.0,
    val burnInShiftEnabled: Boolean = true,
    /** 声の操作（フッターのマイクのボタン）。既定はオフ（マイクの権限を求めるため）。 */
    val voiceEnabled: Boolean = false,
    /** 全画面（Spotify・時刻・暗号通貨・雨雲レーダー・写真など）の間も焼き付き防止のずらしを掛けるか。[burnInShiftEnabled] がオフなら効かない。 */
    val fullscreenShiftEnabled: Boolean = true,
    /** 一定時間タッチが無いときに画面を暗くする（バックライト自体を落とす）。 */
    val idleDimEnabled: Boolean = true,
    val idleDimAfterSeconds: Int = 300,
    /** 無操作時のバックライト輝度 0.05..1.0 */
    val idleDimBrightness: Double = 0.15,
    val showDisaster: Boolean = true,
    val showFeed: Boolean = true,
    val showDeviceStats: Boolean = true,
    val showMemo: Boolean = true,
    val showTimer: Boolean = true,
    val showWord: Boolean = true,
    val showSpotify: Boolean = true,
    /** 回し車のハムスター。カードではないが、出す・出さないは同じように選べる。 */
    val showHamster: Boolean = true,

    // ------------------------------------------------ カードごとの見せ方

    /** 時計カードの揃え。"left" | "center" | "right" */
    val clockAlign: String = "left",
    /**
     * 日付の書き方（[DATE_FORMATS]）。"ja" = 2026年9月21日 (月) / "slash" = 2026/09/21 (月) / "dmy" = 21/09/2026 Mon /
     * "long" = September 21st, 2026 Mon / "iso" = 2026-09-21 / "longNoDay" = September 21st, 2026
     */
    val clockDateFormat: String = "ja",

    /**
     * 天気カードに並べる項目と、その順序。
     * 3 列で折り返すので、並べた順にそのまま左上から詰まる。
     */
    val weatherFields: List<String> = DEFAULT_WEATHER_FIELDS,

    val disasterShowTyphoon: Boolean = true,
    val disasterShowVolcano: Boolean = true,
    /** 防災カード右側の強震モニタ。消すと本文が横いっぱいに広がる。 */
    val disasterShowKmoni: Boolean = true,

    /** 時間別予報に何を描くか。"both" | "temp" | "precip" */
    val hourlyMode: String = "both",

    val spotifyShowControls: Boolean = true,
    val spotifyShowProgress: Boolean = true,

    /** Wi-Fi カードの回る地球。 */
    val wifiShowGlobe: Boolean = true,
    /** ハムスター・地球儀の描き直しのコマ数（1 秒あたり。[ANIM_FPS] のどれか）。多いほどなめらかで、CPU を食う。 */
    val hamsterFps: Int = 15,
    val globeFps: Int = 10,

    // ------------------------------------------------ 後から足したカード
    // 既定はすべて非表示。既定の 12 枚で横向きの画面がちょうど 4 行埋まっているため、
    // 既定で出すと更新しただけで画面に収まらなくなる。

    val showTrain: Boolean = false,
    val showToday: Boolean = false,
    val showRadar: Boolean = false,
    val showCalendar: Boolean = false,
    val showStocks: Boolean = false,
    val showSunMoon: Boolean = false,
    val showCountdown: Boolean = false,
    val showAnalogClock: Boolean = false,
    val showCalculator: Boolean = false,
    val showPhotos: Boolean = false,
    val showCrypto: Boolean = false,
    val showFlights: Boolean = false,
    val showShips: Boolean = false,
    val showGithub: Boolean = false,
    val showTodo: Boolean = false,
    val showHealth: Boolean = false,
    val showCamera: Boolean = false,
    /**
     * プライバシーモード（フッターの目のボタン）がオンの間、中身を伏せるカード（[CardLayout.Card] の名前）。
     * 伏せたカードには見出しと「非表示中」だけを出す。
     */
    val privacyCards: List<String> = DEFAULT_PRIVACY_CARDS,
    /** プライバシーモード中に「ぼかす」カード（[privacyCards] にも入っているカードは、そちら＝全部伏せるが勝つ）。 */
    val privacyMasked: List<String> = emptyList(),
    /** プライバシーモードを時刻や経過時間で自動に入れる・戻す設定。 */
    val privacyAuto: PrivacyAuto = PrivacyAuto(),
    /**
     * 天気に合わせた背景の動き（雨・雪・雷・霧・星）。"off" | "auto"（今の天気に合わせる）| "rain" | "snow" | "storm" | "fog" | "stars"（試し用に固定）。
     * 既定は "off"（描き直しが増えるので、古い端末で選んでもらう）。
     */
    val weatherFx: String = "off",
    /** [weatherFx] の強さ（粒の数）。1〜3。 */
    val weatherFxLevel: Int = 2,
    /** 六曜・旧暦・二十四節気のカード。 */
    val showLore: Boolean = false,
    val showHome: Boolean = false,
    /** 今日の一句・名言のカード。 */
    val showQuote: Boolean = false,
    /** 自作カード（[WidgetsConfig] の w1〜w4）。 */
    val showWidget1: Boolean = false,
    val showWidget2: Boolean = false,
    val showWidget3: Boolean = false,
    val showWidget4: Boolean = false,

    /** カードの角の丸み（dp）。[CARD_RADIUS_MIN]〜[CARD_RADIUS_MAX]。 */
    val cardRadius: Int = CARD_RADIUS_DEFAULT,

    /** 今日は何の日カードに、過去の今日のできごとを 1 件添える。 */
    val todayShowEvent: Boolean = true,
    /** アナログ時計の秒針をなめらかに動かす（切ると 1 秒ごとに刻む。描き直しが減るので古い端末に優しい）。 */
    val analogSweep: Boolean = true,
    /** アナログ時計の文字盤に数字を入れる。 */
    val analogNumerals: Boolean = true,

    /**
     * 利用者が設定画面の「カードの配置」で決めた並べ方（横向きの画面の行ごと、左から順）。
     * 空なら自動で並べる（[CardLayout.rows] の従来の計算）。幅を 1 度でも動かして保存すると、ここに入る。
     * 行の幅の合計が 24 列に満たないときは、右端がそのまま空く。縦に伸ばしたカードの下の列は、下の行では飛ばして並べる。
     */
    val cardLayout: List<List<CardSlot>> = emptyList(),
    /**
     * 縦向きの画面の配置（[cardLayout] と同じ形）。空なら 2 列に自動で並べる。
     * 縦向きは幅が狭いので、最小の幅は 1.7 倍（[CardLayout.PORTRAIT_SCALE_PERCENT] %）、行は [CardLayout.PORTRAIT_ROWS] 行まで。
     */
    val cardLayoutPortrait: List<List<CardSlot>> = emptyList(),
)

/** プライバシーモードで既定で伏せるカード。個人の予定・メモ・写真が出るもの。 */
/**
 * プライバシーモードの自動。[scheduleFrom]〜[scheduleTo]（"HH:mm"、夜をまたいでもよい。どちらかが空なら使わない）の間は自動でオン、外れたら自動でオフ。
 * 手で切り替えたら、次に境目が来るまでその状態を優先する。[autoOffMinutes] は手でオンにしてから n 分で戻す（0 は戻さない）。
 */
@Serializable
data class PrivacyAuto(
    val scheduleFrom: String = "",
    val scheduleTo: String = "",
    val autoOffMinutes: Int = 0,
)

/** 手でオンにしてから自動で戻すまでの分の選択肢。 */
val PRIVACY_AUTO_OFF_MINUTES: List<Int> = listOf(0, 10, 30, 60, 180)

val DEFAULT_PRIVACY_CARDS: List<String> = listOf("MEMO", "CALENDAR", "PHOTOS", "TODO", "CAMERA")

/** 日付の書き方の選択肢（[DisplayConfig.clockDateFormat]）。Web の設定画面の #clockDateFormat も同じ並び。 */
val DATE_FORMATS: List<String> = listOf("ja", "slash", "dmy", "long", "iso", "longNoDay")

const val CARD_RADIUS_MIN = 0
const val CARD_RADIUS_MAX = 32
const val CARD_RADIUS_DEFAULT = 18

/**
 * カードの配置の 1 枠。[card] は [CardLayout.Card] の名前、[span] は 24 列のうち何列使うか、
 * [height] は何行ぶんの高さか（2 以上なら下の行の同じ列まで伸びる）。
 */
@Serializable
data class CardSlot(val card: String, val span: Int, val height: Int = 1)

/**
 * 天気カードに出せる項目。値は ui/dashboard/SimpleCards.kt の wxCell() のキーと一致させること。
 * 既定はこの順で 9 項目すべて（3 列 3 行にちょうど収まる）。
 */
val DEFAULT_WEATHER_FIELDS: List<String> = listOf(
    "apparent", "pm25", "pop", "rain", "humidity", "wind", "uv", "aqi", "visibility",
)

/**
 * 通知音。音はアプリ内で合成する（音源ファイルは持たない）。
 * 音色の id は [Tones] の一覧のどれか。[volume] は鳴らす間だけ当てる端末のメディア音量。
 */
@Serializable
data class NotificationConfig(
    val disasterSound: Boolean = true,
    val chargingSound: Boolean = true,
    /** 0.0..1.0。0 にすると鳴らない。 */
    val volume: Double = 0.7,
    val disasterTone: String = Tones.DEFAULT_DISASTER,
    val chargingTone: String = Tones.DEFAULT_CHARGING,
    val timerTone: String = Tones.DEFAULT_TIMER,

    // ------------------------------------------------ 後から足した通知（音とバナー。切ると両方とも出ない）

    /** 電池の残量が [batteryLowPercent] % を切ったとき（充電中は知らせない）。 */
    val batteryLowEnabled: Boolean = true,
    val batteryLowPercent: Int = 20,
    val batteryLowTone: String = Tones.DEFAULT_BATTERY_LOW,
    /** LINE メモに新しいメモが届いたとき。 */
    val memoEnabled: Boolean = true,
    val memoTone: String = Tones.DEFAULT_MEMO,
    /** 電池の温度が [batteryHotC] ℃ を超えたとき。 */
    val batteryHotEnabled: Boolean = true,
    val batteryHotC: Int = 40,
    val batteryHotTone: String = Tones.DEFAULT_BATTERY_HOT,
    /** Wi-Fi の接続が切れたとき。 */
    val wifiLostEnabled: Boolean = true,
    val wifiLostTone: String = Tones.DEFAULT_WIFI_LOST,
    /** [rainMinutes] 分以内に雨が降り始める予報が出たとき（気象庁の降水ナウキャスト。国外の地点は時間別予報）。 */
    val rainEnabled: Boolean = true,
    val rainMinutes: Int = 30,
    val rainTone: String = Tones.DEFAULT_RAIN,
)

/** 通知のしきい値の選択肢（アプリと Web の設定画面で同じもの）。 */
val BATTERY_LOW_CHOICES: List<Int> = listOf(5, 10, 15, 20, 25, 30, 40, 50)
val BATTERY_HOT_CHOICES: List<Int> = listOf(35, 38, 40, 42, 45, 50)
val RAIN_MINUTE_CHOICES: List<Int> = listOf(10, 15, 20, 30, 45, 60)

/**
 * 防災の設定。
 *
 * 警報・注意報の地域は持たない。天気の地点（[LocationConfig]）の市町村を
 * [DisasterRepository] が自動で決める。以前あった府県予報区の選択（officeCode / officeName）は
 * 古い config.json に残っていても読み飛ばされる。
 */
@Serializable
data class DisasterConfig(
    val enabled: Boolean = false,
    /** この震度未満の地震は表示しない。"1".."7"、"5-"/"5+" 等の表記も来る。 */
    val minIntensity: String = "3",
    /**
     * 強震モニタのリアルタイム震度画像から、地点のまわりの揺れを見つけたら全画面で警報を出す（気象庁の発表を待たない保険）。
     * 気象庁の緊急地震速報ではない。5 秒ごとに画像を取るので、既定は切。
     */
    val quakeAlert: Boolean = false,
    /** 警報を出す震度の目安（3・4・5）。色から読むので公式の震度ではない。 */
    val quakeAlertLevel: Int = 4,
)

@Serializable
data class FeedConfig(
    val enabled: Boolean = false,
    val urls: List<String> = emptyList(),
    val maxItems: Int = 6,
    /** 全画面のリーダー（ニュースカードの全画面ボタン）に記事の要約を出す。 */
    val showSummary: Boolean = true,
    /** 全画面のリーダーの自動めくり（秒。0 で止める）。 */
    val autoPageSec: Int = 15,
)

/** 自動めくりの選べる秒数（0 = しない）。 */
val FEED_PAGE_SECONDS = listOf(0, 8, 15, 30, 60)

/**
 * LINE から届いたメモの取得設定。
 * [token] は秘密なので [PublicConfig] には出さない（設定済みかどうかだけ返す）。
 */
@Serializable
data class MemoConfig(
    val enabled: Boolean = false,
    val endpoint: String = "",
    val token: String? = null,
    val pollIntervalMs: Long = 30_000,
)

/**
 * Spotify 連携。
 *
 * 認可は PKCE 付きの認可コードフローで行う。クライアントシークレットを端末に置かずに済み、
 * 壁掛け端末の中に長期間の秘密を増やさないため。
 * [clientId] は秘密ではない（公開クライアントの識別子）が、[refreshToken] は秘密。
 */
@Serializable
data class SpotifyConfig(
    val enabled: Boolean = false,
    val clientId: String = "",
    val refreshToken: String? = null,
    /** 見つけた歌詞を端末に保存する（直近 300 曲まで。次からは通信せずに出せる）。 */
    val saveLyrics: Boolean = true,
    /** 全画面の背景。[SPOTIFY_BACKGROUNDS] のどれか（still = 動かない単色・flow = 漂う光の玉・spike = 尖った光・mono = 選んだ 1 色の漂う光）。 */
    val background: String = "flow",
    /** 背景が "mono" のときの色（#RRGGBB）。この色の明るい・暗いだけで光を描く。 */
    val monoColor: String = DEFAULT_MONO_COLOR,
    /** 全画面の部品の配置・大きさ・表示。 */
    val layout: SpotifyLayout = SpotifyLayout(),
)

/** Spotify の全画面の背景の選択肢（保存する値）。 */
val SPOTIFY_BACKGROUNDS = listOf("still", "flow", "spike", "mono")

const val DEFAULT_MONO_COLOR = "#3E6FB8"

/**
 * Spotify の全画面の見た目。位置（〜X・〜Y）は 0..100 で、0 が左端（上端）、100 が右端（下端）、50 が真ん中。
 * 部品は画面の外に出ない（残りの余白のどこに置くかの割合）。大きさの単位は項目ごとに書く。
 * 歌詞の右下の出典（「歌詞: LRCLIB」など）だけは、ここでは変えられない（歌詞の欄に付いて動く）。
 */
@Serializable
data class SpotifyLayout(
    /** 触られないまま、自動で消す部品を消すまでの秒数（2..60）。 */
    val hideSeconds: Int = 5,

    // ジャケット
    val coverShow: Boolean = true,
    /** 一辺の長さ。画面の高さに対する %（15..100。画面の幅を超えない）。 */
    val coverSize: Int = 58,
    /** 角の丸み（dp、0..60）。 */
    val coverRadius: Int = 14,
    val coverX: Int = 50,
    val coverY: Int = 50,
    /** 歌詞を出しているときの位置。 */
    val coverLyricsX: Int = 11,
    val coverLyricsY: Int = 50,
    val coverAutoHide: Boolean = false,

    // 歌詞
    /** "tap" = ジャケット（無ければ画面）を押すと出す・"open" = 開いたときから出しておく・"off" = 出さない。 */
    val lyricsMode: String = "tap",
    val lyricsX: Int = 90,
    val lyricsY: Int = 50,
    /** 欄の幅（画面の幅の %、20..100）と高さ（画面の高さの %、15..100）。 */
    val lyricsWidth: Int = 43,
    val lyricsHeight: Int = 52,
    /** 文字の大きさ（12..60）。 */
    val lyricsFontSize: Int = 23,
    /** 歌っている行とほかの行の太さ（100..900）。 */
    val lyricsWeight: Int = 700,
    val lyricsOtherWeight: Int = 600,
    /** 1 行の中の行の高さ（文字の大きさに対する %、100..250）と、行と行の間（dp、0..40）。 */
    val lyricsLineHeight: Int = 135,
    val lyricsGap: Int = 14,
    /** ほかの行の濃さ（%、10..100）。 */
    val lyricsDim: Int = 45,
    /** "left" | "center" | "right" */
    val lyricsAlign: String = "left",
    val lyricsAutoHide: Boolean = false,

    // 曲名・アーティスト名（1 つのまとまりとして置く）
    val titleShow: Boolean = true,
    val artistShow: Boolean = true,
    val titleSize: Int = 30,
    val titleWeight: Int = 700,
    val artistSize: Int = 18,
    val artistWeight: Int = 400,
    val titleX: Int = 50,
    val titleY: Int = 94,
    /** まとまりの幅（画面の幅の %、20..100）と、アーティスト名の欄の幅（まとまりの幅の %、20..100。下の操作ボタンに重ねないため）。 */
    val titleWidth: Int = 88,
    val artistWidth: Int = 31,
    val titleAlign: String = "left",
    /** アーティスト名を曲名の上に出す。 */
    val artistFirst: Boolean = false,
    val titleAutoHide: Boolean = false,

    // 操作ボタン（前の曲・再生／一時停止・次の曲）
    val controlsShow: Boolean = true,
    /** 大きさ（%、50..250）。 */
    val controlsSize: Int = 100,
    val controlsX: Int = 50,
    val controlsY: Int = 100,
    val controlsAutoHide: Boolean = true,

    // 再生時間
    val progressShow: Boolean = true,
    /** 文字の大きさ（10..48）。 */
    val progressSize: Int = 17,
    val progressX: Int = 95,
    val progressY: Int = 100,
    val progressAutoHide: Boolean = true,

    // 右上の切り替え（焼き付き防止・暗くしない）
    val togglesShow: Boolean = true,
    /** 大きさ（%、50..250）と角の丸み（dp、0..30）。 */
    val togglesSize: Int = 100,
    val togglesRadius: Int = 16,
    val togglesX: Int = 100,
    val togglesY: Int = 0,
    val togglesAutoHide: Boolean = true,

    // 左上の戻るボタン（消せない。端末の戻る操作でも閉じられる）
    /** 大きさ（%、50..250）。 */
    val backSize: Int = 100,
    val backX: Int = 0,
    val backY: Int = 0,
    val backAutoHide: Boolean = false,
) {
    /** 範囲外の値を丸める（Web や古い設定から来た値をそのまま使わない）。 */
    fun sanitized(): SpotifyLayout {
        fun p(v: Int) = v.coerceIn(0, 100)
        fun w(v: Int) = (v.coerceIn(100, 900) / 100) * 100
        fun a(v: String) = v.takeIf { it in SPOTIFY_ALIGNS } ?: "left"
        return copy(
            hideSeconds = hideSeconds.coerceIn(2, 60),
            coverSize = coverSize.coerceIn(15, 100), coverRadius = coverRadius.coerceIn(0, 60),
            coverX = p(coverX), coverY = p(coverY), coverLyricsX = p(coverLyricsX), coverLyricsY = p(coverLyricsY),
            lyricsMode = lyricsMode.takeIf { it in SPOTIFY_LYRICS_MODES } ?: "tap",
            lyricsX = p(lyricsX), lyricsY = p(lyricsY),
            lyricsWidth = lyricsWidth.coerceIn(20, 100), lyricsHeight = lyricsHeight.coerceIn(15, 100),
            lyricsFontSize = lyricsFontSize.coerceIn(12, 60),
            lyricsWeight = w(lyricsWeight), lyricsOtherWeight = w(lyricsOtherWeight),
            lyricsLineHeight = lyricsLineHeight.coerceIn(100, 250), lyricsGap = lyricsGap.coerceIn(0, 40),
            lyricsDim = lyricsDim.coerceIn(10, 100), lyricsAlign = a(lyricsAlign),
            titleSize = titleSize.coerceIn(12, 80), titleWeight = w(titleWeight),
            artistSize = artistSize.coerceIn(10, 60), artistWeight = w(artistWeight),
            titleX = p(titleX), titleY = p(titleY),
            titleWidth = titleWidth.coerceIn(20, 100), artistWidth = artistWidth.coerceIn(20, 100), titleAlign = a(titleAlign),
            controlsSize = controlsSize.coerceIn(50, 250), controlsX = p(controlsX), controlsY = p(controlsY),
            progressSize = progressSize.coerceIn(10, 48), progressX = p(progressX), progressY = p(progressY),
            togglesSize = togglesSize.coerceIn(50, 250), togglesRadius = togglesRadius.coerceIn(0, 30),
            togglesX = p(togglesX), togglesY = p(togglesY),
            backSize = backSize.coerceIn(50, 250), backX = p(backX), backY = p(backY),
        )
    }
}

val SPOTIFY_ALIGNS = listOf("left", "center", "right")
val SPOTIFY_LYRICS_MODES = listOf("tap", "open", "off")

/** "#RRGGBB" だけを通す（大文字にそろえる）。 */
fun monoColorOrNull(hex: String?): String? = hex?.trim()?.takeIf { Regex("#[0-9a-fA-F]{6}").matches(it) }?.uppercase()

/**
 * ブラウズ画面のお気に入り 1 件。
 *
 * favicon は持たない。取得のために別の通信を増やしたくないのと、
 * 壁の前から見るには 16px の絵より文字のほうが早く読めるため。
 */
@Serializable
data class Favorite(
    val url: String,
    /** 一覧に出す名前。ページの title が取れなければホスト名を入れる。 */
    val title: String,
)

/**
 * ブラウズ機能の設定。
 *
 * 壁掛け端末で長い URL を打つのは現実的でないので、一度開いた先を
 * その場で登録して次からは 1 タップで戻れるようにする。
 */
@Serializable
data class BrowserConfig(
    val favorites: List<Favorite> = emptyList(),
)

// ---------------------------------------------------------------- 電車の運行情報（ODPT）

/**
 * 公共交通オープンデータセンター（ODPT）の運行情報。
 * [token] は api.odpt.org 用、[challengeToken] は JR 東日本などが載っている api-challenge.odpt.org 用（どちらも秘密）。
 * [railways] は表示する路線（odpt.Railway:TokyoMetro.Ginza など）。空なら「平常でない路線だけ」を出す。
 */
@Serializable
data class TrainConfig(
    val enabled: Boolean = false,
    val token: String? = null,
    val challengeToken: String? = null,
    val railways: List<String> = emptyList(),
)

@Serializable
data class TrainPublic(
    val enabled: Boolean = false,
    val tokenSet: Boolean = false,
    val challengeTokenSet: Boolean = false,
    val railways: List<String> = emptyList(),
)

/** トークンは書き込み専用。null は変更しない、空文字は消す。 */
@Serializable
data class TrainPatch(
    val enabled: Boolean? = null,
    val token: String? = null,
    val challengeToken: String? = null,
    val railways: List<String>? = null,
)

@Serializable
data class TrainLine(
    val railway: String,
    val title: String,
    val operator: String? = null,
    /** 路線の色（"#F39700" など）。事業者が出していなければ null。 */
    val color: String? = null,
    /** 例: 平常運転 / 遅延 / 運転見合わせ */
    val status: String,
    val text: String? = null,
    /** 平常運転ではない。 */
    val trouble: Boolean = false,
    /** 運行情報が無い（「情報なし」「配信なし」）。灰色で出す。 */
    val quiet: Boolean = false,
    /** 運転見合わせ・運休。赤で出す。 */
    val stopped: Boolean = false,
)

@Serializable
data class TrainState(
    val lines: List<TrainLine> = emptyList(),
    val fetchedAt: Long = 0,
    val lastError: String? = null,
)

/** 設定画面で路線を選ぶための一覧。 */
@Serializable
data class RailwayChoice(val id: String, val title: String, val operator: String)

// ---------------------------------------------------------------- 今日は何の日（Wikipedia）

@Serializable
data class TodayItem(
    val name: String,
    /** 国・地域（{{JPN}} → 日本 など）。分からなければ null。 */
    val region: String? = null,
    val note: String? = null,
)

@Serializable
data class TodayState(
    /** "2026-09-26"。日付が変わったら取り直す。 */
    val date: String = "",
    val days: List<TodayItem> = emptyList(),
    /** 過去の今日のできごと（"1978年 - …" の形。英語は "1978 - …"）。 */
    val events: List<String> = emptyList(),
    val fetchedAt: Long = 0,
    val lastError: String? = null,
    /** どちらの言語の Wikipedia から取ったか。言語を切り替えたら取り直す。 */
    val lang: String = "ja",
)

// ---------------------------------------------------------------- カレンダー（iCloud）

/**
 * 予定表。[mode] が "caldav" なら iCloud の CalDAV に Apple ID と App 用パスワードで、
 * "ics" なら共有カレンダーの公開 URL（webcal://〜）から読む。
 * [password] と [icsUrl] は秘密（公開 URL は知っている人なら誰でも予定を読めるため）。
 */
@Serializable
data class CalendarConfig(
    val enabled: Boolean = false,
    val mode: String = "caldav",
    val appleId: String = "",
    val password: String? = null,
    val icsUrl: String? = null,
    /** 今日から何日先までの予定を出すか。 */
    val daysAhead: Int = 7,
)

@Serializable
data class CalendarPublic(
    val enabled: Boolean = false,
    val mode: String = "caldav",
    val appleId: String = "",
    val passwordSet: Boolean = false,
    val icsUrlSet: Boolean = false,
    val daysAhead: Int = 7,
)

@Serializable
data class CalendarPatch(
    val enabled: Boolean? = null,
    val mode: String? = null,
    val appleId: String? = null,
    val password: String? = null,
    val icsUrl: String? = null,
    val daysAhead: Int? = null,
)

@Serializable
data class CalendarEvent(
    val title: String,
    /** 開始(epoch ms)。終日の予定はその日の 0 時（端末の時間帯）。 */
    val start: Long,
    val end: Long,
    val allDay: Boolean = false,
    val calendar: String? = null,
    /** カレンダーの色（"#FF2968" など）。 */
    val color: String? = null,
)

@Serializable
data class CalendarState(
    val events: List<CalendarEvent> = emptyList(),
    val fetchedAt: Long = 0,
    val lastError: String? = null,
)

// ---------------------------------------------------------------- 写真（iCloud の共有アルバム）

/**
 * 写真カード。iCloud の「共有アルバム」を、公開 Web サイトの URL（https://photos.icloud.com/shared/album/… か https://www.icloud.com/sharedalbum/#B0…）から読む。
 * [albumUrl] は秘密（URL を知っている人は誰でも写真を見られるため）。
 * [intervalSec] は写真を切り替える間隔、[shuffle] は順番を混ぜるか。
 */
@Serializable
data class PhotoConfig(
    val enabled: Boolean = false,
    val albumUrl: String? = null,
    val intervalSec: Int = 60,
    val shuffle: Boolean = true,
    /** 全画面（写真カードの長押し）の見せ方。[SCREENSAVER_STYLES] のどれか。 */
    val screensaverStyle: String = "plain",
)

/** 写真の全画面の見せ方。plain = そのまま、kenburns = ゆっくり拡大、clock = 時計と天気を重ねる、collage = 4 枚のタイル。 */
val SCREENSAVER_STYLES = listOf("plain", "kenburns", "clock", "collage")

/** 写真の全画面のコラージュのタイルの数。 */
const val COLLAGE_TILES = 4

@Serializable
data class PhotoPublic(
    val enabled: Boolean = false,
    val albumUrlSet: Boolean = false,
    val intervalSec: Int = 60,
    val shuffle: Boolean = true,
    val screensaverStyle: String = "plain",
)

/** アルバムの URL は書き込み専用。null は変更しない、空文字は消す。 */
@Serializable
data class PhotoPatch(
    val enabled: Boolean? = null,
    val albumUrl: String? = null,
    val intervalSec: Int? = null,
    val shuffle: Boolean? = null,
    val screensaverStyle: String? = null,
)

/**
 * 写真の取得状態。写真そのものの URL（署名付きで、知っていれば誰でも開ける）は外に出さず、
 * [PhotoRepository] の中だけで持つ。
 */
@Serializable
data class PhotoState(
    val albumName: String? = null,
    val count: Int = 0,
    val fetchedAt: Long = 0,
    val lastError: String? = null,
)

// ---------------------------------------------------------------- 株価

@Serializable
data class StockSymbol(val symbol: String, val label: String)

/** 既定の銘柄の名前の英語（設定に保存された既定の名前を、英語のときに置き換える）。 */
val DEFAULT_STOCK_LABELS_EN: Map<String, String> = mapOf("日経平均" to "Nikkei 225", "NY ダウ" to "Dow Jones", "ナスダック" to "Nasdaq", "ドル円" to "USD/JPY")

/** 銘柄の表示名（英語のときは、既定の日本語の名前だけ英語にする）。 */
fun stockLabel(label: String): String = if (Lang.en) DEFAULT_STOCK_LABELS_EN[label] ?: label else label

val DEFAULT_STOCKS: List<StockSymbol> = listOf(
    StockSymbol("^N225", "日経平均"),
    StockSymbol("^DJI", "NY ダウ"),
    StockSymbol("^IXIC", "ナスダック"),
    StockSymbol("USDJPY=X", "ドル円"),
)

/** [range] はチャートの期間。"1d" | "5d" | "1mo" | "6mo" | "1y" */
@Serializable
data class StocksConfig(
    val symbols: List<StockSymbol> = DEFAULT_STOCKS,
    val range: String = "1d",
)

@Serializable
data class StockQuote(
    val symbol: String,
    val label: String,
    val price: Double? = null,
    /** 前日（期間の始まりの前）の終値からの変化率 %。 */
    val changePercent: Double? = null,
    val currency: String? = null,
    /** チャート用の終値の並び（古い順）。 */
    val points: List<Double> = emptyList(),
    /** 比べる基準の値（前日終値）。チャートに横線で引く。 */
    val base: Double? = null,
)

@Serializable
data class StocksState(
    val quotes: List<StockQuote> = emptyList(),
    val fetchedAt: Long = 0,
    val lastError: String? = null,
)

// ---------------------------------------------------------------- 空気・体調

/** 1 時間ぶん。[wbgt] は気温・湿度・日射・風からの推定（℃）。 */
@Serializable
data class HealthHour(val time: String, val wbgt: Double? = null, val uv: Double? = null, val pm25: Double? = null)

/**
 * 空気・体調のカード。暑さ指数（WBGT、推定）・紫外線・PM2.5。
 * [hours] は今日の 0 時から明日の終わりまで（カードは今の時刻から先を描く）。
 */
@Serializable
data class HealthState(
    val hours: List<HealthHour> = emptyList(),
    val timezone: String? = null,
    val fetchedAt: Long = 0,
    val lastError: String? = null,
)

// ---------------------------------------------------------------- 暗号通貨

/** 設定画面で選べる主な暗号通貨（CoinGecko の ID と表示名）。Web の設定画面の選択肢（settings.html の #cryptoCoin）も同じ並び。 */
val CRYPTO_COINS: List<Pair<String, String>> get() = listOf(
    "bitcoin" to L("ビットコイン（BTC）", "Bitcoin (BTC)"),
    "ethereum" to L("イーサリアム（ETH）", "Ethereum (ETH)"),
    "solana" to L("ソラナ（SOL）", "Solana (SOL)"),
    "ripple" to L("エックスアールピー（XRP）", "XRP (XRP)"),
    "binancecoin" to L("ビルドアンドビルド（BNB）", "BNB (BNB)"),
    "dogecoin" to L("ドージコイン（DOGE）", "Dogecoin (DOGE)"),
    "cardano" to L("カルダノ（ADA）", "Cardano (ADA)"),
    "tron" to L("トロン（TRX）", "TRON (TRX)"),
    "avalanche-2" to L("アバランチ（AVAX）", "Avalanche (AVAX)"),
    "chainlink" to L("チェーンリンク（LINK）", "Chainlink (LINK)"),
    "polkadot" to L("ポルカドット（DOT）", "Polkadot (DOT)"),
    "litecoin" to L("ライトコイン（LTC）", "Litecoin (LTC)"),
    "sui" to L("スイ（SUI）", "Sui (SUI)"),
)

/** 暗号通貨のチャートの期間（日数）。短い順。カードの「−」「＋」はこの並びを 1 つずつ動く。 */
val CRYPTO_RANGES: List<String> = listOf("1", "7", "30", "365")

/** 暗号通貨の値を取り直す間隔の選択肢（分）。 */
val CRYPTO_INTERVALS: List<Int> = listOf(1, 3, 5, 10, 30, 60)

/**
 * 暗号通貨カード。チャートは 1 つだけで、[coin]（CoinGecko の ID。"bitcoin" など）の値動きを出す。
 * [currency] は "jpy" | "usd"、[range] はチャートの期間（日数）"1" | "7" | "30" | "365"、
 * [chart] はチャートの描き方 "line"（折れ線）| "candle"（ろうそく足）、[intervalMin] は取り直す間隔（分。[CRYPTO_INTERVALS] のどれか）。
 */
@Serializable
data class CryptoConfig(
    val coin: String = "bitcoin",
    val currency: String = "jpy",
    val range: String = "1",
    val chart: String = "line",
    val intervalMin: Int = 10,
)

/** ろうそく足の 1 本（始値・高値・安値・終値）。[time] は足の終わりの時刻（epoch ms。カードでは使わず 0 のこともある）。 */
@Serializable
data class CryptoCandle(val open: Double, val high: Double, val low: Double, val close: Double, val time: Long = 0)

/** 全画面で選べるチャートの期間（日数）と表示名。カードより 1 つ多い（90 日）。 */
val CRYPTO_DETAIL_RANGES: List<Pair<String, String>> get() = listOf("1" to L("24 時間", "24 h"), "7" to L("7 日", "7 d"), "30" to L("30 日", "30 d"), "90" to L("90 日", "90 d"), "365" to L("1 年", "1 y"))

/**
 * 暗号通貨の全画面に出す詳しい値とチャート。全画面を開いているときだけ取る（保存はしない）。
 * [times] / [prices] / [volumes] は同じ長さで古い順（間引いたもの）。[candles] はろうそく足を選んだときだけ。
 */
data class CryptoDetail(
    val coin: String,
    val currency: String,
    val days: String,
    val name: String?,
    val symbol: String?,
    val rank: Int?,
    val price: Double?,
    /** 期間の始まりからの変化率 %。 */
    val changePercent: Double?,
    val change24h: Double?,
    val high: Double?,
    val low: Double?,
    val marketCap: Double?,
    val volume24h: Double?,
    /** これまでの最高値と、そこからの下落率 %。 */
    val ath: Double?,
    val athChangePercent: Double?,
    val times: List<Long>,
    val prices: List<Double>,
    val volumes: List<Double>,
    val candles: List<CryptoCandle>,
    val fetchedAt: Long,
)

/** [coin]・[currency]・[range] は取得したときの設定。設定を変えた直後に、前の通貨の値を新しい通貨として出さないために持つ。 */
@Serializable
data class CryptoState(
    val coin: String = "",
    val currency: String = "jpy",
    val range: String = "1",
    /** 名前（"Bitcoin"）と記号（"BTC"）。 */
    val name: String? = null,
    val symbol: String? = null,
    val price: Double? = null,
    /** 期間の始まりからの変化率 %。 */
    val changePercent: Double? = null,
    /** 期間の高値・安値。 */
    val high: Double? = null,
    val low: Double? = null,
    /** チャート用の値の並び（古い順）。ろうそく足で取ったときは終値の並び。 */
    val points: List<Double> = emptyList(),
    /** ろうそく足（古い順）。折れ線で取ったときは空。 */
    val candles: List<CryptoCandle> = emptyList(),
    val fetchedAt: Long = 0,
    val lastError: String? = null,
)

// ---------------------------------------------------------------- 飛行機（ADS-B）

/**
 * 飛行機 1 機。adsb.lol（ADS-B Exchange 互換の公開 API）の 1 件。
 * [altitudeFt] は気圧高度（フィート）。地上にいれば [onGround]。[track] は進む向き（度、北 = 0）、[speedKt] は対地速度（ノット）。
 */
data class Aircraft(
    val hex: String,
    val callsign: String?,
    val registration: String?,
    val type: String?,
    val lat: Double,
    val lon: Double,
    val altitudeFt: Int?,
    val onGround: Boolean,
    val speedKt: Double?,
    val track: Double?,
    /** 位置を受信してからの秒数（取得した時点）。 */
    val seenSec: Double = 0.0,
)

// ---------------------------------------------------------------- 船舶（AIS）

/**
 * 船の位置を受け取る aisstream.io の API キー（無料の登録で作れる。秘密）。
 */
@Serializable
data class ShipConfig(
    val apiKey: String? = null,
)

@Serializable
data class ShipPublic(val apiKeySet: Boolean = false)

/** API キーは書き込み専用。null は変更しない、空文字は消す。 */
@Serializable
data class ShipPatch(val apiKey: String? = null)

/**
 * 船 1 隻（AIS）。[mmsi] が識別子。[cog] は進む向き、[heading] は船首の向き（度。分からなければ null）、[sog] はノット。
 * [shipType] は AIS の船種の番号（70 番台が貨物船、80 番台がタンカーなど）。静的な情報が届くまでは 0。
 */
data class Ship(
    val mmsi: Long,
    val name: String?,
    val lat: Double,
    val lon: Double,
    val cog: Double?,
    val sog: Double?,
    val heading: Double?,
    val shipType: Int = 0,
    val destination: String? = null,
    /** 最後に位置を受け取った時刻（epoch ms）。 */
    val seenAt: Long,
)

// ---------------------------------------------------------------- GitHub

/** 数える期間（日）の選択肢。 */
val GITHUB_DAYS: List<Int> = listOf(7, 30, 90, 365)

/**
 * GitHub カード。[user] のユーザー名で公開の情報を読む。[token] は任意（秘密）。あると API の回数の上限が増え、
 * トークンで見られる非公開のリポジトリも数に入る。
 * show* はカードに出すもの（設定で切り替える）。
 */
@Serializable
data class GithubConfig(
    val user: String = "",
    val token: String? = null,
    /** コミット・プルリクエスト・Issue を数える期間（日）。[GITHUB_DAYS] のどれか。 */
    val days: Int = 30,
    val showGraph: Boolean = true,
    val showCommits: Boolean = true,
    val showPulls: Boolean = true,
    val showIssues: Boolean = false,
    val showRepos: Boolean = true,
    val showProfile: Boolean = true,
)

@Serializable
data class GithubPublic(
    val user: String = "",
    val tokenSet: Boolean = false,
    val days: Int = 30,
    val showGraph: Boolean = true,
    val showCommits: Boolean = true,
    val showPulls: Boolean = true,
    val showIssues: Boolean = false,
    val showRepos: Boolean = true,
    val showProfile: Boolean = true,
)

/** トークンは書き込み専用。null は変更しない、空文字は消す。 */
@Serializable
data class GithubPatch(
    val user: String? = null,
    val token: String? = null,
    val days: Int? = null,
    val showGraph: Boolean? = null,
    val showCommits: Boolean? = null,
    val showPulls: Boolean? = null,
    val showIssues: Boolean? = null,
    val showRepos: Boolean? = null,
    val showProfile: Boolean? = null,
)

@Serializable
data class GithubRepo(
    val name: String,
    val stars: Int,
    val forks: Int = 0,
    val language: String? = null,
    val description: String? = null,
)

/** コントリビューションの 1 日。[level] は GitHub の色の段階 0〜4。 */
@Serializable
data class GithubDay(val date: String, val count: Int, val level: Int)

@Serializable
data class GithubState(
    /** 取得したときのユーザー名（設定を変えた直後に前の人の値を出さないため）。 */
    val user: String = "",
    val name: String? = null,
    val followers: Int? = null,
    val publicRepos: Int? = null,
    /** 自分のリポジトリ（フォークを除く）のスターの合計。 */
    val stars: Int? = null,
    val days: Int = 30,
    val commits: Int? = null,
    val pulls: Int? = null,
    val issues: Int? = null,
    /** 1 年ぶんのコントリビューション（古い順、日曜始まり）。 */
    val calendar: List<GithubDay> = emptyList(),
    /** 1 年の合計。 */
    val yearTotal: Int? = null,
    /** スターの多い順。 */
    val repos: List<GithubRepo> = emptyList(),
    val fetchedAt: Long = 0,
    val lastError: String? = null,
)

// ---------------------------------------------------------------- スマートホーム

/** 取得の間隔（分）の選択肢。Nature Remo は 5 分に 30 回までなので、短くしても 2 分。 */
val HOME_INTERVALS: List<Int> = listOf(2, 5, 10, 30)

/**
 * スマートホームのカード。Nature Remo（クラウド API）と SwitchBot（API v1.1）の温度・湿度・照度・人感・電力を出す。
 * トークンとシークレットは秘密（書き込み専用）。[hidden] はカードに出さない機器（[HomeDevice.key]）。
 * どちらのトークンも空なら通信しない。
 */
@Serializable
data class HomeConfig(
    val remoToken: String? = null,
    val switchbotToken: String? = null,
    val switchbotSecret: String? = null,
    val intervalMin: Int = 5,
    val hidden: List<String> = emptyList(),
)

@Serializable
data class HomePublic(
    val remoSet: Boolean = false,
    val switchbotSet: Boolean = false,
    val intervalMin: Int = 5,
    val hidden: List<String> = emptyList(),
)

/** トークンとシークレットは書き込み専用。null は変更しない、空文字は消す。 */
@Serializable
data class HomePatch(
    val remoToken: String? = null,
    val switchbotToken: String? = null,
    val switchbotSecret: String? = null,
    val intervalMin: Int? = null,
    val hidden: List<String>? = null,
)

/** 機器 1 台ぶんの値。取れなかった値は null。 */
@Serializable
data class HomeDevice(
    /** "remo" | "switchbot" */
    val service: String,
    val id: String,
    val name: String,
    /** 機器の種類の見出し（Remo / 温湿度計 / スマートメーター / プラグ など）。 */
    val kind: String = "",
    val temperature: Double? = null,
    val humidity: Int? = null,
    val illuminance: Double? = null,
    /** 人感センサーが直近で動きを見たか。 */
    val motion: Boolean? = null,
    /** 電力（W）。 */
    val powerW: Int? = null,
    /** 電力の直近の推移（古い順、最大 [HOME_HISTORY] 点）。 */
    val powerHistory: List<Int> = emptyList(),
    val battery: Int? = null,
) {
    /** 設定の [HomeConfig.hidden] に入れる名前。 */
    val key: String get() = "$service:$id"
}

const val HOME_HISTORY = 24

@Serializable
data class HomeState(
    val devices: List<HomeDevice> = emptyList(),
    val fetchedAt: Long = 0,
    val lastError: String? = null,
)

// ---------------------------------------------------------------- カウントダウン

@Serializable
data class CountdownEvent(
    val name: String,
    /** "2027-03-18"（その日だけ）または "12-24"（毎年）。後ろに " 18:30" のように時刻を付けてもよい。 */
    val date: String,
)

/**
 * カウントダウンカード。[builtins] は組み込みの行事のうち出すもの:
 * "newyear"（新年）/ "christmas" / "holiday"（次の祝日）/ "dayoff"（次の休日＝土日・祝日）/ "fullmoon"（次の満月）/ "newmoon"
 */
@Serializable
data class CountdownConfig(
    val builtins: List<String> = listOf("newyear", "christmas", "holiday", "fullmoon"),
    val custom: List<CountdownEvent> = emptyList(),
)

/** 国民の祝日（内閣府の CSV）。 */
@Serializable
data class Holiday(val date: String, val name: String)

/**
 * ダッシュボードの背景画像。画像そのものは filesDir/wallpaper.jpg に置き、ここには設定した時刻だけを持つ。
 * 「全て保存」の差分（[ConfigPatch]）には含めない。選んだ・外したその場で保存する操作のため。
 */
@Serializable
data class WallpaperConfig(
    /** 画像を設定した時刻(epoch ms)。0 なら背景画像なし。画面はこの値の変化で画像を読み直す。 */
    val imageSetAt: Long = 0,
)

@Serializable
data class RefreshConfig(
    val wifiIntervalMs: Long = 2000,
    val weatherIntervalMs: Long = 600_000,
)

@Serializable
data class Config(
    val configVersion: Long = 1,
    val lan: LanConfig = LanConfig(),
    val location: LocationConfig = LocationConfig(),
    val units: UnitsConfig = UnitsConfig(),
    val display: DisplayConfig = DisplayConfig(),
    val refresh: RefreshConfig = RefreshConfig(),
    val disaster: DisasterConfig = DisasterConfig(),
    val feed: FeedConfig = FeedConfig(),
    val memo: MemoConfig = MemoConfig(),
    val notifications: NotificationConfig = NotificationConfig(),
    val spotify: SpotifyConfig = SpotifyConfig(),
    /**
     * ブラウズのお気に入り。
     *
     * PublicConfig には載せない。どこを見ているかは生活の様子が出るうえ、
     * 端末の前で登録して端末の前で使うものなので、外に出す経路を作る理由がない。
     */
    val browser: BrowserConfig = BrowserConfig(),
    val wallpaper: WallpaperConfig = WallpaperConfig(),
    val train: TrainConfig = TrainConfig(),
    val calendar: CalendarConfig = CalendarConfig(),
    val stocks: StocksConfig = StocksConfig(),
    val countdown: CountdownConfig = CountdownConfig(),
    val photos: PhotoConfig = PhotoConfig(),
    val crypto: CryptoConfig = CryptoConfig(),
    val ships: ShipConfig = ShipConfig(),
    val github: GithubConfig = GithubConfig(),
    val home: HomeConfig = HomeConfig(),
    /** プリセット（ここだけはプリセットを切り替えても変わらない。お気に入り・LAN・設定の PIN と同じ）。 */
    val presets: PresetsConfig = PresetsConfig(),
    /** アプリの設定画面を開くときの PIN。 */
    val settingsLock: SettingsLockConfig = SettingsLockConfig(),
    /** 外から通知を出す API（POST /api/notify）。 */
    val notifyApi: NotifyApiConfig = NotifyApiConfig(),
    /** 自作カード（取得先と見せ方を設定で決めるカード）。 */
    val widgets: WidgetsConfig = WidgetsConfig(),
    /** 名前つきの Webhook の受け口（POST /api/hook/{name}）。プリセットを切り替えても変わらない。 */
    val hooks: HooksConfig = HooksConfig(),
    /** ネットワークカメラ（最大 4 台）。パスワードを含むので、公開の形（[CameraInfo]）では返さない。 */
    val camera: CameraConfig = CameraConfig(),
)

/**
 * 外から通知を出す API。Home Assistant・iPhone のショートカット・cron などから `POST /api/notify` で
 * ダッシュボードにバナーと音を出す。[token] は `Authorization: Bearer …` で送ってもらう（設定の画面で作る）。
 */
@Serializable
data class NotifyApiConfig(
    val enabled: Boolean = false,
    val token: String? = null,
)

/** 設定の画面に出す、通知 API の中身（Web は /api/notify/config で読む）。 */
@Serializable
data class NotifyApiInfo(
    val enabled: Boolean,
    val token: String?,
    /** 他の端末から送るときの URL（LAN 公開が無効、または Wi-Fi の IP が取れないときは null）。 */
    val lanUrl: String?,
    val lanEnabled: Boolean,
)

@Serializable
data class NotifyApiPatch(val enabled: Boolean? = null, val regenerate: Boolean = false)

/** POST /api/notify の本文。[tone] は通知の音の ID（Tones）。無ければ「LINE メモ」の音。 */
@Serializable
data class NotifyRequest(
    val title: String? = null,
    val text: String = "",
    val sound: Boolean = true,
    val tone: String? = null,
)

/** 外から届いた通知（サーバー → ダッシュボードの画面）。 */
data class ExternalNotice(val title: String, val text: String, val tone: String?)

// ---------------------------------------------------------------- プリセット

/** プリセットの数の上限。 */
const val MAX_PRESETS = 5

/**
 * プリセット 1 つ。[config] は最後にこのプリセットから切り替えたときの設定の控え（お気に入り・LAN・設定の PIN・プリセットは空にしてある）。
 * 使用中のプリセットの本当の中身は、いまの [Config] そのもの（[config] は古いことがある）。
 */
@Serializable
data class Preset(
    val id: String,
    val name: String,
    val config: Config? = null,
)

/** [active] は使用中のプリセットの id。[items] が空のうちは、プリセットを 1 つも作っていない（いまの設定が 1 つ目になる）。 */
@Serializable
data class PresetsConfig(
    val active: String = "",
    val items: List<Preset> = emptyList(),
    /** 時刻での切り替え（例: 22:00 に「夜」、6:00 に「昼」）。その時刻を過ぎたときに 1 回だけ切り替える（手で戻したらそのまま）。 */
    val schedule: List<PresetTime> = emptyList(),
)

/** [at]（"HH:mm"、端末の時刻）になったら、プリセット [id] に切り替える。 */
@Serializable
data class PresetTime(val at: String, val id: String)

const val MAX_PRESET_TIMES = 6

/**
 * アプリの設定画面を開くときの PIN（既定はオフ）。ハッシュは LAN の PIN と同じ PBKDF2。
 * LAN の PIN（Web の設定画面）とは別のもの。
 */
@Serializable
data class SettingsLockConfig(
    val enabled: Boolean = false,
    val pinHash: String? = null,
    val pinSalt: String? = null,
    val pinIterations: Int = 0,
    val pinAlgorithm: String = "PBKDF2WithHmacSHA256",
)

/** 設定画面へ返す公開用の設定。PIN のハッシュとソルトは絶対に含めない。 */
@Serializable
data class LanPublic(val enabled: Boolean = false, val pinSet: Boolean = false)

/** 端末トークンは返さない。設定済みかどうかだけ伝える。 */
@Serializable
data class MemoPublic(
    val enabled: Boolean = false,
    val endpoint: String = "",
    val tokenSet: Boolean = false,
    val pollIntervalMs: Long = 30_000,
)

/** 更新用トークンは返さない。連携済みかどうかだけ伝える。 */
@Serializable
data class SpotifyPublic(
    val enabled: Boolean = false,
    val clientId: String = "",
    val connected: Boolean = false,
    val saveLyrics: Boolean = true,
    val background: String = "flow",
    val monoColor: String = DEFAULT_MONO_COLOR,
    val layout: SpotifyLayout = SpotifyLayout(),
)

@Serializable
data class PublicConfig(
    val configVersion: Long,
    val lan: LanPublic,
    val location: LocationConfig,
    val units: UnitsConfig,
    val display: DisplayConfig,
    val refresh: RefreshConfig,
    val disaster: DisasterConfig,
    val feed: FeedConfig,
    val memo: MemoPublic,
    val spotify: SpotifyPublic = SpotifyPublic(),
    val notifications: NotificationConfig = NotificationConfig(),
    val wallpaper: WallpaperConfig = WallpaperConfig(),
    val train: TrainPublic = TrainPublic(),
    val calendar: CalendarPublic = CalendarPublic(),
    val stocks: StocksConfig = StocksConfig(),
    val countdown: CountdownConfig = CountdownConfig(),
    val photos: PhotoPublic = PhotoPublic(),
    val crypto: CryptoConfig = CryptoConfig(),
    val ships: ShipPublic = ShipPublic(),
    val github: GithubPublic = GithubPublic(),
    val home: HomePublic = HomePublic(),
    val widgets: WidgetsPublic = WidgetsPublic(),
    /** Web の設定画面が選択肢を組み立てるための一覧。アプリの設定画面と同じものを使う。 */
    val choices: SettingChoices = SettingChoices.ALL,
)

@Serializable
data class Choice(val value: String, val label: String)

/** 「カードの配置」の 1 枚ぶんの情報（[CardLayout.Card] と同じ）。 */
@Serializable
data class CardChoice(val id: String, val label: String, val span: Int, val min: Int, val flag: String = "")

@Serializable
data class SettingChoices(
    val accents: List<Choice>,
    val tones: List<Choice>,
    val cardColors: List<Choice> = emptyList(),
    val cards: List<CardChoice> = emptyList(),
    val layoutRows: Int = CardLayout.LAYOUT_ROWS,
    val portraitRows: Int = CardLayout.PORTRAIT_ROWS,
    val columns: Int = CardLayout.COLUMNS,
    /** 自作カードのひな形（Web の設定画面の「ひな形」）。 */
    val widgetTemplates: List<WidgetTemplateChoice> = emptyList(),
) {
    companion object {
        /** いまの言語の名前で作る（言語を切り替えたら Web の設定画面の選択肢も変わる）。 */
        val ALL: SettingChoices get() = SettingChoices(
            accents = Accents.ALL.map { Choice(it.hex, it.label) },
            tones = Tones.ALL.map { Choice(it.id, it.label) },
            cardColors = CardColors.ALL.map { Choice(it.hex, it.label) },
            cards = CardLayout.Card.entries.map { CardChoice(it.name, it.label, it.span, it.min, it.flag) },
            widgetTemplates = WIDGET_TEMPLATES.map { WidgetTemplateChoice(it.id, it.label, it.apply(WidgetDef("w1"))) },
        )
    }
}

fun Config.toPublic() = PublicConfig(
    configVersion = configVersion,
    lan = LanPublic(enabled = lan.enabled, pinSet = lan.pinHash != null),
    location = location,
    units = units,
    display = display,
    refresh = refresh,
    disaster = disaster,
    feed = feed,
    memo = MemoPublic(
        enabled = memo.enabled,
        endpoint = memo.endpoint,
        tokenSet = !memo.token.isNullOrBlank(),
        pollIntervalMs = memo.pollIntervalMs,
    ),
    spotify = SpotifyPublic(
        enabled = spotify.enabled,
        clientId = spotify.clientId,
        connected = !spotify.refreshToken.isNullOrBlank(),
        saveLyrics = spotify.saveLyrics,
        background = spotify.background,
        monoColor = spotify.monoColor,
        layout = spotify.layout,
    ),
    notifications = notifications,
    wallpaper = wallpaper,
    train = TrainPublic(
        enabled = train.enabled,
        tokenSet = !train.token.isNullOrBlank(),
        challengeTokenSet = !train.challengeToken.isNullOrBlank(),
        railways = train.railways,
    ),
    calendar = CalendarPublic(
        enabled = calendar.enabled,
        mode = calendar.mode,
        appleId = calendar.appleId,
        passwordSet = !calendar.password.isNullOrBlank(),
        icsUrlSet = !calendar.icsUrl.isNullOrBlank(),
        daysAhead = calendar.daysAhead,
    ),
    stocks = stocks,
    countdown = countdown,
    photos = PhotoPublic(
        enabled = photos.enabled,
        albumUrlSet = !photos.albumUrl.isNullOrBlank(),
        intervalSec = photos.intervalSec,
        shuffle = photos.shuffle,
        screensaverStyle = photos.screensaverStyle,
    ),
    crypto = crypto,
    ships = ShipPublic(apiKeySet = !ships.apiKey.isNullOrBlank()),
    github = GithubPublic(
        user = github.user,
        tokenSet = !github.token.isNullOrBlank(),
        days = github.days,
        showGraph = github.showGraph,
        showCommits = github.showCommits,
        showPulls = github.showPulls,
        showIssues = github.showIssues,
        showRepos = github.showRepos,
        showProfile = github.showProfile,
    ),
    home = HomePublic(
        remoSet = !home.remoToken.isNullOrBlank(),
        switchbotSet = !home.switchbotToken.isNullOrBlank() && !home.switchbotSecret.isNullOrBlank(),
        intervalMin = home.intervalMin,
        hidden = home.hidden,
    ),
    widgets = widgets.toPublic(),
)

/**
 * 設定画面の「全て保存」。公開設定・LINE メモ・Spotify を 1 回で保存する。
 * トークン類は書き込み専用で、この経路からも読み出せない。
 */
@Serializable
data class SaveAllRequest(
    val settings: ConfigPatch = ConfigPatch(),
    val memo: MemoPatch? = null,
    val spotify: SpotifyPatch? = null,
    val train: TrainPatch? = null,
    val calendar: CalendarPatch? = null,
    val photos: PhotoPatch? = null,
    val ships: ShipPatch? = null,
    val github: GithubPatch? = null,
    val home: HomePatch? = null,
    val widgets: WidgetsPatch? = null,
)

/** 設定画面から送られてくる更新差分。未指定(null)の項目は変更しない。 */
@Serializable
data class ConfigPatch(
    val location: LocationConfig? = null,
    val units: UnitsConfig? = null,
    val display: DisplayConfig? = null,
    val refresh: RefreshConfig? = null,
    val disaster: DisasterConfig? = null,
    val feed: FeedConfig? = null,
    val notifications: NotificationConfig? = null,
    val stocks: StocksConfig? = null,
    val countdown: CountdownConfig? = null,
    val crypto: CryptoConfig? = null,
)

/** Spotify 設定の更新。refreshToken は認可の経路でしか入らない。 */
@Serializable
data class SpotifyPatch(
    val enabled: Boolean? = null,
    val clientId: String? = null,
    val saveLyrics: Boolean? = null,
    val background: String? = null,
    val monoColor: String? = null,
    val layout: SpotifyLayout? = null,
)

/** メモ設定の更新。token は書き込み専用で、読み出し経路は用意しない。 */
@Serializable
data class MemoPatch(
    val enabled: Boolean? = null,
    val endpoint: String? = null,
    val token: String? = null,
    val pollIntervalMs: Long? = null,
)

// ---------------------------------------------------------------- API 応答

@Serializable
data class DeviceState(
    /** サーバー時刻(epoch ms)。クライアント時計のズレ補正にのみ使う。 */
    val serverTime: Long,
    val deviceTimezone: String,
    val wifi: WifiState,
    val weather: WeatherState,
    val deviceStats: DeviceStats = DeviceStats(),
    val disaster: DisasterState = DisasterState(),
    val feed: FeedState = FeedState(),
    val memo: MemoState = MemoState(),
    val spotify: SpotifyState = SpotifyState(),
    val train: TrainState = TrainState(),
    val today: TodayState = TodayState(),
    val calendar: CalendarState = CalendarState(),
    val stocks: StocksState = StocksState(),
    val holidays: List<Holiday> = emptyList(),
    val photos: PhotoState = PhotoState(),
    val crypto: CryptoState = CryptoState(),
    val github: GithubState = GithubState(),
    val home: HomeState = HomeState(),
    val health: HealthState = HealthState(),
    val widgets: WidgetsState = WidgetsState(),
    val config: PublicConfig,
)

@Serializable
data class GeocodeResult(
    /** いまの言語の名前。 */
    val name: String,
    val admin: String? = null,
    val country: String? = null,
    val latitude: Double,
    val longitude: Double,
    val timezone: String,
    val nameJa: String? = null,
    val nameEn: String? = null,
)

@Serializable
data class ApiError(val error: String, val detail: String? = null)

/** 取得先 1 つの状況（設定の「取得状況」）。[fetchedAt] は最後に取りに行った時刻（失敗も含む）。 */
@Serializable
data class SourceHealth(val name: String, val enabled: Boolean, val fetchedAt: Long, val lastError: String?)

@Serializable
data class StatusResponse(
    val sources: List<SourceHealth>,
    /** 読めずに退避した config.json（新しい順）。 */
    val quarantined: List<String>,
    /** 端末の中に残してある設定の控え（新しい順）。 */
    val backups: List<BackupInfo> = emptyList(),
)

/** ハムスター・地球儀のコマ数の選択肢（1 秒あたり）。描き直しの刻み（TICK_MS = 33ms）の 1・2・3・6 倍に当たる。 */
val ANIM_FPS = listOf(30, 15, 10, 5)

/** [fps] に近い選択肢（範囲外・古い値は丸める）。 */
fun nearestAnimFps(fps: Int): Int = ANIM_FPS.minByOrNull { kotlin.math.abs(it - fps) } ?: 15

/** コマ数 → 刻み（TICK_MS の何倍か）。 */
fun animTickMultiple(fps: Int): Long = when (nearestAnimFps(fps)) { 30 -> 1L; 15 -> 2L; 10 -> 3L; else -> 6L }
