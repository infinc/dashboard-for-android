package app.dashboard.server

import app.dashboard.i18n.L
import app.dashboard.i18n.Lang
import android.util.Log
import app.dashboard.AppGraph
import app.dashboard.SettingsController
import app.dashboard.data.ApiError
import app.dashboard.data.CardLayout
import app.dashboard.data.CardSlot
import app.dashboard.data.DisplayConfig
import app.dashboard.data.ExternalNotice
import app.dashboard.data.NotifyApiPatch
import app.dashboard.data.RemoteCommand
import app.dashboard.data.RemotePreset
import app.dashboard.data.RemotePresetRequest
import app.dashboard.data.RemotePrivacyRequest
import app.dashboard.data.RemoteState
import app.dashboard.data.RemoteTimerRequest
import app.dashboard.data.RemoteTimerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.dashboard.data.NotifyRequest
import app.dashboard.data.SaveAllRequest
import app.dashboard.data.Tones
import app.dashboard.data.WallpaperStore
import app.dashboard.data.WIDGET_IDS
import app.dashboard.data.WidgetPush
import app.dashboard.data.WidgetPushPatch
import app.dashboard.data.WidgetSanitize
import app.dashboard.data.WidgetTestRequest
import app.dashboard.data.toPublic
import io.ktor.http.ContentType
import io.ktor.http.withCharset
import io.ktor.http.Cookie
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.contentLength
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 内蔵 HTTP サーバー。PC や他の端末のブラウザから開く設定画面と、その API を配信する。
 * タブレット自身の画面はアプリ（Compose）が描くので、ここは使わない。
 *
 * 待受は既定で 127.0.0.1（USB の adb forward 経由だけ）、LAN 公開 ON のときだけ 0.0.0.0。
 * ポートは 8080 固定（adb forward・ブラウザの URL・Spotify の Redirect URI が同時に壊れるため）。
 */
class DashboardServer(private val graph: AppGraph) {

    private var engine: EmbeddedServer<*, *>? = null
    private val auth get() = graph.auth
    private val notifyGate = NotifyGate()
    /** 自作カードへ送る口の門番（通知の口とは別に数える。センサーが 1 秒に 1 回送ってきても通知を止めないように）。 */
    private val widgetGate = NotifyGate(minIntervalMs = WIDGET_MIN_INTERVAL_MS)
    /** Webhook の口ごとの門番（名前 → 門番）。まちがいの数も口ごとに数える。 */
    private val hookGates = java.util.concurrent.ConcurrentHashMap<String, NotifyGate>()

    @Volatile
    var boundHost: String = LOOPBACK
        private set

    @Synchronized
    fun start() {
        stop()
        val host = if (graph.config.get().lan.enabled) ANY else LOOPBACK
        boundHost = host
        engine = embeddedServer(CIO, host = host, port = PORT) { module() }.also {
            it.start(wait = false)
        }
        Log.i(TAG, "サーバー起動: http://$host:$PORT")
    }

    @Synchronized
    fun stop() {
        engine?.let { runCatching { it.stop(500, 1500) } }
        engine = null
    }

    /** 応答を返し終えてから待受を張り替える（LAN 公開の切り替え後）。 */
    fun restartLater() {
        Thread {
            Thread.sleep(300)
            runCatching { start() }.onFailure { Log.e(TAG, "サーバー再起動に失敗", it) }
        }.start()
    }

