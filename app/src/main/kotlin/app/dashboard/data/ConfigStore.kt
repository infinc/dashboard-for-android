package app.dashboard.data

import android.content.Context
import android.util.Log
import app.dashboard.i18n.Lang
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import java.io.File

/**
 * filesDir/config.json を読み書きする。
 *
 * 保存のたびに configVersion を +1 する。ダッシュボードは /api/state のポーリングで
 * この値の変化を検知して再描画するため、設定変更後に手動リロードが要らない。
 */
class ConfigStore(context: Context) {

    private val dir = context.filesDir
    private val file = File(dir, "config.json")
    private val tmpFile = File(dir, "config.json.tmp")
    private val lock = Any()

    @Volatile
    private var cached: Config? = null

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun get(): Config = synchronized(lock) {
        cached?.let { return it }
        val loaded = runCatching {
            if (file.exists()) json.decodeFromString<Config>(file.readText()) else Config()
        }.getOrElse {
            // 既定値のまま次の保存で上書きすると PIN・トークン・プリセットが消えるので、壊れたファイルを先に退避する
            Log.w(TAG, "config.json の読み込みに失敗。退避して既定値で起動する", it)
            quarantine()
            Config()
        }
        cached = loaded
        Lang.current = loaded.display.language
        loaded
    }

    // lazy にしない。lazy のロックと [lock] を逆順で取り合い、起動直後の update() と画面の初回の flow の参照が重なると止まるため
    private val state = MutableStateFlow(get())

    /** アプリの画面が設定の変化を受け取るための流れ。値は [get] と常に同じ。 */
    val flow: StateFlow<Config> get() = state

    /**
     * 設定を書き換える。[mutate] の戻り値がそのまま新しい設定になる。
     * configVersion は呼び出し側では触らず、ここで必ず +1 する。
     * 保存に失敗したら [java.io.IOException] を投げ、手元の設定（[get]・[flow]）も変えない（再起動で戻る「保存したつもり」を作らない）。
     */
    fun update(mutate: (Config) -> Config): Config = synchronized(lock) {
        val current = get()
        val next = mutate(current).copy(configVersion = current.configVersion + 1)
        writeAtomically(next)
        cached = next
        Lang.current = next.display.language
        state.value = next
        next
    }

    /** 書き出し用の設定（トークン・PIN のハッシュを含む、config.json と同じ形）。 */
    fun export(): String = synchronized(lock) { json.encodeToString(get()) }

