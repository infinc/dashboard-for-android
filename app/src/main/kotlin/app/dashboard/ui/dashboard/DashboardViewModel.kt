package app.dashboard.ui.dashboard

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dashboard.AppGraph
import app.dashboard.data.CRYPTO_RANGES
import app.dashboard.data.COLLAGE_TILES
import app.dashboard.data.RemoteCommand
import app.dashboard.data.RemoteTimer
import app.dashboard.data.CryptoDetail
import app.dashboard.data.Config
import app.dashboard.data.DeviceState
import app.dashboard.data.DisasterState
import app.dashboard.data.LyricsRepository
import app.dashboard.data.SpotifyState
import app.dashboard.data.Tones
import app.dashboard.data.TyphoonTrack
import app.dashboard.data.Jma
import app.dashboard.i18n.L
import app.dashboard.i18n.Lang
import app.dashboard.ui.map.TileMapController
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.pow

/**
 * ダッシュボード画面の状態。
 *
 * データは同じプロセスの Repository から 2 秒ごとに読む（HTTP は通さない）。
 * 防災の切り替わりと充電の抜き差しの検知、タイマー、強震モニタの画像もここで持つ。
 */
class DashboardViewModel(app: Application) : AndroidViewModel(app) {

    val graph = AppGraph.get(app)
    private val prefs = app.getSharedPreferences("dashboard_ui", Context.MODE_PRIVATE)

    val config: StateFlow<Config> = graph.config.flow

    private val _state = MutableStateFlow<DeviceState?>(null)
    val state = _state.asStateFlow()

    private val _now = MutableStateFlow(System.currentTimeMillis())
    val now = _now.asStateFlow()

    private val _rssi = MutableStateFlow<List<Int?>>(emptyList())
    val rssiHistory = _rssi.asStateFlow()
    private val _cpu = MutableStateFlow<List<Int>>(emptyList())
    val cpuHistory = _cpu.asStateFlow()

    data class Toast(val title: String, val body: String, val severe: Boolean)

    private val _toast = MutableStateFlow<Toast?>(null)
    val toast = _toast.asStateFlow()
    private var toastJob: Job? = null

    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()

    data class KmoniFrame(val image: ImageBitmap? = null, val time: String = "", val failed: Boolean = false) {
        /** 画像の時刻か、取れないときの文（いまの言語で）。 */
        val label: String get() = if (failed) L("取得不可", "Unavailable") else time
    }

    private val _kmoniBase = MutableStateFlow<ImageBitmap?>(null)
    val kmoniBase = _kmoniBase.asStateFlow()
    private val _kmoni = MutableStateFlow(KmoniFrame())
    val kmoni = _kmoni.asStateFlow()
    private var kmoniFailures = 0

    /** 強震モニタの画像で見つけた強い揺れ（[level] は色から読んだ震度の目安）。閉じるまで全画面の警報を出す。 */
    data class QuakeAlert(val level: Int, val at: Long)

    private val _quakeAlert = MutableStateFlow<QuakeAlert?>(null)
    val quakeAlert = _quakeAlert.asStateFlow()
    private var quakeHits = 0
    private var quakeAlertAt = 0L

    private val _album = MutableStateFlow<Pair<String, ImageBitmap>?>(null)
    val album = _album.asStateFlow()
    private var albumLoading: String? = null

    /**
     * 雨雲レーダー。地図と雨雲（気象庁のナウキャスト）のタイルを、表示の中心のまわり 5 x 3 枚ずつ持つ。
     * 座標はズーム [zoom] のタイル 1 枚 = 256 とした値。[centerX] / [centerY] は表示の中心（ドラッグで動く）、
     * [homeX] / [homeY] は天気の地点。地図は文字や道路の無い灰色の地図（[dark] はダークのテーマ用の暗い版）。
     * 雨雲は偶数のズームにしか無い（奇数は空の画像が返る）ので、[rain] は [rainZoom] のタイルで持ち、引き伸ばして重ねる。
     * [old] は「＋」「−」を押す前のズーム [oldZoom] の地図。新しい地図が揃うまで引き伸ばして下に敷く（真っ白にしない）。
     * [oldRain] も同じく、雨雲のズームが変わる前の雨雲（[oldRainZoom]）。
     */
    data class RadarFrame(
        val zoom: Int = 0,
        val centerX: Float = 0f,
        val centerY: Float = 0f,
        val homeX: Float = 0f,
        val homeY: Float = 0f,
        val dark: Boolean = true,
        val base: Map<Pair<Int, Int>, ImageBitmap> = emptyMap(),
        val rain: Map<Pair<Int, Int>, ImageBitmap> = emptyMap(),
        val oldZoom: Int = 0,
        val old: Map<Pair<Int, Int>, ImageBitmap> = emptyMap(),
        val oldRainZoom: Int = 0,
        val oldRain: Map<Pair<Int, Int>, ImageBitmap> = emptyMap(),
        /** 雨雲の観測時刻（その日の 0 時からの分）。取れていなければ null。 */
        val observedMinute: Int? = null,
        /** 雨雲の時刻の一覧を取れなかった。 */
        val unavailable: Boolean = false,
        val failed: Boolean = false,
    ) {
        /** 注記に出す観測時刻（いまの言語で）。 */
        val label: String get() = when {
            unavailable -> L("取得できません", "Unavailable")
            observedMinute != null -> L("%d:%02d 観測", "Observed %d:%02d").format(observedMinute / 60, observedMinute % 60)
            else -> ""
        }
        /** 地点から動かしているか（地名を注記から外す）。 */
        val panned: Boolean get() = abs(centerX - homeX) > 1f || abs(centerY - homeY) > 1f
        val rainZoom: Int get() = rainZoomOf(zoom)
        val canZoomIn: Boolean get() = zoom in 1 until RADAR_ZOOM_MAX
        val canZoomOut: Boolean get() = zoom > RADAR_ZOOM_MIN
    }

    private val _radar = MutableStateFlow(RadarFrame())
    val radar = _radar.asStateFlow()
    private var radarAt = 0L
    @Volatile private var radarStamp: String? = null
    private var radarPanAt = 0L
    /** ドラッグ・「＋」「−」のたびに送る。受け取る側は 1 つだけで、足りないタイルを取りに行く（途中の取得は止めない）。 */
    private val radarWake = Channel<Unit>(Channel.CONFLATED)
    /** 「＋」「−」で選んだズーム（次に開いたときも同じにする）。 */
    private var radarZoom = prefs.getInt(RADAR_ZOOM, RADAR_ZOOM_DEFAULT).coerceIn(RADAR_ZOOM_MIN, RADAR_ZOOM_MAX)
    private val radarLock = Mutex()
    /** 取れなかったタイル（日本の外の雨雲など、サーバーが無いと答えたもの）。同じ URL を何度も取りに行かない。 */
    private val radarMissing = java.util.Collections.synchronizedSet(HashSet<String>())

    // ------------------------------------------------------------ 飛行機・船舶の地図

    /** 地図のタイルを 1 枚読む。サーバーが無いと答えた（4xx・画像でない）ら null、通信の失敗は例外。 */
    private suspend fun loadMapTile(url: String): ImageBitmap? = try {
        val bytes = graph.http.get(url).readRawBytes()
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    } catch (e: ResponseException) {
        null
    }

    private fun mapController(key: String, default: Int, min: Int, max: Int) = TileMapController(
        viewModelScope,
        ::loadMapTile,
        TileMapController::esriGray,
        savedZoom = { prefs.getInt(key, default) },
        saveZoom = { prefs.edit().putInt(key, it).apply() },
        minZoom = min,
        maxZoom = max,
    )

    val flightMap = mapController(FLIGHT_ZOOM, 8, 3, 13)
    val shipMap = mapController(SHIP_ZOOM, 10, 3, 14)
    @Volatile private var flightWide = false
    @Volatile private var shipWide = false
    val flights = FlightTracker(viewModelScope, graph.flights, { flightMap.frame.value }, { flightWide })
    val ships = graph.ships.ships
    val shipStatus = graph.ships.status

    fun setFlightFullscreen(open: Boolean) {
        flightWide = open
        flightMap.setWide(open)
    }

    fun setShipFullscreen(open: Boolean) {
        shipWide = open
        shipMap.setWide(open)
    }