    private fun Application.module() {
        install(ContentNegotiation) { json(apiJson) }
        install(StatusPages) {
            exception<SettingsController.SettingsException> { call, cause ->
                call.respond(HttpStatusCode.BadRequest, ApiError(cause.code, cause.message))
            }
            // 壊れた JSON・型の合わない本文は送った側の誤り。内部の文言は返さない
            exception<BadRequestException> { call, _ ->
                call.respond(HttpStatusCode.BadRequest, ApiError("bad_request"))
            }
            exception<Throwable> { call, cause ->
                Log.e(TAG, "リクエスト処理で例外", cause)
                call.respond(HttpStatusCode.InternalServerError, ApiError("internal_error"))
            }
        }

        // DNS rebinding 対策。Host がこの端末（loopback・端末の IP・lan.extraHosts）でなければ何も返さない。
        // 悪いページの名前を 127.0.0.1 に向け直されると、接続元は loopback のままで Origin と Host も一致してしまうため
        intercept(ApplicationCallPipeline.Plugins) {
            if (!HostPolicy.isSelf(call.request.headers["Host"], graph.config.get().lan.extraHosts)) {
                call.respond(HttpStatusCode.Forbidden, ApiError("bad_host"))
                finish()
            }
        }

        routing {
            get("/") { call.respondRedirect("/settings") }
            get("/healthz") { call.respondText("ok", ContentType.Text.Plain) }

            get("/static/{path...}") {
                val rel = call.parameters.getAll("path").orEmpty().joinToString("/")
                if (rel.isEmpty() || rel.contains("..")) {
                    call.respond(HttpStatusCode.NotFound); return@get
                }
                serveAsset(call, "web/$rel")
            }

            get("/settings") {
                if (authorized(call)) serveAsset(call, "web/settings.html")
                else serveAsset(call, "web/login.html", HttpStatusCode.Unauthorized)
            }

            get("/api/state") {
                if (!authorized(call)) { unauthorized(call); return@get }
                call.respond(graph.snapshot())
            }

            // スマホ向けリモコン（プリセット切り替え・タイマー・プライバシーモード）。設定と同じ PIN のセッションで守る
            get("/remote") {
                if (authorized(call)) serveAsset(call, "web/remote.html")
                else serveAsset(call, "web/login.html", HttpStatusCode.Unauthorized)
            }

            get("/api/remote/state") {
                if (!authorized(call)) { unauthorized(call); return@get }
                call.respond(remoteState())
            }

            post("/api/remote/preset") {
                if (!guardWrite(call)) return@post
                val id = call.receive<RemotePresetRequest>().id
                withContext(Dispatchers.IO) { graph.presets.switchTo(id) }
                call.respond(remoteState())
            }

            post("/api/remote/timer") {
                if (!guardWrite(call)) return@post
                val req = call.receive<RemoteTimerRequest>()
                // 画面（タイマーを持つ側）が動いていないと、指示を受ける者がいない
                if (graph.remoteCommands.subscriptionCount.value == 0) {
                    call.respond(HttpStatusCode.ServiceUnavailable, ApiError("screen_off", L("タブレットの画面が動いていません", "The tablet screen isn't running")))
                    return@post
                }
                when (req.action) {
                    "start" -> graph.remoteCommands.emit(RemoteCommand.StartTimer(req.minutes.coerceIn(1, 600)))
                    "stop" -> graph.remoteCommands.emit(RemoteCommand.StopTimer)
                    else -> {
                        call.respond(HttpStatusCode.BadRequest, ApiError("bad_request")); return@post
                    }
                }
                // 画面が状態を公開するまで少し待つ
                kotlinx.coroutines.delay(250)
                call.respond(remoteState())
            }

            post("/api/remote/privacy") {
                if (!guardWrite(call)) return@post
                val on = call.receive<RemotePrivacyRequest>().on
                if (on == null) graph.privacy.toggle() else graph.privacy.set(on)
                call.respond(remoteState())
            }

            post("/api/login") {
                if (!csrfOk(call)) {
                    call.respond(HttpStatusCode.Forbidden, ApiError("bad_origin")); return@post
                }
                val body = call.receive<LoginRequest>()
                when (val result = auth.login(remoteAddress(call), body.pin)) {
                    is Auth.LoginResult.Success -> {
                        call.response.cookies.append(
                            Cookie(
                                name = Auth.SESSION_COOKIE,
                                value = result.token,
                                httpOnly = true,
                                path = "/",
                                maxAge = ((result.expiresAt - System.currentTimeMillis()) / 1000).toInt(),
                                extensions = mapOf("SameSite" to "Strict"),
                            ),
                        )
                        call.respond(LoginResponse(ok = true))
                    }
                    is Auth.LoginResult.Failed -> call.respond(
                        HttpStatusCode.Unauthorized,
                        LoginResponse(ok = false, remaining = result.remaining, message = L("PIN が違います", "Wrong PIN")),
                    )
                    is Auth.LoginResult.Locked -> call.respond(
                        HttpStatusCode.TooManyRequests,
                        LoginResponse(
                            ok = false,
                            retryAfterSeconds = result.retryAfterSeconds,
                            message = L("試行回数の上限に達しました。しばらく待ってから再試行してください", "Too many attempts. Wait a while and try again"),
                        ),
                    )
                    Auth.LoginResult.NoPinConfigured -> call.respond(
                        HttpStatusCode.Conflict,
                        LoginResponse(ok = false, message = L("PIN が未設定です。タブレットの設定画面から設定してください", "No PIN is set. Set one in the tablet's settings")),
                    )
                }
            }

            post("/api/logout") {
                auth.logout(call.request.cookies[Auth.SESSION_COOKIE])
                call.response.cookies.append(Cookie(Auth.SESSION_COOKIE, "", path = "/", maxAge = 0))
                call.respond(LoginResponse(ok = true))
            }

            get("/api/settings") {
                if (!authorized(call)) { unauthorized(call); return@get }
                call.respond(graph.config.get().toPublic())
            }

            post("/api/settings") {
                if (!guardWrite(call)) return@post
                call.respond(graph.settings.saveAll(call.receive<SaveAllRequest>()).toPublic())
            }

            /** 外から通知を出す API の設定（トークンを含む。設定の画面だけが読む）。 */
            get("/api/notify/config") {
                if (!authorized(call)) { unauthorized(call); return@get }
                call.respond(graph.settings.notifyApiInfo())
            }

            post("/api/notify/config") {
                if (!guardWrite(call)) return@post
                call.respond(graph.settings.updateNotifyApi(call.receive<NotifyApiPatch>()))
            }

            /**
             * 外から通知を出す。Cookie ではなく `Authorization: Bearer <トークン>` で確かめる（CSRF の検査はしない。
             * ブラウザは別のサイトからこのヘッダーを付けて送れない）。本文は JSON（[NotifyRequest]）か、ただの文字。
             */
            post("/api/notify") {
                val c = graph.config.get().notifyApi
                when (val r = notifyGate.check(remoteAddress(call), call.request.headers["Authorization"], c.enabled, c.token)) {
                    NotifyGate.Result.Ok -> Unit
                    NotifyGate.Result.Disabled -> { call.respond(HttpStatusCode.NotFound, ApiError("disabled")); return@post }
                    NotifyGate.Result.BadToken -> { call.respond(HttpStatusCode.Unauthorized, ApiError("bad_token")); return@post }
                    is NotifyGate.Result.Locked -> {
                        call.response.headers.append("Retry-After", r.retryAfterSeconds.toString())
                        call.respond(HttpStatusCode.TooManyRequests, ApiError("locked")); return@post
                    }
                    NotifyGate.Result.TooMany -> { call.respond(HttpStatusCode.TooManyRequests, ApiError("too_many")); return@post }
                }
                val raw = call.receiveText().take(4_096)
                val body = if (call.request.headers["Content-Type"].orEmpty().startsWith("application/json")) {
                    runCatching { apiJson.decodeFromString<NotifyRequest>(raw) }.getOrNull()
                        ?: run { call.respond(HttpStatusCode.BadRequest, ApiError("bad_request")); return@post }
                } else {
                    NotifyRequest(text = raw)
                }
                val text = body.text.trim().take(NotifyGate.MAX_TEXT)
                if (text.isEmpty()) { call.respond(HttpStatusCode.BadRequest, ApiError("empty_text")); return@post }
                val tone = if (!body.sound) null else body.tone?.takeIf(Tones::isKnown) ?: graph.config.get().notifications.memoTone
                graph.externalNotices.tryEmit(
                    ExternalNotice(body.title?.trim()?.take(NotifyGate.MAX_TITLE)?.ifEmpty { null } ?: L("お知らせ", "Notice"), text, tone),
                )
                call.respond(LoginResponse(ok = true))
            }

            /** 自作カードの「外から送る」の設定（トークンを含む。設定の画面だけが読む）。 */
            get("/api/widgets/config") {
                if (!authorized(call)) { unauthorized(call); return@get }
                call.respond(graph.settings.widgetPushInfo())
            }

            post("/api/widgets/config") {
                if (!guardWrite(call)) return@post
                call.respond(graph.settings.updateWidgetPush(call.receive<WidgetPushPatch>()))
            }

            /** 自作カードの「試しに取得」。保存していない下書きの設定で 1 回だけ取りに行き、本文と読んだ結果を返す。 */
            post("/api/widgets/test") {
                if (!guardWrite(call)) return@post
                val body = call.receive<WidgetTestRequest>()
                if (body.def.id !in WIDGET_IDS) { call.respond(HttpStatusCode.NotFound, ApiError("unknown_widget")); return@post }
                call.respond(graph.widgets.test(WidgetSanitize.def(body.def).copy(headerValue = body.def.headerValue?.takeIf { it.isNotBlank() })))
            }

            /** カメラの一覧（パスワードは返さない）。 */
            get("/api/camera/config") {
                if (!authorized(call)) { unauthorized(call); return@get }
                call.respond(graph.settings.cameraInfo())
            }

            post("/api/camera/config") {
                if (!guardWrite(call)) return@post
                call.respond(graph.settings.updateCamera(call.receive<app.dashboard.data.CameraPatch>()))
            }

            /** Webhook の口の一覧（トークンを含む。設定の画面だけが読む）。 */
            get("/api/hooks/config") {
                if (!authorized(call)) { unauthorized(call); return@get }
                call.respond(graph.settings.hooksInfo())
            }

            post("/api/hooks/config") {
                if (!guardWrite(call)) return@post
                call.respond(graph.settings.updateHooks(call.receive<app.dashboard.data.HooksPatch>()))
            }

            /**
             * 名前つきの Webhook。トークンは `Authorization: Bearer …`（IFTTT のようにヘッダーを付けられない相手のために
             * `?token=` も受けるが、URL に残るので、できればヘッダーを使う）。CSRF の検査はしない（ブラウザは別のサイトからこのヘッダーを付けて送れない）。
             * 本文は JSON（`{"value1": "…"}` など。通知の文は口のテンプレートか text・message・value1）か、ただの文字。
             */
            post("/api/hook/{name}") {
                val name = call.parameters["name"].orEmpty()
                val hooks = graph.config.get().hooks
                val def = hooks.items.firstOrNull { it.name == name }
                if (def == null) { call.respond(HttpStatusCode.NotFound, ApiError("unknown_hook")); return@post }
                val gate = hookGates.getOrPut(name) { NotifyGate() }
                val header = HookRouter.authHeader(call.request.headers["Authorization"], call.request.queryParameters["token"])
                when (val r = gate.check(remoteAddress(call), header, true, def.token)) {
                    NotifyGate.Result.Ok -> Unit
                    NotifyGate.Result.Disabled -> { call.respond(HttpStatusCode.NotFound, ApiError("disabled")); return@post }
                    NotifyGate.Result.BadToken -> { call.respond(HttpStatusCode.Unauthorized, ApiError("bad_token")); return@post }
                    is NotifyGate.Result.Locked -> {
                        call.response.headers.append("Retry-After", r.retryAfterSeconds.toString())
                        call.respond(HttpStatusCode.TooManyRequests, ApiError("locked")); return@post
                    }
                    NotifyGate.Result.TooMany -> { call.respond(HttpStatusCode.TooManyRequests, ApiError("too_many")); return@post }
                }
                if (def.action in app.dashboard.data.HOOK_CONTROL_ACTIONS && !hooks.allowControl) {
                    call.respond(HttpStatusCode.Forbidden, ApiError("control_disabled", L("操作もできる口が許されていません（設定の「Webhook」）", "Control hooks aren't allowed (Settings → Webhooks)")))
                    return@post
                }
                val raw = call.receiveText()
                if (raw.length > HookRouter.MAX_BODY) { call.respond(HttpStatusCode.PayloadTooLarge, ApiError("too_large")); return@post }
                val input = HookRouter.parse(call.request.headers["Content-Type"], raw)
                when (def.action) {
                    "notify" -> {
                        val text = HookRouter.notifyText(def.template, input)
                        if (text.isEmpty()) { call.respond(HttpStatusCode.BadRequest, ApiError("empty_text")); return@post }
                        val tone = graph.config.get().notifications.memoTone
                        graph.externalNotices.tryEmit(ExternalNotice(HookRouter.notifyTitle(def.title, input) ?: L("お知らせ", "Notice"), text, tone))
                    }
                    "widget" -> {
                        if (graph.config.get().widgets.def(def.target).source != "push") {
                            call.respond(HttpStatusCode.Conflict, ApiError("not_push", L("このカードは「外から送る」になっていません", "This card isn't set to \"Pushed from outside\"")))
                            return@post
                        }
                        val body = if (def.template.isNotBlank()) HookRouter.expand(def.template, input.fields, 300) else input.raw
                        when (val pushed = graph.widgets.push(def.target, body)) {
                            is WidgetPush.Value -> Unit
                            is WidgetPush.Bad -> { call.respond(HttpStatusCode.BadRequest, ApiError("bad_value", pushed.reason)); return@post }
                        }
                    }
                    "preset" -> {
                        val id = def.target.ifBlank { input.fields["preset"].orEmpty() }
                        if (graph.presets.list(graph.config.get()).items.none { it.id == id }) {
                            call.respond(HttpStatusCode.NotFound, ApiError("unknown_preset")); return@post
                        }
                        withContext(Dispatchers.IO) { graph.presets.switchTo(id) }
                    }
                    "privacy" -> when (def.target) {
                        "on" -> graph.privacy.set(true)
                        "off" -> graph.privacy.set(false)
                        else -> graph.privacy.toggle()
                    }
                }
                call.respond(LoginResponse(ok = true))
            }

            /** 自作カードの共有（書き出し）。下書きのまま渡し、秘密を除いた JSON の文を返す。 */
            post("/api/widgets/export") {
                if (!guardWrite(call)) return@post
                val body = call.receive<app.dashboard.data.WidgetExportRequest>()
                call.respond(app.dashboard.data.WidgetShare.export(body.def))
            }

            /** 自作カードの共有（取り込み）。設定にはまだ入れず、直した設定を返す（画面が下書きに入れ、「全て保存」で保存する）。 */
            post("/api/widgets/import") {
                if (!guardWrite(call)) return@post
                val body = call.receive<app.dashboard.data.WidgetImportRequest>()
                if (body.id !in WIDGET_IDS) { call.respond(HttpStatusCode.NotFound, ApiError("unknown_widget")); return@post }
                try {
                    call.respond(app.dashboard.data.WidgetImportResult(app.dashboard.data.WidgetShare.import(body.text, body.id)))
                } catch (e: app.dashboard.data.WidgetShare.ShareException) {
                    call.respond(HttpStatusCode.BadRequest, ApiError("bad_share", e.message))
                }
            }

            /**
             * 自作カードへ値を送る（`/api/widgets/w1` など）。[NotifyGate] と同じく `Authorization: Bearer <トークン>` で確かめる（CSRF は見ない）。
             * 本文は JSON（`{"value": 23.4}`・`{"text": "…"}`・`{"items": [...]}`、カードに値の場所があればその場所）か、ただの数・文字。
             */
            post("/api/widgets/{id}") {
                val c = graph.config.get().widgets
                when (val r = widgetGate.check(remoteAddress(call), call.request.headers["Authorization"], c.pushEnabled, c.pushToken)) {
                    NotifyGate.Result.Ok -> Unit
                    NotifyGate.Result.Disabled -> { call.respond(HttpStatusCode.NotFound, ApiError("disabled")); return@post }
                    NotifyGate.Result.BadToken -> { call.respond(HttpStatusCode.Unauthorized, ApiError("bad_token")); return@post }
                    is NotifyGate.Result.Locked -> {
                        call.response.headers.append("Retry-After", r.retryAfterSeconds.toString())
                        call.respond(HttpStatusCode.TooManyRequests, ApiError("locked")); return@post
                    }
                    NotifyGate.Result.TooMany -> { call.respond(HttpStatusCode.TooManyRequests, ApiError("too_many")); return@post }
                }
                val id = call.parameters["id"].orEmpty()
                if (id !in WIDGET_IDS) { call.respond(HttpStatusCode.NotFound, ApiError("unknown_widget")); return@post }
                if (c.def(id).source != "push") {
                    call.respond(HttpStatusCode.Conflict, ApiError("not_push", L("このカードは「外から送る」になっていません", "This card isn't set to \"Pushed from outside\"")))
                    return@post
                }
                val raw = call.receiveText()
                if (raw.length > MAX_WIDGET_BODY) { call.respond(HttpStatusCode.PayloadTooLarge, ApiError("too_large")); return@post }
                when (val pushed = graph.widgets.push(id, raw)) {
                    is WidgetPush.Value -> call.respond(LoginResponse(ok = true))
                    is WidgetPush.Bad -> call.respond(HttpStatusCode.BadRequest, ApiError("bad_value", pushed.reason))
                }
            }

            /** 取得先ごとの状況と、読めずに退避した config.json の一覧。 */
            get("/api/status") {
                if (!authorized(call)) { unauthorized(call); return@get }
                call.respond(graph.health())
            }

            /** 設定の書き出し（トークン・PIN のハッシュを含む config.json そのもの）。 */
            get("/api/backup") {
                if (!authorized(call)) { unauthorized(call); return@get }
                val day = java.time.LocalDate.now().toString().replace("-", "")
                call.response.headers.append("Content-Disposition", "attachment; filename=\"dashboard-config-$day.json\"")
                call.response.headers.append("Cache-Control", "no-store")
                call.respondText(graph.config.export(), ContentType.Application.Json)
            }

            /** 書き出した設定で置き換える。本文は書き出した .json そのもの。 */
            post("/api/restore") {
                if (!guardWrite(call)) return@post
                val declared = call.request.contentLength()
                if (declared != null && declared > MAX_BACKUP_BYTES) {
                    call.respond(HttpStatusCode.PayloadTooLarge, ApiError("too_large")); return@post
                }
                val text = call.receiveText()
                if (text.length > MAX_BACKUP_BYTES) {
                    call.respond(HttpStatusCode.PayloadTooLarge, ApiError("too_large")); return@post
                }
                call.respond(graph.settings.restore(text).toPublic())
            }

            /** いまの設定を端末の中に控える。 */
            post("/api/backups") {
                if (!guardWrite(call)) return@post
                call.respond(graph.settings.backupNow())
            }

            /** 端末の中の控え（?name=config-…json）から戻す。戻す前にいまの設定も控える。 */
            post("/api/restore/backup") {
                if (!guardWrite(call)) return@post
                val name = call.request.queryParameters["name"].orEmpty()
                call.respond(graph.settings.restoreBackup(name).toPublic())
            }

            /** 読めずに退避した config.json（?name=config.json.bad-…）から戻す。 */
            post("/api/restore/quarantined") {
                if (!guardWrite(call)) return@post
                val name = call.request.queryParameters["name"].orEmpty()
                call.respond(graph.settings.restoreQuarantined(name).toPublic())
            }

            /**
             * カードの表示を切り替える前の確認と、「カードの配置」に出す並び。判定はアプリの設定画面・saveAll と同じ CardLayout で行う。
             * 収まるなら、合わせ直した配置（[LayoutCheckResponse.layout]）を設定画面がそのまま下書きにする。
             */
            post("/api/layout/check") {
                if (!guardWrite(call)) return@post
                val body = call.receive<LayoutCheckRequest>()
                val area = CardLayout.area(graph.context)
                val adjusted = CardLayout.adjust(body.before, body.after, area)
                val display = if (adjusted.message == null) adjusted.display else body.before
                call.respond(
                    LayoutCheckResponse(
                        ok = adjusted.message == null,
                        message = adjusted.message,
                        layout = display.cardLayout,
                        rows = CardLayout.toSlots(CardLayout.editorRows(display, area)),
                        layoutPortrait = display.cardLayoutPortrait,
                        rowsPortrait = CardLayout.toSlots(CardLayout.editorRowsPortrait(display)),
                        autoMessage = CardLayout.autoMessage(display, area),
                    ),
                )
            }

            /** 背景画像。本文は画像ファイルそのもの（縮小と向きの補正はここで行う）。 */
            post("/api/wallpaper") {
                if (!guardWrite(call)) return@post
                val declared = call.request.contentLength()
                if (declared != null && declared > WallpaperStore.MAX_UPLOAD_BYTES) {
                    call.respond(HttpStatusCode.PayloadTooLarge, ApiError("too_large", L("画像が大きすぎます（25 MB まで）", "The image is too large (up to 25 MB)")))
                    return@post
                }
                val bytes = call.receive<ByteArray>()
                if (bytes.size > WallpaperStore.MAX_UPLOAD_BYTES) {
                    call.respond(HttpStatusCode.PayloadTooLarge, ApiError("too_large", L("画像が大きすぎます（25 MB まで）", "The image is too large (up to 25 MB)")))
                    return@post
                }
                call.respond(graph.settings.setWallpaper { bytes.inputStream() }.toPublic())
            }

            /** いまの背景画像（設定の「テーマ」のプレビュー）。無ければ 404。 */
            get("/api/wallpaper") {
                if (!authorized(call)) { unauthorized(call); return@get }
                val bytes = graph.wallpaper.bytes()
                if (bytes == null) call.respond(HttpStatusCode.NotFound, ApiError("no_wallpaper", L("背景画像はありません", "No background image")))
                else call.respondBytes(bytes, ContentType.Image.JPEG)
            }

            post("/api/wallpaper/clear") {
                if (!guardWrite(call)) return@post
                call.respond(graph.settings.clearWallpaper().toPublic())
            }

            /** 運行情報の路線の一覧（設定画面で表示する路線を選ぶ）。 */
            get("/api/train/railways") {
                if (!authorized(call)) { unauthorized(call); return@get }
                call.respond(graph.train.railwayChoices())
            }

            post("/api/train/railways/reload") {
                if (!guardWrite(call)) return@post
                runCatching { graph.train.reloadCatalog() }.onFailure {
                    call.respond(HttpStatusCode.BadRequest, ApiError("train_catalog", it.message)); return@post
                }
                call.respond(graph.train.railwayChoices())
            }

            post("/api/lan") {
                if (!guardWrite(call)) return@post
                val body = call.receive<LanRequest>()
                body.pin?.let(graph.settings::setPin)
                body.enabled?.let(graph.settings::setLanEnabled)
                call.respond(graph.config.get().toPublic())
            }

            get("/api/device") {
                if (!authorized(call)) { unauthorized(call); return@get }
                call.respond(deviceInfo())
            }

            post("/api/device") {
                if (!guardWrite(call)) return@post
                call.receive<DeviceRequest>().launcherHomeEnabled?.let(graph.settings::setLauncherEnabled)
                call.respond(deviceInfo())
            }

            /*
             * Spotify の認可。折り返し先を 127.0.0.1 の自分自身にしているので、端末の外に認可コードが出ない。
             * 開始は GET の画面遷移なので Origin が付かず、実質 loopback（タブレット自身と USB の PC）からだけ通る。
             */
            get("/api/spotify/start") {
                if (!guardWrite(call)) return@get
                val url = graph.spotify.authorizeUrl(SPOTIFY_REDIRECT_URI)
                if (url == null) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiError("client_id_missing", L("Client ID を保存してから連携してください", "Save a Client ID before connecting")),
                    )
                    return@get
                }
                call.respondRedirect(url)
            }