    /**
     * 書き出した設定（または退避した config.json）で置き換える。形の合わない値は保存のときと同じく整える。
     * LAN 公開・設定の PIN・背景画像は、いまの端末のものを残す（読み込みで締め出されたり、無い画像を指したりしないように）。
     * 読めない内容なら [IllegalArgumentException]。
     */
    fun restore(text: String): Config {
        val incoming = try {
            json.decodeFromString<Config>(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("config.json として読めません", e)
        }
        return update { current ->
            incoming.copy(
                configVersion = current.configVersion,
                display = sanitizeDisplay(incoming.display),
                disaster = sanitizeDisaster(incoming.disaster),
                refresh = sanitizeRefresh(incoming.refresh),
                feed = sanitizeFeed(incoming.feed),
                notifications = sanitizeNotifications(incoming.notifications),
                stocks = sanitizeStocks(incoming.stocks),
                countdown = sanitizeCountdown(incoming.countdown),
                crypto = sanitizeCrypto(incoming.crypto),
                browser = sanitizeBrowser(incoming.browser),
                home = incoming.home.copy(
                    intervalMin = HOME_INTERVALS.minBy { kotlin.math.abs(it - incoming.home.intervalMin) },
                    hidden = incoming.home.hidden.map { it.take(80) }.distinct().take(60),
                ),
                widgets = WidgetSanitize.config(incoming.widgets),
                hooks = HookSanitize.config(incoming.hooks),
                camera = CameraSanitize.config(incoming.camera),
                lan = current.lan,
                settingsLock = current.settingsLock,
                wallpaper = current.wallpaper,
            )
        }
    }

    /** 読めずに退避した config.json の名前（新しい順）。 */
    fun quarantined(): List<String> = badFiles(dir).map { it.name }

    /** 退避した config.json の中身。名前は [quarantined] の中のものに限る（ほかのファイルは読まない）。 */
    fun quarantinedText(name: String): String? =
        badFiles(dir).firstOrNull { it.name == name }?.readText()

    /** 公開設定の差分を当てた設定を返す（保存はしない）。PIN 等の機微な値はこの経路では変わらない。 */
    fun patched(c: Config, patch: ConfigPatch): Config = c.copy(
        location = patch.location ?: c.location,
        units = patch.units ?: c.units,
        display = patch.display?.let(::sanitizeDisplay) ?: c.display,
        refresh = patch.refresh?.let(::sanitizeRefresh) ?: c.refresh,
        disaster = patch.disaster?.let(::sanitizeDisaster) ?: c.disaster,
        feed = patch.feed?.let(::sanitizeFeed) ?: c.feed,
        notifications = patch.notifications?.let(::sanitizeNotifications) ?: c.notifications,
        stocks = patch.stocks?.let(::sanitizeStocks) ?: c.stocks,
        countdown = patch.countdown?.let(::sanitizeCountdown) ?: c.countdown,
        crypto = patch.crypto?.let(::sanitizeCrypto) ?: c.crypto,
    )

    private fun sanitizeDisaster(d: DisasterConfig) = d.copy(quakeAlertLevel = d.quakeAlertLevel.coerceIn(3, 5))

    /** 通貨は CoinGecko の ID（英小文字・数字・ハイフン）。形の合わない値は既定に戻す。 */
    private fun sanitizeCrypto(cr: CryptoConfig) = CryptoConfig(
        coin = cr.coin.trim().lowercase().takeIf { CRYPTO_ID.matches(it) } ?: CryptoConfig().coin,
        currency = if (cr.currency in ALLOWED_CRYPTO_CURRENCIES) cr.currency else "jpy",
        range = if (cr.range in CRYPTO_RANGES) cr.range else "1",
        chart = if (cr.chart in ALLOWED_CRYPTO_CHARTS) cr.chart else "line",
        intervalMin = if (cr.intervalMin in CRYPTO_INTERVALS) cr.intervalMin else CryptoConfig().intervalMin,
    )

    /** 銘柄は 6 つまで（カードに並べて読める数）。記号は Yahoo Finance の表記（^N225・USDJPY=X など）。 */
    private fun sanitizeStocks(st: StocksConfig) = st.copy(
        symbols = st.symbols
            .map { StockSymbol(it.symbol.trim().uppercase(), it.label.trim().take(20).ifEmpty { it.symbol.trim() }) }
            .filter { it.symbol.isNotEmpty() && it.symbol.all { ch -> ch.isLetterOrDigit() || ch in "^=.-" } }
            .distinctBy { it.symbol }
            .take(MAX_STOCKS),
        range = if (st.range in ALLOWED_STOCK_RANGES) st.range else "1d",
    )

    private fun sanitizeCountdown(cd: CountdownConfig) = cd.copy(
        builtins = cd.builtins.filter { it in ALLOWED_COUNTDOWNS }.distinct(),
        custom = cd.custom
            .map { CountdownEvent(it.name.trim().take(30), it.date.trim()) }
            .filter { it.name.isNotEmpty() && Countdown.parseDate(it.date) != null }
            .take(MAX_COUNTDOWNS),
    )

    private fun sanitizeNotifications(n: NotificationConfig) = n.copy(
        volume = n.volume.coerceIn(0.0, 1.0),
        disasterTone = n.disasterTone.takeIf(Tones::isKnown) ?: Tones.DEFAULT_DISASTER,
        chargingTone = n.chargingTone.takeIf(Tones::isKnown) ?: Tones.DEFAULT_CHARGING,
        timerTone = n.timerTone.takeIf(Tones::isKnown) ?: Tones.DEFAULT_TIMER,
        batteryLowPercent = n.batteryLowPercent.coerceIn(5, 80),
        batteryLowTone = n.batteryLowTone.takeIf(Tones::isKnown) ?: Tones.DEFAULT_BATTERY_LOW,
        memoTone = n.memoTone.takeIf(Tones::isKnown) ?: Tones.DEFAULT_MEMO,
        batteryHotC = n.batteryHotC.coerceIn(30, 60),
        batteryHotTone = n.batteryHotTone.takeIf(Tones::isKnown) ?: Tones.DEFAULT_BATTERY_HOT,
        wifiLostTone = n.wifiLostTone.takeIf(Tones::isKnown) ?: Tones.DEFAULT_WIFI_LOST,
        // 降水ナウキャストは 5 分刻みで 60 分先まで
        rainMinutes = (n.rainMinutes / 5 * 5).coerceIn(5, 60),
        rainTone = n.rainTone.takeIf(Tones::isKnown) ?: Tones.DEFAULT_RAIN,
    )

    /** フィードは数と件数に上限を設ける。壁掛けで読める量と、取得にかかる時間の両方のため。 */
    private fun sanitizeFeed(f: FeedConfig) = f.copy(
        urls = f.urls.map { it.trim() }
            .filter { it.startsWith("http://") || it.startsWith("https://") }
            .distinct()
            .take(5),
        maxItems = f.maxItems.coerceIn(1, 40),
        autoPageSec = FEED_PAGE_SECONDS.minBy { kotlin.math.abs(it - f.autoPageSec) },
    )

    private fun sanitizeDisplay(d: DisplayConfig) = d.copy(
        // 0 にすると画面が完全に消えて操作不能に見えるため、下限を設ける
        normalBrightness = d.normalBrightness.coerceIn(0.05, 1.0),
        idleDimAfterSeconds = d.idleDimAfterSeconds.coerceIn(30, 3600),
        idleDimBrightness = d.idleDimBrightness.coerceIn(0.05, 1.0),
        accent = if (Accents.isKnown(d.accent)) d.accent.uppercase() else Accents.DEFAULT,
        theme = if (d.theme in ALLOWED_THEMES) d.theme else "dark",
        weatherFx = if (d.weatherFx in ALLOWED_WEATHER_FX) d.weatherFx else "off",
        weatherFxLevel = d.weatherFxLevel.coerceIn(1, 3),
        hamsterFps = nearestAnimFps(d.hamsterFps),
        globeFps = nearestAnimFps(d.globeFps),
        // 並びは [CardLayout.Card] の順にそろえる（Web の設定画面が同じ順で送るので、未保存の判定がずれない）
        privacyCards = CardLayout.Card.entries.map { it.name }.filter { it in d.privacyCards },
        privacyMasked = CardLayout.Card.entries.map { it.name }.filter { it in d.privacyMasked && it !in d.privacyCards },
        privacyAuto = PrivacyAuto(
            scheduleFrom = d.privacyAuto.scheduleFrom.trim().takeIf { PrivacyState.parseTime(it) != null }.orEmpty(),
            scheduleTo = d.privacyAuto.scheduleTo.trim().takeIf { PrivacyState.parseTime(it) != null }.orEmpty(),
            autoOffMinutes = d.privacyAuto.autoOffMinutes.takeIf { it in PRIVACY_AUTO_OFF_MINUTES } ?: 0,
        ),
        language = if (d.language in Lang.ALL) d.language else Lang.JA,
        cardOpacity = d.cardOpacity.coerceIn(0.2, 1.0),
        cardColor = if (CardColors.isKnown(d.cardColor)) d.cardColor.uppercase() else "",
        clockAlign = if (d.clockAlign in ALLOWED_ALIGNS) d.clockAlign else "left",
        clockDateFormat = if (d.clockDateFormat in DATE_FORMATS) d.clockDateFormat else "ja",
        cardRadius = d.cardRadius.coerceIn(CARD_RADIUS_MIN, CARD_RADIUS_MAX),
        hourlyMode = if (d.hourlyMode in ALLOWED_HOURLY_MODES) d.hourlyMode else "both",
        // 知らないキーは捨てる。重複も落とす（同じ項目が 2 度並ぶと 3 列 3 行から溢れる）。
        // 全部外すと天気カードが数字だけになるので、空になったら既定へ戻す。
        weatherFields = d.weatherFields
            .filter { it in DEFAULT_WEATHER_FIELDS }
            .distinct()
            .ifEmpty { DEFAULT_WEATHER_FIELDS },
        // 知らないカード・重複・範囲外の幅を落とし、非表示のカードは抜く（空いた分・空いた行はそのまま空ける。末尾の空の行は toSlots が落とす）
        cardLayout = CardLayout.toSlots(
            CardLayout.slots(d).flatMap { row -> CardLayout.wrapRow(row.filter { it.card.isShown(d) }) }.take(MAX_LAYOUT_ROWS),
        ),
        cardLayoutPortrait = CardLayout.toSlots(
            CardLayout.slots(d, portrait = true).flatMap { row -> CardLayout.wrapRow(row.filter { it.card.isShown(d) }, portrait = true) }.take(MAX_LAYOUT_ROWS),
        ),
    )

    /**
     * ブラウズのお気に入りを書き換える。整形（重複・件数・名前の長さ）が必ず効くよう、入口はこれ 1 つ。
     */
    fun updateFavorites(mutate: (List<Favorite>) -> List<Favorite>): Config = try {
        update { c -> c.copy(browser = sanitizeBrowser(c.browser.copy(favorites = mutate(c.browser.favorites)))) }
    } catch (e: java.io.IOException) {
        // 画面のボタンから直接呼ばれるので、保存の失敗で落とさない（お気に入りは変わらないまま）
        get()
    }

    private fun sanitizeBrowser(b: BrowserConfig) = b.copy(
        favorites = b.favorites
            .map { it.copy(url = it.url.trim(), title = it.title.trim().take(MAX_FAVORITE_TITLE)) }
            .filter { it.url.startsWith("http://") || it.url.startsWith("https://") }
            .distinctBy { it.url }
            .take(MAX_FAVORITES),
    )

    private fun sanitizeRefresh(r: RefreshConfig) = r.copy(
        // 極端な値でバッテリーと発熱が悪化しないよう、両端を固定する
        wifiIntervalMs = r.wifiIntervalMs.coerceIn(1_000, 60_000),
        weatherIntervalMs = r.weatherIntervalMs.coerceIn(300_000, 3_600_000),
    )

    private fun writeAtomically(config: Config) {
        try {
            tmpFile.writeText(json.encodeToString(config))
            // 書き込み途中に電源が落ちても config.json が壊れないよう、一時ファイル経由で差し替える
            if (!tmpFile.renameTo(file)) {
                file.writeText(tmpFile.readText())
                tmpFile.delete()
            }
        } catch (e: Exception) {
            Log.e(TAG, "config.json の保存に失敗", e)
            throw e as? java.io.IOException ?: java.io.IOException("config.json の保存に失敗", e)
        }
    }

    /**
     * 読めなかった config.json を config.json.bad-日時 に移す。前の退避を上書きしないよう日時を付け、
     * 新しい順に [KEEP_BAD] 個だけ残す。
     */
    private fun quarantine() {
        if (!file.exists()) return
        runCatching {
            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
            var dest = File(dir, "config.json.bad-$stamp")
            var n = 1
            while (dest.exists()) dest = File(dir, "config.json.bad-$stamp-${n++}")
            if (!file.renameTo(dest)) file.copyTo(dest)
            badFiles(dir).drop(KEEP_BAD).forEach { it.delete() }
            Log.w(TAG, "壊れた config.json を ${dest.name} に退避した")
        }.onFailure { Log.e(TAG, "壊れた config.json の退避に失敗", it) }
    }

    companion object {
        private const val TAG = "ConfigStore"

        @Volatile
        private var instance: ConfigStore? = null

        /**
         * プロセス内で 1 つだけ持つ。
         * サービスが書き換えた設定を Activity 側からも遅延なく読めるようにするため
         * （別インスタンスだとそれぞれのキャッシュがずれる）。
         */
        fun getInstance(context: Context): ConfigStore =
            instance ?: synchronized(this) {
                instance ?: ConfigStore(context.applicationContext).also { instance = it }
            }

        private const val KEEP_BAD = 3

        /** 退避した config.json（新しい順）。 */
        internal fun badFiles(dir: File): List<File> =
            (dir.listFiles { f -> f.name.startsWith("config.json.bad-") } ?: emptyArray())
                .sortedByDescending { it.name }

        const val MAX_FAVORITES = 30
        private const val MAX_FAVORITE_TITLE = 80

        private val ALLOWED_ALIGNS = setOf("left", "center", "right")
        private val ALLOWED_HOURLY_MODES = setOf("both", "temp", "precip")
        private val ALLOWED_THEMES = setOf("dark", "light")
        private val ALLOWED_WEATHER_FX = setOf("off", "auto", "rain", "snow", "storm", "fog", "stars")
        private val ALLOWED_STOCK_RANGES = setOf("1d", "5d", "1mo", "6mo", "1y")
        val ALLOWED_COUNTDOWNS = listOf("newyear", "christmas", "holiday", "dayoff", "fullmoon", "newmoon")
        private const val MAX_STOCKS = 6
        private val CRYPTO_ID = Regex("[a-z0-9][a-z0-9_-]{0,63}")
        private val ALLOWED_CRYPTO_CURRENCIES = setOf("jpy", "usd")
        private val ALLOWED_CRYPTO_CHARTS = setOf("line", "candle")
        private const val MAX_COUNTDOWNS = 10
        /** 配置の行数の上限。編集できるのは 4 行だが、縦向きで足したカードの分だけ多く持つことがある。 */
        private const val MAX_LAYOUT_ROWS = 12
    }
}