    /** カードを出していて画面が見えている間だけ、地図・飛行機の取得・船の接続を動かす。 */
    private fun mapTick() {
        val c = graph.config.get()
        val dark = c.display.theme != "light"
        val wantFlights = active && c.display.showFlights
        if (wantFlights) {
            flightMap.setHome(c.location.latitude, c.location.longitude, dark)
            flightMap.start()
        } else flightMap.stop(release = !c.display.showFlights)
        flights.setActive(wantFlights)
        val wantShips = active && c.display.showShips
        if (wantShips) {
            shipMap.setHome(c.location.latitude, c.location.longitude, dark)
            shipMap.start()
            val f = shipMap.frame.value
            graph.ships.watch(if (f.ready) shipBox(f, shipWide) else null)
        } else {
            shipMap.stop(release = !c.display.showShips)
            graph.ships.watch(null)
        }
    }

    /** 全画面（Spotify・時刻）で「画面を暗くしない」を選んでいるか（次に開いたときも同じにする。両方で共通）。 */
    private val _keepAwake = MutableStateFlow(prefs.getBoolean(KEEP_AWAKE, false))
    val keepAwake = _keepAwake.asStateFlow()
    private val _fullscreenOpen = MutableStateFlow(false)

    /**
     * 無操作の減光を止めるか。全画面を開いていて、かつ「画面を暗くしない」がオンのとき。
     * 全画面を閉じたら（オンのままでも）false に戻り、MainActivity が設定の時間で暗くする予約をし直す。
     */
    val holdAwake: StateFlow<Boolean> = combine(_keepAwake, _fullscreenOpen) { on, open -> on && open }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setKeepAwake(on: Boolean) {
        _keepAwake.value = on
        prefs.edit().putBoolean(KEEP_AWAKE, on).apply()
    }

    fun setFullscreenOpen(open: Boolean) {
        _fullscreenOpen.value = open
    }

    /**
     * 写真カードに出している写真。[index] は何枚目か（1 から）、[count] はアルバムの枚数。
     * 写真の URL は切れるので持たず、読み込んだ画像だけを持つ。
     */
    data class PhotoFrame(val image: ImageBitmap, val caption: String?, val takenAt: String?, val index: Int, val count: Int)

    private val _photo = MutableStateFlow<PhotoFrame?>(null)
    val photo = _photo.asStateFlow()

    /** 写真の全画面が「コラージュ」のときのタイル（新しい写真が来るたび、いちばん古いタイルから 1 枚ずつ入れ替える）。それ以外の見せ方では空（メモリを使わない）。 */
    private val _collage = MutableStateFlow<List<PhotoFrame>>(emptyList())
    val collage = _collage.asStateFlow()
    private var collageNext = 0
    /** 出す順（写真の guid）。アルバムの中身か「順番を混ぜる」が変わったら作り直す。 */
    private var photoOrder: List<String> = emptyList()
    private var photoOrderKey: Any? = null
    private var photoPos = -1
    private var photoShownAt = 0L
    private val pollLock = Any()
    @Volatile private var albumFailed: Pair<String, Long>? = null
    /** 画像の URL が切れていたとき、次に読みに行ってよい時刻。 */
    private var photoRetryAt = 0L
    private val photoWake = Channel<Unit>(Channel.CONFLATED)

    // ------------------------------------------------------------ 声の操作

    private val _openRequests = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** 声で「全画面を開く」（カードの名前）／「閉じる」（"close"）。画面（DashboardScreen）が受けて開閉する。 */
    val openRequests = _openRequests

    /** 聞き取った候補を操作にして動かし、結果をバナーに出す。 */
    fun voiceCommand(candidates: List<String>) {
        val presets = graph.presets.list().items.map { app.dashboard.data.RemotePreset(it.id, it.name) }
        val heard = candidates.firstOrNull().orEmpty()
        val action = app.dashboard.data.VoiceCommands.parseAny(candidates, presets)
        val title = L("声の操作", "Voice")
        if (action == null) {
            showToast(title, L("「$heard」は操作として読めませんでした", "Didn't understand “$heard”"), false)
            return
        }
        val done: String = when (action) {
            is app.dashboard.data.VoiceAction.Timer -> { pickTimer(action.minutes / 60, action.minutes % 60); startTimer(); L("${action.minutes} 分のタイマー", "${action.minutes}-minute timer") }
            app.dashboard.data.VoiceAction.StopTimer -> { resetTimer(); L("タイマーを止めました", "Timer stopped") }
            is app.dashboard.data.VoiceAction.Privacy -> {
                graph.privacy.set(action.on ?: !graph.privacy.on.value)
                if (graph.privacy.on.value) L("プライバシーモード: オン", "Privacy mode: on") else L("プライバシーモード: オフ", "Privacy mode: off")
            }
            is app.dashboard.data.VoiceAction.Preset -> { switchPreset(action.id); L("プリセットを切り替えます", "Switching preset") }
            is app.dashboard.data.VoiceAction.Open -> { _openRequests.tryEmit(action.card); L("全画面で開きます", "Opening full screen") }
            app.dashboard.data.VoiceAction.Close -> { _openRequests.tryEmit("close"); L("閉じます", "Closing") }
            is app.dashboard.data.VoiceAction.Spotify -> { spotifyControl(action.action); "Spotify: ${action.action}" }
        }
        showToast(title, "“$heard” → $done", false)
    }

    // ------------------------------------------------------------ カメラ

    class CameraFrame(val image: ImageBitmap, val at: Long)

    private val _cameraFrames = MutableStateFlow<Map<String, CameraFrame>>(emptyMap())
    val cameraFrames = _cameraFrames.asStateFlow()
    private val _cameraErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val cameraErrors = _cameraErrors.asStateFlow()
    private val cameraFetchedAt = HashMap<String, Long>()
    private val motion = HashMap<String, app.dashboard.data.MotionTracker>()

    /** 背景画像。設定で選ばれた（imageSetAt が変わった）ときだけ読み直す。 */
    private val _wallpaper = MutableStateFlow<ImageBitmap?>(null)
    val wallpaper = _wallpaper.asStateFlow()

    enum class TimerMode { IDLE, RUNNING, RINGING }

    data class TimerState(
        val mode: TimerMode = TimerMode.IDLE,
        val endAt: Long = 0,
        val hours: Int = 0,
        val minutes: Int = 5,
    )

    private val _timer = MutableStateFlow(restoreTimer())
    val timer = _timer.asStateFlow()

    @Volatile
    private var active = true
    private var lastCharging: Boolean? = null