            get("/api/spotify/callback") {
                val error = call.request.queryParameters["error"]
                val code = call.request.queryParameters["code"]
                val (title, detail) = when {
                    error != null -> L("連携できませんでした", "Couldn't connect") to error
                    code.isNullOrBlank() -> L("連携できませんでした", "Couldn't connect") to L("認可コードがありません", "No authorization code")
                    else -> {
                        val result = graph.spotify.exchangeCode(code, SPOTIFY_REDIRECT_URI)
                        if (result.isSuccess) {
                            runCatching { graph.spotify.refreshNow() }
                            L("Spotify と連携しました", "Connected to Spotify") to L("この画面は閉じて構いません。", "You can close this page.")
                        } else {
                            L("連携できませんでした", "Couldn't connect") to (result.exceptionOrNull()?.message ?: L("不明なエラー", "Unknown error"))
                        }
                    }
                }
                call.respondText(resultHtml(title, detail), ContentType.Text.Html)
            }

            post("/api/spotify/disconnect") {
                if (!guardWrite(call)) return@post
                graph.spotify.disconnect()
                call.respond(graph.config.get().toPublic())
            }

            post("/api/refresh") {
                if (!guardWrite(call)) return@post
                graph.settings.refreshAll()
                call.respond(graph.snapshot())
            }

            get("/api/geocode") {
                if (!authorized(call)) { unauthorized(call); return@get }
                val query = call.request.queryParameters["q"]?.trim().orEmpty()
                if (query.isEmpty()) {
                    call.respond(HttpStatusCode.BadRequest, ApiError("missing_query")); return@get
                }
                call.respond(graph.weather.geocode(query))
            }

            /** 設定画面の「試聴」。音はタブレットから出る。 */
            post("/api/sound/preview") {
                if (!guardWrite(call)) return@post
                val tone = call.request.queryParameters["tone"].orEmpty()
                if (!Tones.isKnown(tone)) {
                    call.respond(HttpStatusCode.BadRequest, ApiError("unknown_tone")); return@post
                }
                val volume = call.request.queryParameters["volume"]?.toDoubleOrNull()?.coerceIn(0.0, 1.0)
                if (volume == null) graph.notices.play(tone, tone) else graph.notices.play(tone, tone, volume = volume)
                call.respond(LoginResponse(ok = true))
            }
        }
    }

    // ------------------------------------------------------------- helpers

    /** XForwardedHeaders は入れていないので、ここは実ソケットのアドレス（偽装できない）。 */
    private fun remoteAddress(call: ApplicationCall): String = call.request.origin.remoteAddress

    private fun authorized(call: ApplicationCall): Boolean =
        auth.isAuthorized(remoteAddress(call), call.request.cookies[Auth.SESSION_COOKIE])

    private fun remoteState(): RemoteState {
        val presets = graph.presets.list()
        val t = graph.remoteTimer.value
        return RemoteState(
            presets = presets.items.map { RemotePreset(it.id, it.name) },
            active = presets.active,
            timer = RemoteTimerView(t.mode, if (t.mode == "running") ((t.endAt - System.currentTimeMillis()) / 1000).coerceAtLeast(0) else 0),
            privacy = graph.privacy.on.value,
            screenReady = graph.remoteCommands.subscriptionCount.value > 0,
        )
    }

    private suspend fun unauthorized(call: ApplicationCall) =
        call.respond(HttpStatusCode.Unauthorized, ApiError("unauthorized"))

    private suspend fun guardWrite(call: ApplicationCall): Boolean {
        if (!csrfOk(call)) {
            call.respond(HttpStatusCode.Forbidden, ApiError("bad_origin")); return false
        }
        if (!authorized(call)) { unauthorized(call); return false }
        return true
    }

    /**
     * CSRF 対策。ブラウザは GET/HEAD 以外で必ず Origin を送るので、あれば Host と一致を求める。
     * Origin が無いのは curl 等の非ブラウザなので、loopback からだけ許す。
     */
    private fun csrfOk(call: ApplicationCall): Boolean {
        val origin = call.request.headers["Origin"] ?: return auth.isLoopback(remoteAddress(call))
        val host = call.request.headers["Host"] ?: return false
        return origin == "http://$host" || origin == "https://$host"
    }

    private fun deviceInfo() = DeviceInfo(
        launcherHomeEnabled = graph.launcher.isEnabled(),
        boundHost = boundHost,
        port = PORT,
        activeSessions = auth.activeSessionCount(),
        pinSet = auth.hasPin(),
        lanUrl = graph.settings.lanSettingsUrl(),
    )

    private fun resultHtml(title: String, detail: String): String = """
        <!doctype html><html lang="${Lang.current}"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>${L("Spotify 連携", "Spotify")}</title></head>
        <body style="background:#0A0C10;color:#E8EEF5;font-family:system-ui,sans-serif;
        display:flex;align-items:center;justify-content:center;height:100vh;margin:0">
        <div style="text-align:center;padding:24px">
        <p style="font-size:20px;margin:0 0 8px">${escapeHtml(title)}</p>
        <p style="color:#93A1B1;font-size:14px;margin:0">${escapeHtml(detail)}</p>
        </div></body></html>
    """.trimIndent()

    private fun escapeHtml(value: String): String = value
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private suspend fun serveAsset(call: ApplicationCall, path: String, status: HttpStatusCode = HttpStatusCode.OK) {
        val bytes = runCatching { graph.context.assets.open(path).use { it.readBytes() } }.getOrNull()
        if (bytes == null) {
            call.respond(HttpStatusCode.NotFound, ApiError("not_found", path))
            return
        }
        // HTML の画面は、いまの表示の言語を <html lang> に入れて返す（i18n.js がそれを見て英語に置き換える）
        if (path.endsWith(".html")) {
            val html = String(bytes, Charsets.UTF_8).replaceFirst("<html lang=\"ja\">", "<html lang=\"${Lang.current}\">")
            call.respondText(html, ContentType.Text.Html.withCharset(Charsets.UTF_8), status)
            return
        }
        call.respondBytes(bytes, contentTypeFor(path), status)
    }

    private fun contentTypeFor(path: String): ContentType = when (path.substringAfterLast('.', "")) {
        "html" -> ContentType.Text.Html
        "css" -> ContentType.Text.CSS
        "js" -> ContentType.Application.JavaScript
        "json" -> ContentType.Application.Json
        "svg" -> ContentType.Image.SVG
        "png" -> ContentType.Image.PNG
        else -> ContentType.Application.OctetStream
    }

    @Serializable
    private data class LoginRequest(val pin: String)

    @Serializable
    private data class LoginResponse(
        val ok: Boolean,
        val message: String? = null,
        val remaining: Int? = null,
        val retryAfterSeconds: Long? = null,
    )

    @Serializable
    private data class LayoutCheckRequest(val before: DisplayConfig, val after: DisplayConfig)

    @Serializable
    private data class LayoutCheckResponse(
        val ok: Boolean,
        val message: String? = null,
        /** 保存する配置（空なら自動）。 */
        val layout: List<List<CardSlot>> = emptyList(),
        /** 「カードの配置」に出す横向きの並び（自動のときも幅つき）。 */
        val rows: List<List<CardSlot>> = emptyList(),
        /** 縦向きの保存する配置（空なら自動）と、「カードの配置」の縦向きに出す並び。 */
        val layoutPortrait: List<List<CardSlot>> = emptyList(),
        val rowsPortrait: List<List<CardSlot>> = emptyList(),
        /** 配置を自動へ戻せないときの理由。 */
        val autoMessage: String? = null,
    )

    @Serializable
    private data class LanRequest(val enabled: Boolean? = null, val pin: String? = null)

    @Serializable
    private data class DeviceInfo(
        val launcherHomeEnabled: Boolean,
        val boundHost: String,
        val port: Int,
        val activeSessions: Int,
        val pinSet: Boolean,
        val lanUrl: String? = null,
    )

    @Serializable
    private data class DeviceRequest(val launcherHomeEnabled: Boolean? = null)

    companion object {
        const val PORT = 8080
        /** Spotify は平文 HTTP の折り返しを 127.0.0.1 にしか認めない。USB の PC からも同じ URL で成立する。 */
        /** 設定の書き出しの大きさの上限（ふつうは数十 KB。プリセットを 10 個持っても 1 MB に届かない）。 */
        private const val MAX_BACKUP_BYTES = 2 * 1024 * 1024
        /** 自作カードへ送る本文の大きさの上限（Home Assistant の状態 1 つは数 KB）。 */
        private const val MAX_WIDGET_BODY = 64 * 1024
        /** 自作カードへ送る口の間隔。4 枚に続けて送れるよう、通知の口（1 秒）より短い。 */
        private const val WIDGET_MIN_INTERVAL_MS = 50L
        const val SPOTIFY_REDIRECT_URI = "http://127.0.0.1:$PORT/api/spotify/callback"
        private const val TAG = "DashboardServer"
        private const val LOOPBACK = "127.0.0.1"
        private const val ANY = "0.0.0.0"

        private val apiJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