    init {
        // スマホ向けリモコン（/remote）からのタイマー操作を受け、タイマーの状態をリモコンへ見せる
        viewModelScope.launch {
            graph.remoteCommands.collect { c ->
                when (c) {
                    is RemoteCommand.StartTimer -> { pickTimer(c.minutes / 60, c.minutes % 60); startTimer() }
                    RemoteCommand.StopTimer -> resetTimer()
                }
            }
        }
        viewModelScope.launch {
            _timer.collect { t ->
                graph.remoteTimer.value = RemoteTimer(
                    when (t.mode) { TimerMode.RUNNING -> "running"; TimerMode.RINGING -> "ringing"; else -> "idle" },
                    t.endAt,
                )
            }
        }
        // 外から届いた通知（POST /api/notify）。LINE メモと同じようにバナーと音で知らせる
        viewModelScope.launch(Dispatchers.IO) {
            graph.externalNotices.collect { n ->
                showToast(n.title, n.text, severe = false)
                n.tone?.let { graph.notices.play(it, Tones.DEFAULT_MEMO) }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            config.map { it.wallpaper.imageSetAt }.distinctUntilChanged().collect { at ->
                _wallpaper.value = if (at > 0) graph.wallpaper.load()?.asImageBitmap() else null
            }
        }
        viewModelScope.launch {
            while (true) {
                val t = System.currentTimeMillis()
                _now.value = t
                tickTimer(t)
                delay(1000 - t % 1000)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                if (active) poll()
                delay(POLL_MS)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            // アプリの更新。起動のすぐあとに 1 回確認し、新しい版があれば画面の真ん中で知らせる。
            // そのあとは点けっぱなしの端末のために 12 時間ごとに静かに確認する（フッターのボタンだけ出す）
            delay(UPDATE_FIRST_DELAY_MS)
            // 更新のあとの最初の起動ならリリースノートを出す（このときは新しい版の案内を重ねない）
            graph.updater.checkJustUpdated()
            graph.updater.check()
            if (graph.updater.whatsNew.value != null) {
                // ノートを閉じてから、さらに新しい版があれば案内する
                graph.updater.whatsNew.first { it == null }
            }
            if (graph.updater.hasUpdate) graph.updater.showDialog()
            while (true) {
                delay(UPDATE_CHECK_MS)
                graph.updater.check()
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            // 降り始めの予報（降水ナウキャストは 5 分ごとに出る）。起動直後は天気が揃うのを少し待つ
            delay(20_000)
            while (true) {
                if (active) try { rainTick() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                delay(RAIN_CHECK_MS)
            }
        }
        viewModelScope.launch {
            while (true) {
                runCatching { mapTick() }
                delay(1_000)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                if (active && wantsKmoni()) kmoniTick()
                else if (!wantsKmoni() && (_kmoniBase.value != null || _kmoni.value.image != null)) {
                    // 強震モニタを切ったら画像を手放す（出し直すときに取り直す）
                    _kmoniBase.value = null
                    _kmoni.value = KmoniFrame()
                }
                delay(KMONI_MS)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                if (active) try { quakeAlertTick() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                delay(QUAKE_MS)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                try { cameraTick() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                delay(1_000)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                if (active) try { photoTick() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                // 1 秒ごとに切り替えの時刻を見る。カードを押されたらすぐ次へ
                withTimeoutOrNull(1_000) { photoWake.receive() }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val showRadar = graph.config.get().display.showRadar
                if (active && showRadar) {
                    try { radarTick() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                } else if (!showRadar && _radar.value.zoom != 0) {
                    // カードを外したら地図と雨雲のタイル（全画面のあとは十数 MB）を手放す。ズームは radarZoom に残る
                    _radar.value = RadarFrame()
                    radarStamp = null
                    radarAt = 0
                    radarMissing.clear()
                }
                // 1 分待つ。ドラッグ・「＋」「−」があればすぐに足りないタイルを取りに行く
                withTimeoutOrNull(RADAR_CHECK_MS) {
                    while (true) {
                        radarWake.receive()
                        delay(150)
                        if (active) try { loadRadarTiles() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                    }
                }
            }
        }
    }

    /** 画面が見えていない間（別アプリ・ブラウズ中）は取得と描画の材料集めを止める。 */
    fun setActive(on: Boolean) {
        active = on
        if (on) viewModelScope.launch(Dispatchers.IO) { poll() }
    }

    fun refreshAll() {
        if (_refreshing.value) return
        _refreshing.value = true
        viewModelScope.launch(Dispatchers.IO) {
            graph.settings.refreshAll()
            poll()
            _refreshing.value = false
        }
    }

    /** 操作は Spotify を鳴らしている端末へ送る。このタブレットから音は出ない。 */
    fun spotifyControl(action: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = when (action) {
                "like" -> graph.spotify.setLiked(true)
                "unlike" -> graph.spotify.setLiked(false)
                else -> graph.spotify.control(action)
            }
            result.onFailure { showToast("Spotify", it.message ?: L("操作できません", "Can't control playback"), false) }
            poll()
        }
    }

    /**
     * 暗号通貨カードの「−」「＋」。チャートの期間（横の幅）を 1 段ずつ短く・長くして、すぐに取り直す。
     * 設定画面の「チャートの期間」と同じ値を書き換える。
     */
    fun stepCryptoRange(step: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = CRYPTO_RANGES.indexOf(graph.config.get().crypto.range).coerceAtLeast(0)
            val next = CRYPTO_RANGES[(current + step).coerceIn(0, CRYPTO_RANGES.lastIndex)]
            if (next == CRYPTO_RANGES[current]) return@launch
            runCatching { graph.config.update { it.copy(crypto = it.crypto.copy(range = next)) } }.onFailure { return@launch }
            runCatching { graph.crypto.refreshIfDue(true) }
            poll()
        }
    }

    /** 暗号通貨の全画面のチャート。全画面で通貨・期間・描き方を変えるたびに呼ぶ（設定は変えない）。 */
    suspend fun cryptoDetail(coin: String, currency: String, days: String, candle: Boolean): Result<CryptoDetail> =
        runCatching { graph.crypto.detail(coin, currency, days, candle) }

    fun showToast(title: String, body: String, severe: Boolean) {
        _toast.value = Toast(title, body, severe)
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(TOAST_MS)
            _toast.value = null
        }
    }

    // ------------------------------------------------------------ 取得

    /**
     * 定期のほか、更新ボタン・画面の復帰・Spotify の操作からも IO スレッドで呼ばれる。重なると「前の値と比べて鳴らす」判定
     * （充電・メモ・警報・Wi-Fi）が二重に通り、通知が 2 回出るので 1 本ずつにする。
     */
    private fun poll() = synchronized(pollLock) {
        val s = runCatching { graph.snapshot() }.getOrNull() ?: return
        _state.value = s
        _rssi.update { (it + s.wifi.rssiDbm).takeLast(HISTORY) }
        s.deviceStats.cpuPercent?.let { c -> _cpu.update { (it + c).takeLast(HISTORY) } }
        checkCharging(s.deviceStats.charging)
        if (s.config.disaster.enabled && s.disaster.available) checkDisaster(s.disaster)
        checkBattery(s.deviceStats)
        checkMemo(s.memo)
        checkWifi(s.wifi.connected)
        loadAlbum(s.spotify.albumImageUrl)
    }

    /** 挿したら低→高、抜けたら高→低。起動直後は前の状態が無いので鳴らさない。 */
    private fun checkCharging(charging: Boolean) {
        val before = lastCharging
        lastCharging = charging
        if (before == null || before == charging) return
        val n = graph.config.get().notifications
        if (n.chargingSound) graph.notices.play(n.chargingTone, Tones.DEFAULT_CHARGING, reversed = !charging)
    }

    // ------------------------------------------------------------ 通知（電池・LINE メモ・Wi-Fi・降り始め）
    // どれも「状態が変わった瞬間」に 1 回だけ、音とバナーで知らせる。設定で切ったものは音もバナーも出さない。

    /** 電池の残量が少ない・温度が高いの通知を、もう一度出してよいか（戻ったら true に戻す）。 */
    private var batteryLowArmed = true
    private var batteryHotArmed = true
    /** 最後に知らせた LINE メモの受信時刻（再起動しても同じメモで鳴らないよう保存する）。 */
    private var memoSeenAt = prefs.getLong(MEMO_SEEN, -1L)
    private var wifiWasConnected: Boolean? = null
    private var wifiDownPolls = 0
    private var rainArmed = true
    private var rainDryChecks = 0

    private fun notify(title: String, body: String, tone: String, fallback: String, severe: Boolean = false) {
        showToast(title, body, severe)
        graph.notices.play(tone, fallback)
    }

    private fun checkBattery(stats: app.dashboard.data.DeviceStats) {
        val n = graph.config.get().notifications
        stats.batteryPercent?.let { p ->
            // 境目で 19 と 20 を行き来しても鳴り続けないよう、2% 戻るまで次を出さない
            if (p >= n.batteryLowPercent + 2 || stats.charging) batteryLowArmed = true
            if (n.batteryLowEnabled && batteryLowArmed && !stats.charging && p < n.batteryLowPercent) {
                batteryLowArmed = false
                notify(L("電池の残量", "Battery level"), L("残りが $p% になりました（${n.batteryLowPercent}% を切りました）。充電してください。", "Battery is at $p% (below ${n.batteryLowPercent}%). Please charge it."), n.batteryLowTone, Tones.DEFAULT_BATTERY_LOW)
            }
        }
        stats.batteryTemperatureC?.let { t ->
            if (t <= n.batteryHotC - 1) batteryHotArmed = true
            if (n.batteryHotEnabled && batteryHotArmed && t > n.batteryHotC) {
                batteryHotArmed = false
                notify(L("電池の温度", "Battery temperature"), L("電池が %.1f ℃ になりました（%d ℃ を超えました）。直射日光や充電のしすぎに気をつけてください。", "The battery is at %.1f °C (above %d °C). Avoid direct sunlight and overcharging.").format(t, n.batteryHotC), n.batteryHotTone, Tones.DEFAULT_BATTERY_HOT, severe = true)
            }
        }
    }

    private fun checkMemo(m: app.dashboard.data.MemoState) {
        if (m.fetchedAt == 0L) return
        val newest = m.items.maxOfOrNull { it.receivedAt } ?: m.receivedAt
        // 初めて読んだときは、すでにあるメモを知らせない
        if (memoSeenAt < 0) {
            memoSeenAt = newest
            prefs.edit().putLong(MEMO_SEEN, newest).apply()
            return
        }
        if (newest <= memoSeenAt) return
        val fresh = m.items.filter { it.receivedAt > memoSeenAt }.maxByOrNull { it.receivedAt }
        memoSeenAt = newest
        prefs.edit().putLong(MEMO_SEEN, newest).apply()
        val n = graph.config.get().notifications
        if (!n.memoEnabled) return
        // プライバシーモード中（LINE メモを伏せる設定）は、バナーにも中身と送り主を出さない
        if (graph.privacy.covers(app.dashboard.data.CardLayout.Card.MEMO, graph.config.get().display)) {
            notify(L("LINE メモ", "LINE memo"), L("新しいメモが届きました", "A new memo has arrived"), n.memoTone, Tones.DEFAULT_MEMO)
            return
        }
        val text = (fresh?.text ?: m.text).orEmpty().replace('\n', ' ').let { if (it.length > 60) it.take(60) + "…" else it }
        val from = fresh?.senderName ?: m.senderName
        notify(L("LINE メモ", "LINE memo") + (from?.let { L("（$it）", " ($it)") } ?: ""), text.ifEmpty { L("新しいメモが届きました", "A new memo has arrived") }, n.memoTone, Tones.DEFAULT_MEMO)
    }

    private fun checkWifi(connected: Boolean) {
        val n = graph.config.get().notifications
        if (connected) {
            wifiWasConnected = true
            wifiDownPolls = 0
            return
        }
        // 一瞬の切り替え（ローミングなど）で鳴らないよう、2 回続けて（約 4 秒）切れていたら知らせる
        if (wifiWasConnected == true && ++wifiDownPolls >= 2) {
            wifiWasConnected = false
            if (n.wifiLostEnabled) notify("Wi-Fi", L("Wi-Fi の接続が切れました。天気などが更新されなくなります。", "Wi-Fi disconnected. Weather and other data will stop updating."), n.wifiLostTone, Tones.DEFAULT_WIFI_LOST, severe = true)
        }
    }

    /**
     * 天気の地点で [NotificationConfig.rainMinutes] 分以内に雨が降り始める予報が出たら知らせる（5 分ごと）。
     * 知らせたあとは、降らない（予報にも無い）状態が 2 回続くまで次を出さない。
     */
    private suspend fun rainTick() {
        val c = graph.config.get()
        if (!c.notifications.rainEnabled) return
        val weather = _state.value?.weather ?: return
        when (val r = graph.rain.check(c.location.latitude, c.location.longitude, c.notifications.rainMinutes, weather)) {
            is app.dashboard.data.RainForecast.Result.Starts -> {
                rainDryChecks = 0
                if (rainArmed) {
                    rainArmed = false
                    val n = graph.config.get().notifications
                    notify(L("まもなく雨", "Rain soon"), L("${c.location.name}で、約 ${r.minutes} 分後に雨が降り始める予報です（${r.source}）。", "Rain is forecast to start in about ${r.minutes} min at ${c.location.displayName(graph.disaster.state.areaNameEn)} (${r.source})."), n.rainTone, Tones.DEFAULT_RAIN)
                }
            }
            app.dashboard.data.RainForecast.Result.Raining -> {
                rainDryChecks = 0
                rainArmed = false
            }
            app.dashboard.data.RainForecast.Result.Dry -> if (++rainDryChecks >= 2) rainArmed = true
            app.dashboard.data.RainForecast.Result.Unknown -> {}
        }
    }

    /**
     * 警報・注意報・津波・台風・噴火が新しく出たか切り替わったときだけ知らせる。
     * 発表時刻は比べない（内容が同じでも打ち直されるため）。台風は号数・名前・大きさ・強さだけを見る。
     */
    private fun checkDisaster(d: DisasterState) {
        val marks = mapOf(
            "tsunami" to d.tsunami.joinToString("|") { it.title ?: "津波情報" },
            "warning" to (listOf(d.headline.orEmpty()) + d.activeAreas.map { it.code + ":" + it.kinds.joinToString(",") })
                .joinToString("|"),
            "typhoon" to d.typhoons.joinToString("|") { listOf(it.number, it.name, it.scale, it.intensity).joinToString("/") },
            "volcano" to d.volcanoes.joinToString("|") { it.name + "/" + it.level },
        )
        if (!prefs.getBoolean(SEEN_INIT, false)) {
            saveSeen(marks)
            return
        }
        val changed = marks.filter { (k, v) -> prefs.getString("$SEEN_PREFIX$k", "") != v }.keys.toList()
        if (changed.isEmpty()) return
        saveSeen(marks)

        val n = graph.config.get().notifications
        if (n.disasterSound) graph.notices.play(n.disasterTone, Tones.DEFAULT_DISASTER)
        showToast(changed.joinToString(L(" ・ ", " · ")) { ALERT_LABELS.getValue(it) }, alertDetail(d, changed.first()), changed.first() == "tsunami")
    }

    private fun saveSeen(marks: Map<String, String>) {
        prefs.edit().apply {
            marks.forEach { (k, v) -> putString("$SEEN_PREFIX$k", v) }
            putBoolean(SEEN_INIT, true)
        }.apply()
    }

    private fun alertDetail(d: DisasterState, key: String): String = when (key) {
        "tsunami" -> d.tsunami.takeIf { it.isNotEmpty() }?.joinToString(L(" ・ ", " · ")) { Jma.tsunami(it.title) ?: L("津波情報", "Tsunami information") }
            ?: L("津波情報は解除されました", "Tsunami information has been lifted")
        "typhoon" -> d.typhoons.firstOrNull()?.let { t ->
            val kind = listOfNotNull(Jma.scale(t.scale), Jma.intensity(t.intensity)).joinToString(L("・", ", "))
            listOfNotNull(Jma.typhoonNumber(t.number), Jma.pick(t.name, t.nameEn)).joinToString(" ") + if (kind.isNotEmpty()) L("（$kind）", " ($kind)") else ""
        } ?: L("台風の情報はなくなりました", "No more typhoon information")
        "volcano" -> d.volcanoes.firstOrNull()?.let { Jma.volcanoName(it.name) + " " + Jma.volcanoLevel(it.level) } ?: L("噴火警報は出ていません", "No eruption warnings in effect")
        else -> (if (Lang.en) null else d.headline) ?: d.activeAreas.firstOrNull()?.let { (Jma.pick(it.name, d.areaNameEn) ?: it.name) + " " + it.kinds.joinToString(L("・", ", ")) { k -> Jma.kind(k) } }
            ?: L("警報・注意報は解除されました", "Warnings and advisories have been lifted")
    }

    // ------------------------------------------------------------ 画像

    private fun wantsKmoni(): Boolean {
        val d = graph.config.get().display
        return d.showDisaster && d.disasterShowKmoni
    }

    /**
     * 強震モニタのリアルタイム震度画像（jma_s）を 5 秒ごとに見て、地点のまわりが [DisasterConfig.quakeAlertLevel] 以上の色になったら警報を出す。
     * 観測点 1 つの誤作動で鳴らないよう 2 回続けたとき、鳴らしたあとは 5 分あける。設定がオフなら通信しない。
     */
    private suspend fun quakeAlertTick() {
        val c = graph.config.get()
        if (!c.disaster.quakeAlert) {
            quakeHits = 0
            return
        }
        val at = Instant.now().minusMillis(KMONI_DELAY_MS).atZone(JST)
        val url = KMONI_JMA_URL + at.format(DAY) + "/" + at.format(STAMP) + ".jma_s.gif"
        val bmp = runCatching {
            val bytes = graph.http.get(url).readRawBytes()
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull() ?: return
        val pixels = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        bmp.recycle()
        val level = app.dashboard.data.KmoniScan.levelAround(pixels, c.location.latitude, c.location.longitude)
        val threshold = c.disaster.quakeAlertLevel.coerceIn(3, 5)
        quakeHits = if (level >= threshold) quakeHits + 1 else 0
        val now = System.currentTimeMillis()
        if (quakeHits >= 2 && now - quakeAlertAt > QUAKE_COOLDOWN_MS && _quakeAlert.value == null) {
            quakeAlertAt = now
            _quakeAlert.value = QuakeAlert(level, now)
            graph.notices.startRing(c.notifications.disasterTone)
        }
    }

    fun dismissQuakeAlert() {
        graph.notices.stopRing()
        _quakeAlert.value = null
        quakeHits = 0
    }

    /** 防災科研の強震モニタ。画像は JST のファイル名で 1 秒ごとに出るので、2 秒遅らせて取る。 */
    private suspend fun kmoniTick() {
        if (_kmoniBase.value == null) _kmoniBase.value = fetchBitmap(KMONI_BASE_URL)
        val at = Instant.now().minusMillis(KMONI_DELAY_MS).atZone(JST)
        val url = KMONI_URL + at.format(DAY) + "/" + at.format(STAMP) + ".acmap_s.gif"
        val image = fetchBitmap(url)
        if (image != null) {
            kmoniFailures = 0
            _kmoni.value = KmoniFrame(image, at.format(CLOCK), failed = false)
        } else if (++kmoniFailures >= 4) {
            _kmoni.update { it.copy(failed = true) }
        }
    }

    /**
     * 雨雲は 5 分ごとに出る。地点・テーマが変わったら地図から取り直す（ズームは [zoomRadar] が合わせる）。
     * ドラッグで動かしたまま [RADAR_RETURN_MS] 触られなければ、地点へ戻す。
     * 気象庁の時刻（targetTimes）は UTC の "yyyyMMddHHmmss"。
     */
    private suspend fun radarTick() {
        val c = graph.config.get()
        val dark = c.display.theme != "light"
        val now = System.currentTimeMillis()
        // ズームは表示中のもの（「＋」「−」と同時に動いても食い違わないように、見るのは 1 か所だけ）
        val f = _radar.value
        val zoom = if (f.zoom != 0) f.zoom else radarZoom
        val (hx, hy) = homeOf(c.location.latitude, c.location.longitude, zoom)
        // 「＋」「−」で倍にした地点の座標は、計算し直した値と端数だけずれることがあるので少し幅を持たせる
        if (f.zoom == 0 || abs(f.homeX - hx) > 0.5f || abs(f.homeY - hy) > 0.5f || f.dark != dark) {
            val reset = RadarFrame(zoom, hx, hy, hx, hy, dark, observedMinute = f.observedMinute, unavailable = f.unavailable)
            if (_radar.compareAndSet(f, reset)) {
                radarMissing.clear()
                radarStamp = null
                radarAt = 0
            }
        } else if (f.panned && now - radarPanAt > RADAR_RETURN_MS) {
            _radar.update { it.copy(centerX = it.homeX, centerY = it.homeY) }
        }
        if (now - radarAt >= RADAR_MS) {
            radarAt = now
            val times = runCatching { graph.http.get(RADAR_TIMES).bodyAsText() }.getOrNull()
            val stamp = times?.let { Regex("\"basetime\"\\s*:\\s*\"(\\d{14})\"").find(it)?.groupValues?.get(1) }
            if (stamp == null) {
                _radar.update { it.copy(unavailable = true) }
            } else if (stamp != radarStamp) {
                // 新しい雨雲は揃ってから差し替える（途中で消えてちらつかないように）
                val rz = _radar.value.rainZoom
                val rain = rainKeys(_radar.value).mapNotNull { k ->
                    (fetchRadarTile(rainUrl(stamp, rz, k)) as? Tile.Ok)?.let { k to it.image }
                }.toMap()
                val local = runCatching {
                    java.time.LocalDateTime.parse(stamp, STAMP).atZone(java.time.ZoneOffset.UTC).withZoneSameInstant(ZoneId.systemDefault())
                }.getOrNull()
                radarStamp = stamp
                // 取れなかった地図も 5 分ごとに取り直す
                radarMissing.clear()
                _radar.update {
                    if (it.rainZoom != rz) it
                    else it.copy(rain = rain, observedMinute = local?.let { t -> t.hour * 60 + t.minute }, unavailable = false)
                }
            }
        }
        loadRadarTiles()
    }

    /** 地点（緯度・経度）の、ズーム [zoom] での座標（タイル 1 枚 = 256）。 */
    private fun homeOf(latitude: Double, longitude: Double, zoom: Int): Pair<Float, Float> {
        val n = 1 shl zoom
        val latR = Math.toRadians(latitude.coerceIn(-85.0, 85.0))
        val x = ((longitude + 180) / 360 * n * 256).toFloat()
        val y = ((1 - kotlin.math.ln(kotlin.math.tan(latR) + 1 / kotlin.math.cos(latR)) / Math.PI) / 2 * n * 256).toFloat()
        return x to y
    }

    /** 雨雲レーダーを画面いっぱいに出しているか。出している間は広い範囲のタイルを取る。 */
    @Volatile private var radarWide = false

    fun setRadarFullscreen(open: Boolean) {
        radarWide = open
        if (open) radarWake.trySend(Unit) else stopRainAnim()
    }

    /** 「現在地に戻る」。ズームはそのままで、表示の中心を天気の地点へ戻す。 */
    fun recenterRadar() {
        _radar.update { if (it.zoom == 0) it else it.copy(centerX = it.homeX, centerY = it.homeY) }
        radarWake.trySend(Unit)
    }

    /** ドラッグで地図を動かす。[dx] / [dy] は表示の中心を動かす量（タイル 1 枚 = 256）。足りないタイルは取りに行く。 */
    fun panRadar(dx: Float, dy: Float) {
        // 動かすとタイルが足りなくなるので、雨雲の再生はそこで止める（止めた画面は最新の雨雲）
        if (_rainAnim.value != null) stopRainAnim()
        _radar.update {
            if (it.zoom == 0) return@update it
            val world = (1 shl it.zoom) * 256f
            // 東西はつながっているので、どこまででも動かせる（タイルの URL で折り返す）。南北は地図の端まで
            it.copy(centerX = it.centerX + dx, centerY = (it.centerY + dy).coerceIn(0f, world))
        }
        radarPanAt = System.currentTimeMillis()
        radarWake.trySend(Unit)
    }

    /**
     * 「＋」（[step] = 1）で 1 段拡大、「−」（-1）で 1 段縮小。表示の中心はそのままにする。
     * 雨雲のズームが変わらない段（奇数 ⇔ 1 つ下の偶数）なら雨雲の画像は取り直さずに使う。
     */
    fun zoomRadar(step: Int) {
        if (_rainAnim.value != null) stopRainAnim()
        var changed = false
        _radar.update {
            if (it.zoom == 0) return@update it
            val z = (it.zoom + step).coerceIn(RADAR_ZOOM_MIN, RADAR_ZOOM_MAX)
            if (z == it.zoom) return@update it
            changed = true
            val k = 2f.pow(z - it.zoom)
            val sameRain = rainZoomOf(z) == it.rainZoom
            // 押す前の地図が見えている範囲を埋めていればそれを敷く。埋まっていなければ（続けて押したとき）前から敷いていた地図を使い続ける
            val useBase = it.old.isEmpty() || radarKeys(it).all { key -> key in it.base }
            val useRain = it.oldRain.isEmpty() || rainKeys(it).all { key -> key in it.rain }
            it.copy(
                zoom = z,
                centerX = it.centerX * k, centerY = it.centerY * k,
                homeX = it.homeX * k, homeY = it.homeY * k,
                base = emptyMap(),
                oldZoom = if (useBase) it.zoom else it.oldZoom,
                old = if (useBase) it.base else it.old,
                rain = if (sameRain) it.rain else emptyMap(),
                oldRainZoom = if (sameRain || !useRain) it.oldRainZoom else it.rainZoom,
                oldRain = if (sameRain || !useRain) it.oldRain else it.rain,
                failed = false,
            )
        }
        if (!changed) return
        radarZoom = _radar.value.zoom
        prefs.edit().putInt(RADAR_ZOOM, radarZoom).apply()
        radarPanAt = System.currentTimeMillis()
        radarWake.trySend(Unit)
    }


    // ---------------------------------------------------------------- 雨雲の動き（全画面だけ）

    /**
     * 雨雲の再生。1 コマ = ある時刻の雨雲のタイル（[RainAnimFrame.tiles]）。
     * [RadarFrame.rain]（いまの雨雲）とは別に持ち、止めると捨てる（メモリを食わないよう、縮めて読み、中心のまわり 5 x 3 枚だけ）。
     */
    data class RainAnimFrame(
        /** そのコマの時刻（ミリ秒）。 */
        val timeMs: Long,
        /** 予報か（false は観測）。 */
        val forecast: Boolean,
        val tiles: Map<Pair<Int, Int>, ImageBitmap>,
    ) {
        /** 画面に出す名前（「9:10 観測」「10:00 予報 +50 分」）。 */
        fun label(nowMs: Long): String {
            val t = java.time.Instant.ofEpochMilli(timeMs).atZone(ZoneId.systemDefault())
            val hm = "%d:%02d".format(t.hour, t.minute)
            return if (!forecast) L("$hm 観測", "Observed $hm") else {
                val min = ((timeMs - nowMs) / 60_000L).toInt().coerceAtLeast(0)
                L("$hm 予報（約 $min 分後）", "Forecast $hm (in ~$min min)")
            }
        }
    }

    /** 再生の状態。[frames] が揃うまで [loaded] < [total]（その間は [index] を動かさない）。 */
    data class RainAnim(
        val frames: List<RainAnimFrame> = emptyList(),
        val total: Int = 0,
        val index: Int = 0,
        val playing: Boolean = false,
        val failed: Boolean = false,
        val startedAt: Long = 0L,
    ) {
        val loaded: Int get() = frames.size
        val ready: Boolean get() = total > 0 && frames.size == total
    }

    private val _rainAnim = MutableStateFlow<RainAnim?>(null)
    /** 雨雲の再生。null のときは再生していない（いつもの 1 コマの雨雲を出す）。 */
    val rainAnim = _rainAnim.asStateFlow()
    private var rainAnimJob: Job? = null

    /**
     * 約 1 時間前から 1 時間先まで、10 分ごとの雨雲を集めて再生する。観測は targetTimes_N1、予報は targetTimes_N2（5 分ごとのうち 10 分ごと）。
     * 集め終わるまでは進み具合（[RainAnim.loaded] / [RainAnim.total]）を出す。
     */
    fun startRainAnim() {
        if (_rainAnim.value != null) return
        val f = _radar.value
        if (f.zoom == 0) return
        val keys = rainKeys(f, wide = false)
        val rz = f.rainZoom
        _rainAnim.value = RainAnim(startedAt = System.currentTimeMillis())
        rainAnimJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val observed = rainTimes("targetTimes_N1.json").sortedByDescending { it.second }
                val forecast = rainTimes("targetTimes_N2.json").sortedBy { it.second }
                // 観測は新しいほうから 1 つおき（10 分ごと）に 6 コマ（いま・10 分前…50 分前）、予報は 10 分ごとに 6 コマ
                val picks = observed.filterIndexed { i, _ -> i % 2 == 0 }.take(RAIN_ANIM_OBSERVED).reversed().map { it to false } +
                    forecast.filterIndexed { i, _ -> i % 2 == 1 }.take(RAIN_ANIM_FORECAST).map { it to true }
                if (picks.isEmpty()) {
                    _rainAnim.update { it?.copy(failed = true) }
                    return@launch
                }
                _rainAnim.update { it?.copy(total = picks.size) }
                val slots = arrayOfNulls<RainAnimFrame>(picks.size)
                val gate = kotlinx.coroutines.sync.Semaphore(RAIN_ANIM_PARALLEL)
                kotlinx.coroutines.coroutineScope {
                    picks.forEachIndexed { i, (pair, isForecast) ->
                        launch {
                            gate.withPermit {
                                val (base, valid) = pair
                                val tiles = HashMap<Pair<Int, Int>, ImageBitmap>()
                                for (k in keys) {
                                    fetchRainThumb(rainUrl(base, valid, rz, k))?.let { tiles[k] = it }
                                }
                                val at = java.time.LocalDateTime.parse(valid, STAMP).atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                                // 1 枚も取れなかったコマは使わない（雨の無いコマと見分けがつかないため）
                                if (tiles.isNotEmpty()) slots[i] = RainAnimFrame(at, isForecast, tiles)
                                // 取れたコマを時刻順に並べて見せる（進み具合は取れた数）
                                val done = slots.filterNotNull()
                                _rainAnim.update { cur -> cur?.copy(frames = done) }
                            }
                        }
                    }
                }
                val frames = slots.filterNotNull()
                if (frames.size < 2) {
                    _rainAnim.update { it?.copy(failed = true, total = frames.size) }
                    return@launch
                }
                // 「いま」のコマ（最後の観測）から再生を始める
                val start = frames.indexOfLast { !it.forecast }.coerceAtLeast(0)
                _rainAnim.update { cur -> cur?.copy(frames = frames, total = frames.size, index = start, playing = true) }
                playRainAnim()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _rainAnim.update { it?.copy(failed = true) }
            }
        }
    }

    /** 1 コマ 0.6 秒で進め、最後のコマだけ長めに止めて最初へ戻る。止める（[toggleRainAnim]）まで繰り返す。 */
    private suspend fun playRainAnim() {
        while (true) {
            val cur = _rainAnim.value ?: return
            if (!cur.playing || !cur.ready) { delay(200); continue }
            delay(if (cur.index == cur.frames.lastIndex) RAIN_ANIM_END_MS else RAIN_ANIM_STEP_MS)
            _rainAnim.update { a -> if (a != null && a.playing && a.ready) a.copy(index = (a.index + 1) % a.frames.size) else a }
        }
    }

    /** 再生・一時停止。 */
    fun toggleRainAnim() = _rainAnim.update { a -> if (a != null && a.ready) a.copy(playing = !a.playing) else a }

    /** 見たいコマへ。再生は止める。 */
    fun seekRainAnim(index: Int) = _rainAnim.update { a ->
        if (a != null && a.ready) a.copy(index = index.coerceIn(0, a.frames.lastIndex), playing = false) else a
    }

    /** 再生をやめて、集めたタイルを手放す。 */
    fun stopRainAnim() {
        rainAnimJob?.cancel()
        rainAnimJob = null
        _rainAnim.value = null
    }

    /** 気象庁の時刻の一覧の（basetime, validtime）。 */
    private suspend fun rainTimes(file: String): List<Pair<String, String>> {
        val text = graph.http.get("https://www.jma.go.jp/bosai/jmatile/data/nowc/$file").bodyAsText()
        val base = Regex("\"basetime\"\\s*:\\s*\"(\\d{14})\"\\s*,\\s*\"validtime\"\\s*:\\s*\"(\\d{14})\"")
        return base.findAll(text).map { it.groupValues[1] to it.groupValues[2] }.toList()
    }

    /** 再生用の雨雲のタイル。縦横を半分に縮めて読み（メモリを 1/4 に）、無ければ null（失敗も覚えない）。 */
    private suspend fun fetchRainThumb(url: String): ImageBitmap? {
        if (url in radarMissing) return null
        return try {
            val bytes = graph.http.get(url).readRawBytes()
            val options = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun rainUrl(base: String, valid: String, zoom: Int, k: Pair<Int, Int>) =
        "https://www.jma.go.jp/bosai/jmatile/data/nowc/$base/none/$valid/surf/hrpns/$zoom/${Math.floorMod(k.first, 1 shl zoom)}/${k.second}.png"

    /**
     * 表示の中心のまわりで足りないタイルを 1 枚ずつ取って足す。1 枚ごとにいまの表示を見直すので、
     * 取っている途中でドラッグ・ズームされても、その時点で要るタイルから取る。離れたタイルは捨てる（メモリを食わないように）。
     */
    private suspend fun loadRadarTiles() = radarLock.withLock {
        // 通信の失敗は、この回ではもう取りに行かない（次の回でまた試す）
        val failed = HashSet<String>()
        while (true) {
            val f = _radar.value
            if (f.zoom == 0) return@withLock
            val stamp = radarStamp
            val baseNeed = radarKeys(f).map { it to baseUrl(f.dark, f.zoom, it) }
                .firstOrNull { (k, url) -> k !in f.base && url !in radarMissing && url !in failed }
            if (baseNeed != null) {
                val (k, url) = baseNeed
                when (val t = fetchRadarTile(url)) {
                    is Tile.Ok -> _radar.update {
                        if (it.zoom == f.zoom && it.dark == f.dark) it.copy(base = it.base + (k to t.image), failed = false) else it
                    }
                    Tile.Missing -> Unit
                    Tile.Error -> failed += url
                }
                continue
            }
            val rz = f.rainZoom
            val rainNeed = if (stamp == null) null else rainKeys(f).map { it to rainUrl(stamp, rz, it) }
                .firstOrNull { (k, url) -> k !in f.rain && url !in radarMissing && url !in failed }
            if (rainNeed != null) {
                val (k, url) = rainNeed
                when (val t = fetchRadarTile(url)) {
                    is Tile.Ok -> _radar.update {
                        if (it.rainZoom == rz && radarStamp == stamp) it.copy(rain = it.rain + (k to t.image)) else it
                    }
                    Tile.Missing -> Unit
                    Tile.Error -> failed += url
                }
                continue
            }
            break
        }
        _radar.update { cur ->
            if (cur.zoom == 0) return@update cur
            val tx = kotlin.math.floor(cur.centerX / 256).toInt()
            val ty = (cur.centerY / 256).toInt()
            val shift = cur.zoom - cur.rainZoom
            fun near(k: Pair<Int, Int>) = abs(k.first - tx) <= 4 && abs(k.second - ty) <= 3
            fun nearRain(k: Pair<Int, Int>) = abs((k.first shl shift) - tx) <= 4 + (1 shl shift) && abs((k.second shl shift) - ty) <= 3 + (1 shl shift)
            // 見えている範囲の新しい地図（雨雲）が揃ったときだけ、敷いていた前のズームのものを捨てる
            val baseDone = radarKeys(cur).all { it in cur.base || baseUrl(cur.dark, cur.zoom, it) in radarMissing }
            val rainDone = radarStamp.let { s -> s == null || rainKeys(cur).all { it in cur.rain || rainUrl(s, cur.rainZoom, it) in radarMissing } }
            cur.copy(
                base = cur.base.filterKeys(::near),
                rain = cur.rain.filterKeys(::nearRain),
                old = if (baseDone) emptyMap() else cur.old,
                oldZoom = if (baseDone) 0 else cur.oldZoom,
                oldRain = if (rainDone) emptyMap() else cur.oldRain,
                oldRainZoom = if (rainDone) 0 else cur.oldRainZoom,
                failed = cur.base.isEmpty() && cur.old.isEmpty(),
            )
        }
    }

    private fun radarKeys(f: RadarFrame, wide: Boolean = radarWide): List<Pair<Int, Int>> {
        val n = 1 shl f.zoom
        val tx = kotlin.math.floor(f.centerX / 256).toInt()
        val ty = (f.centerY / 256).toInt()
        // 真ん中から外へ向かって取る（ドラッグした先が早く埋まる）。東西は折り返すので、x は範囲の外でもよい。
        // 全画面では画面の端まで埋まるよう広く取る
        val (wx, wy) = if (wide) 3 to 2 else 2 to 1
        return (-wx..wx).flatMap { dx -> (-wy..wy).map { dy -> Pair(tx + dx, ty + dy) } }
            .filter { it.second in 0 until n }
            .sortedBy { abs(it.first - tx) + abs(it.second - ty) }
    }

    /** 表示に要る雨雲のタイル（[RadarFrame.rainZoom] の座標）。 */
    private fun rainKeys(f: RadarFrame, wide: Boolean = radarWide): List<Pair<Int, Int>> {
        val shift = f.zoom - f.rainZoom
        return radarKeys(f, wide).map { Pair(it.first shr shift, it.second shr shift) }.distinct()
    }

    private sealed interface Tile {
        class Ok(val image: ImageBitmap) : Tile
        /** サーバーが無いと答えた（日本の外の雨雲など）。5 分ごとに忘れる。 */
        data object Missing : Tile
        /** 通信の失敗。覚えずに、また取りに行く。 */
        data object Error : Tile
    }

    /** タイルを 1 枚取る。止められた（キャンセル）ときは失敗として覚えずに、そのまま止まる。 */
    private suspend fun fetchRadarTile(url: String): Tile {
        if (url in radarMissing) return Tile.Missing
        return try {
            val bytes = graph.http.get(url).readRawBytes()
            val img = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            if (img != null) Tile.Ok(img) else Tile.Missing.also { radarMissing += url }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ResponseException) {
            radarMissing += url
            Tile.Missing
        } catch (e: Exception) {
            Tile.Error
        }
    }

    /** Esri の灰色の地図（文字・道路の記号が無く、雨雲が読みやすい）。URL は {z}/{y}/{x} の順。 */
    private fun baseUrl(dark: Boolean, zoom: Int, k: Pair<Int, Int>) =
        "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_${if (dark) "Dark" else "Light"}_Gray_Base/MapServer/tile/$zoom/${k.second}/${Math.floorMod(k.first, 1 shl zoom)}"

    private fun rainUrl(stamp: String, zoom: Int, k: Pair<Int, Int>) =
        "https://www.jma.go.jp/bosai/jmatile/data/nowc/$stamp/none/$stamp/surf/hrpns/$zoom/${Math.floorMod(k.first, 1 shl zoom)}/${k.second}.png"

    private fun loadAlbum(url: String?) {
        if (url == null || _album.value?.first == url || albumLoading == url) return
        // 取れなかったジャケットは 1 分は取り直さない（2 秒ごとの poll のたびに叩かないため）
        albumFailed?.let { (u, at) -> if (u == url && System.currentTimeMillis() - at < ALBUM_RETRY_MS) return }
        albumLoading = url
        viewModelScope.launch(Dispatchers.IO) {
            val image = fetchBitmap(url)
            if (image != null) _album.value = url to image else albumFailed = url to System.currentTimeMillis()
            albumLoading = null
        }
    }

    private suspend fun fetchBitmap(url: String): ImageBitmap? = runCatching {
        val bytes = graph.http.get(url).readRawBytes()
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()

    // ------------------------------------------------------------ Todo・プリセット

    val todos = graph.todos.items

    // ------------------------------------------------------------ プライバシーモード

    val privacy = graph.privacy.on

    fun togglePrivacy() = graph.privacy.toggle()

    fun addTodo(text: String) = graph.todos.add(text)

    fun doneTodo(id: Long) = graph.todos.done(id)

    /** ダッシュボードのプリセットのボタンから切り替える（背景画像の写しがあるので画面のスレッドでは回さない）。 */
    fun switchPreset(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { graph.presets.switchTo(id) }
                .onFailure { withContext(Dispatchers.Main) { showToast(L("プリセット", "Preset"), it.message ?: "", false) } }
        }
    }

    /**
     * 表示中のカメラだけ、それぞれの間隔で 1 コマ取る（常駐の見回りには入れない）。
     * プライバシーモードで伏せている間は取りに行かない（映像をメモリにも持たない）。
     */
    private suspend fun cameraTick() {
        val c = graph.config.get()
        val covered = graph.privacy.covers(app.dashboard.data.CardLayout.Card.CAMERA, c.display)
        val cams = c.camera.items.filter { it.url.isNotEmpty() }
        if (!active || !c.display.showCamera || covered || cams.isEmpty()) {
            if (_cameraFrames.value.isNotEmpty() || _cameraErrors.value.isNotEmpty()) {
                _cameraFrames.value = emptyMap()
                _cameraErrors.value = emptyMap()
                cameraFetchedAt.clear()
                motion.clear()
            }
            return
        }
        val now = System.currentTimeMillis()
        for (def in cams) {
            if (now - (cameraFetchedAt[def.id] ?: 0L) < def.intervalSec * 1000L) continue
            cameraFetchedAt[def.id] = now
            try {
                val bytes = graph.camera.fetch(def)
                val image = decodeScaled(bytes, CAMERA_MAX_SIDE) ?: throw app.dashboard.data.CameraException(L("画像を読めませんでした", "Couldn't decode the image"))
                _cameraFrames.value = _cameraFrames.value + (def.id to CameraFrame(image, now))
                _cameraErrors.value = _cameraErrors.value - def.id
                if (def.motionAlert) checkMotion(def, image, now)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _cameraErrors.value = _cameraErrors.value + (def.id to (e.message ?: L("取得できません", "Unavailable")))
            }
        }
        // 外した・消したカメラの分を手放す
        val ids = cams.map { it.id }.toSet()
        if (_cameraFrames.value.keys.any { it !in ids }) {
            _cameraFrames.value = _cameraFrames.value.filterKeys { it in ids }
            _cameraErrors.value = _cameraErrors.value.filterKeys { it in ids }
            motion.keys.retainAll(ids)
        }
    }

    /** 縮めた白黒のコマで前と比べ、3 コマ続けて動いたら知らせる。 */
    private fun checkMotion(def: app.dashboard.data.CameraDef, image: ImageBitmap, now: Long) {
        val small = Bitmap.createScaledBitmap(image.asAndroidBitmap(), app.dashboard.data.MotionDetector.WIDTH, app.dashboard.data.MotionDetector.HEIGHT, true)
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        if (small !== image.asAndroidBitmap()) small.recycle()
        val luma = app.dashboard.data.MotionDetector.luma(px)
        if (motion.getOrPut(def.id) { app.dashboard.data.MotionTracker() }.feed(luma, now)) {
            val n = graph.config.get().notifications
            val name = def.name.ifEmpty { def.id.uppercase() }
            // 伏せるカメラの名前は通知に出さない
            val covered = graph.privacy.covers(app.dashboard.data.CardLayout.Card.CAMERA, graph.config.get().display)
            notify(L("カメラ", "Camera"), if (covered) L("動きがありました", "Motion detected") else L("$name で動きがありました", "Motion detected on $name"), n.memoTone, Tones.DEFAULT_MEMO, severe = true)
        }
    }

    // ------------------------------------------------------------ 写真

    /** 写真カードを押したら、待たずに次の写真へ。 */
    fun nextPhoto() {
        photoShownAt = 0
        photoWake.trySend(Unit)
    }

    /**
     * 設定の間隔ごとに次の写真を読む。アルバムを取り直して中身が変わったら、出す順を作り直す（いまの写真の次から続ける）。
     * 画像の URL が切れていたら（403 など）、アルバムを取り直してもらってから次の回に読む。
     */
    private suspend fun photoTick() {
        val c = graph.config.get()
        if (!c.display.showPhotos || !c.photos.enabled) {
            _photo.value = null
            if (_collage.value.isNotEmpty()) _collage.value = emptyList()
            return
        }
        val list = graph.photos.photos
        if (list.isEmpty()) {
            if (graph.photos.state.lastError != null) _photo.value = null
            return
        }
        val key = list.map { it.guid } to c.photos.shuffle
        if (key != photoOrderKey) {
            val current = photoOrder.getOrNull(photoPos)
            photoOrder = list.map { it.guid }.let { if (c.photos.shuffle) it.shuffled() else it }
            photoOrderKey = key
            photoPos = photoOrder.indexOf(current).let { if (it >= 0) it else -1 }
            if (current == null || photoPos < 0) photoShownAt = 0
        }
        val now = System.currentTimeMillis()
        if (now < photoRetryAt) return
        val collageOn = c.photos.screensaverStyle == "collage"
        // コラージュはタイルが埋まるまで間隔を待たずに続けて読む（最初の 4 枚）
        val filling = collageOn && _collage.value.size < COLLAGE_TILES
        if (_photo.value != null && !filling && now - photoShownAt < c.photos.intervalSec * 1000L) return
        val nextPos = (photoPos + 1) % photoOrder.size
        // 1 周したら、混ぜる設定のときは順番を混ぜ直す（毎周同じ並びにしない）
        if (nextPos == 0 && c.photos.shuffle && photoOrder.size > 2) photoOrder = photoOrder.shuffled()
        val guid = photoOrder[nextPos]
        val p = list.firstOrNull { it.guid == guid } ?: return
        val image = try {
            decodeScaled(graph.http.get(p.url).readRawBytes(), PHOTO_MAX_SIDE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ResponseException) {
            graph.photos.refreshSoon()
            // 取り直しは 1 分に 1 回なので、それまで毎秒同じ URL を叩かない
            photoRetryAt = now + PHOTO_RETRY_MS
            return
        } catch (e: Exception) {
            null
        }
        photoPos = nextPos
        photoShownAt = now
        if (image != null) {
            val frame = PhotoFrame(image, p.caption, p.takenAt, list.indexOf(p) + 1, list.size)
            _photo.value = frame
            if (collageOn) {
                val tiles = _collage.value.toMutableList()
                if (tiles.size < COLLAGE_TILES) tiles += frame else tiles[collageNext % COLLAGE_TILES] = frame
                collageNext++
                _collage.value = tiles
            } else if (_collage.value.isNotEmpty()) {
                _collage.value = emptyList()
                collageNext = 0
            }
        }
    }

    /** 大きな写真は長辺 [maxSide] まで縮めて読む（この端末はメモリが少ない）。 */
    private fun decodeScaled(bytes: ByteArray, maxSide: Int): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        // inSampleSize は 2 の累乗でしか縮まないので、長辺が maxSide の 2 倍近いまま残る。残りをここで縮める
        val side = maxOf(decoded.width, decoded.height)
        if (side <= maxSide) return decoded.asImageBitmap()
        val scale = maxSide.toFloat() / side
        val scaled = Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
        if (scaled !== decoded) decoded.recycle()
        return scaled.asImageBitmap()
    }

    // ------------------------------------------------------------ 全画面の材料（台風・歌詞）

    /** 台風の進路図。全画面を開いたときにだけ取る。 */
    suspend fun typhoonTrack(id: String): Result<TyphoonTrack> = runCatching { graph.disaster.typhoonTrack(id) }

    /** 台風の進路図の地図（Esri の暗い灰色の地図、タイル 1 枚）。 */
    suspend fun darkMapTile(zoom: Int, x: Int, y: Int): ImageBitmap? =
        (fetchRadarTile(baseUrl(true, zoom, x to y)) as? Tile.Ok)?.image

    /** 再生中の曲の歌詞（LRCLIB）。見つからなければ null。 */
    suspend fun lyrics(sp: SpotifyState): Result<LyricsRepository.Lyrics?> = runCatching {
        graph.lyrics.find(sp.trackName ?: return@runCatching null, sp.artistName, sp.albumName, sp.durationMs)
    }

    // ------------------------------------------------------------ タイマー

    fun pickTimer(hours: Int, minutes: Int) {
        _timer.update { it.copy(hours = hours, minutes = minutes) }
    }

    fun startTimer() {
        val t = _timer.value
        val total = t.hours * 3600 + t.minutes * 60
        if (total <= 0) return
        _timer.value = t.copy(mode = TimerMode.RUNNING, endAt = System.currentTimeMillis() + total * 1000L)
        saveTimer()
    }

    fun resetTimer() {
        graph.notices.stopRing()
        _timer.update { it.copy(mode = TimerMode.IDLE, endAt = 0) }
        saveTimer()
    }

    private fun tickTimer(now: Long) {
        val t = _timer.value
        if (t.mode != TimerMode.RUNNING || now < t.endAt) return
        _timer.value = t.copy(mode = TimerMode.RINGING)
        saveTimer()
        graph.notices.startRing(graph.config.get().notifications.timerTone)
    }

    /** 残り時間は終了時刻で持つ（画面が止まっていた間もずれないように）。期限切れは拾わない。 */
    private fun restoreTimer(): TimerState {
        val end = prefs.getLong(TIMER_END, 0)
        return if (end > System.currentTimeMillis()) TimerState(TimerMode.RUNNING, end) else TimerState()
    }

    private fun saveTimer() {
        val t = _timer.value
        prefs.edit().putLong(TIMER_END, if (t.mode == TimerMode.RUNNING) t.endAt else 0).apply()
    }

    override fun onCleared() {
        graph.ships.watch(null)
        graph.notices.stopRing()
    }

    companion object {
        /** 雨雲レーダーのズームの範囲。4 で日本全体、11 で市区町村くらい。 */
        const val RADAR_ZOOM_MIN = 4
        const val RADAR_ZOOM_MAX = 11

        /** 気象庁の雨雲は偶数のズームだけ（10 まで）。奇数は 1 つ下の偶数を引き伸ばす。 */
        fun rainZoomOf(zoom: Int) = minOf(zoom and 1.inv(), 10)

        private const val PHOTO_MAX_SIDE = 1600
        private const val CAMERA_MAX_SIDE = 960
        private const val PHOTO_RETRY_MS = 30_000L
        private const val ALBUM_RETRY_MS = 60_000L
        private const val POLL_MS = 2_000L
        private const val KMONI_MS = 3_000L
        private const val QUAKE_MS = 5_000L
        private const val QUAKE_COOLDOWN_MS = 300_000L
        private const val RADAR_CHECK_MS = 60_000L
        private const val RADAR_MS = 300_000L
        private const val RADAR_RETURN_MS = 180_000L
        private const val RAIN_ANIM_OBSERVED = 6
        private const val RAIN_ANIM_FORECAST = 6
        private const val RAIN_ANIM_PARALLEL = 3
        private const val RAIN_ANIM_STEP_MS = 600L
        private const val RAIN_ANIM_END_MS = 1500L
        private const val RADAR_ZOOM = "radarZoom"
        private const val FLIGHT_ZOOM = "flightZoom"
        private const val SHIP_ZOOM = "shipZoom"
        private const val RADAR_ZOOM_DEFAULT = 8
        private const val RADAR_TIMES = "https://www.jma.go.jp/bosai/jmatile/data/nowc/targetTimes_N1.json"
        private const val KMONI_DELAY_MS = 2_000L
        private const val TOAST_MS = 5_000L
        private const val HISTORY = 60
        private const val SEEN_INIT = "disasterSeenInit"
        private const val SEEN_PREFIX = "disasterSeen."
        private const val TIMER_END = "timerEndAt"
        private const val MEMO_SEEN = "memoSeenAt"
        private const val RAIN_CHECK_MS = 300_000L
        private const val UPDATE_FIRST_DELAY_MS = 5_000L
        private const val UPDATE_CHECK_MS = 12 * 3_600_000L
        private const val KEEP_AWAKE = "nowPlayingKeepAwake"
        private const val KMONI_URL = "http://www.kmoni.bosai.go.jp/data/map_img/RealTimeImg/acmap_s/"
        private const val KMONI_JMA_URL = "http://www.kmoni.bosai.go.jp/data/map_img/RealTimeImg/jma_s/"
        private const val KMONI_BASE_URL = "http://www.kmoni.bosai.go.jp/data/map_img/CommonImg/base_map_w.gif"
        private val JST: ZoneId = ZoneId.of("Asia/Tokyo")
        private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
        private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
        private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

        /** 並びがそのまま通知の優先順（津波が出ていれば津波を見出しにする）。 */
        private val ALERT_LABELS get() = linkedMapOf(
            "tsunami" to L("津波", "Tsunami"),
            "warning" to L("警報・注意報", "Warnings & advisories"),
            "typhoon" to L("台風", "Typhoon"),
            "volcano" to L("噴火", "Eruption"),
        )
    }
}
