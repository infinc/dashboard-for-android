package app.dashboard.data

import app.dashboard.i18n.L
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.net.URI
import kotlin.io.encoding.Base64

/**
 * ネットワークカメラ（静止画の URL を一定の間隔で取る）。映像は端末の外へ出さず、保存もしない（メモリの 1 コマだけ）。
 * `https://` は共有の Ktor、`http://` は LAN の機器だけ（[LanHttp]。LAN の外への平文は断る）。Basic 認証に対応。
 */
@Serializable
data class CameraDef(
    val id: String,
    val name: String = "",
    val url: String = "",
    val user: String = "",
    /** 書き込み専用（設定の画面にも返さない）。 */
    val password: String? = null,
    /** 取る間隔（秒）。[CAMERA_INTERVALS] のどれか。 */
    val intervalSec: Int = 5,
    /** 動きを見つけたら通知する。 */
    val motionAlert: Boolean = false,
)

@Serializable
data class CameraConfig(val items: List<CameraDef> = emptyList())

val CAMERA_INTERVALS = listOf(2, 5, 10, 30)
val CAMERA_IDS = listOf("c1", "c2", "c3", "c4")
const val MAX_CAMERAS = 4

/** 設定の画面に返す形（パスワードは持たない）。 */
@Serializable
data class CameraInfoItem(
    val id: String,
    val name: String,
    val url: String,
    val user: String,
    val passwordSet: Boolean,
    val intervalSec: Int,
    val motionAlert: Boolean,
)

@Serializable
data class CameraInfo(val items: List<CameraInfoItem>)

/** [password] は null か空なら、いまのものを残す。[clearPassword] で消す。 */
@Serializable
data class CameraPatchItem(
    val id: String = "",
    val name: String = "",
    val url: String = "",
    val user: String = "",
    val password: String? = null,
    val clearPassword: Boolean = false,
    val intervalSec: Int = 5,
    val motionAlert: Boolean = false,
)

@Serializable
data class CameraPatch(val items: List<CameraPatchItem>)

object CameraSanitize {
    /** URL を整える。`user:pass@` が入っていたら（user, password）に分ける。http(s) 以外・ホスト無しは null。 */
    fun splitUrl(raw: String): Triple<String, String, String>? {
        val text = raw.trim().take(500)
        if (text.isEmpty()) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) return null
        val info = uri.rawUserInfo
        if (info == null) return Triple(text, "", "")
        val user = info.substringBefore(':')
        val pass = if (info.contains(':')) info.substringAfter(':') else ""
        val clean = text.replaceFirst("//$info@", "//")
        return Triple(clean, java.net.URLDecoder.decode(user, "UTF-8"), java.net.URLDecoder.decode(pass, "UTF-8"))
    }

    fun def(d: CameraDef): CameraDef? {
        if (d.id !in CAMERA_IDS) return null
        val (url, u, p) = splitUrl(d.url) ?: return CameraDef(d.id, d.name.trim().take(24), "", "", null, d.intervalSec.snap(), d.motionAlert)
        return CameraDef(
            id = d.id,
            name = d.name.trim().take(24),
            url = url,
            user = (d.user.trim().ifEmpty { u }).take(80),
            password = (d.password?.takeIf { it.isNotEmpty() } ?: p.takeIf { it.isNotEmpty() })?.take(200),
            intervalSec = d.intervalSec.snap(),
            motionAlert = d.motionAlert,
        )
    }

    private fun Int.snap() = CAMERA_INTERVALS.minByOrNull { kotlin.math.abs(it - this) } ?: 5

    fun config(c: CameraConfig): CameraConfig = CameraConfig(c.items.mapNotNull(::def).distinctBy { it.id }.take(MAX_CAMERAS))

    fun info(c: CameraConfig) = CameraInfo(c.items.map { CameraInfoItem(it.id, it.name, it.url, it.user, !it.password.isNullOrEmpty(), it.intervalSec, it.motionAlert) })

    /** 一覧をそっくり入れ替える。同じ id のパスワードは、新しく入れなければ引き継ぐ。 */
    fun patch(current: CameraConfig, patch: CameraPatch): CameraConfig {
        val used = mutableSetOf<String>()
        val items = patch.items.take(MAX_CAMERAS).mapNotNull { p ->
            val id = p.id.takeIf { it in CAMERA_IDS && used.add(it) } ?: CAMERA_IDS.firstOrNull { used.add(it) } ?: return@mapNotNull null
            val before = current.items.firstOrNull { it.id == id }
            val password = when {
                p.clearPassword -> null
                !p.password.isNullOrEmpty() -> p.password
                else -> before?.password
            }
            def(CameraDef(id, p.name, p.url, p.user, password, p.intervalSec, p.motionAlert))
        }
        return config(CameraConfig(items))
    }
}

/** 動体検知。縮小した白黒のコマ（[WIDTH]×[HEIGHT]）を前のコマと比べる。 */
object MotionDetector {
    const val WIDTH = 64
    const val HEIGHT = 36
    private const val PIXEL_DELTA = 28
    private const val CHANGED_RATIO = 0.03

    /** 色（ARGB）の並びを白黒にする。 */
    fun luma(argb: IntArray): ByteArray = ByteArray(argb.size) { i ->
        val c = argb[i]
        (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114).div(1000).toByte()
    }

    /** 前のコマから大きく変わった画素の割合（0〜1）。大きさが違えば 0。 */
    fun changedRatio(prev: ByteArray, cur: ByteArray): Double {
        if (prev.size != cur.size || cur.isEmpty()) return 0.0
        var n = 0
        for (i in cur.indices) if (kotlin.math.abs((prev[i].toInt() and 0xFF) - (cur[i].toInt() and 0xFF)) > PIXEL_DELTA) n++
        return n.toDouble() / cur.size
    }

    fun isMotion(prev: ByteArray, cur: ByteArray): Boolean = changedRatio(prev, cur) >= CHANGED_RATIO
}

/**
 * 動きの判定の経過。誤検知（明るさの揺れ・一瞬の影）を減らすため、[NEED] コマ続けて動いたときだけ true を返し、
 * 一度知らせたら [COOLDOWN_MS] は黙る。
 */
class MotionTracker {
    private var prev: ByteArray? = null
    private var streak = 0
    private var mutedUntil = 0L

    fun feed(frame: ByteArray, now: Long): Boolean {
        val p = prev
        prev = frame
        if (p == null) return false
        streak = if (MotionDetector.isMotion(p, frame)) streak + 1 else 0
        if (streak >= NEED && now >= mutedUntil) {
            streak = 0
            mutedUntil = now + COOLDOWN_MS
            return true
        }
        return false
    }

    companion object {
        const val NEED = 3
        const val COOLDOWN_MS = 60_000L
    }
}

class CameraException(message: String) : Exception(message)

class CameraRepository(
    private val http: HttpClient,
    private val lan: (String, Map<String, String>) -> LanHttp.Response = { url, headers -> LanHttp.get(url, headers) },
) {
    /** JPEG の 1 コマ（バイト列）。`https://` は Ktor、LAN の `http://` は [LanHttp]。 */
    suspend fun fetch(def: CameraDef): ByteArray {
        val url = def.url
        val headers = buildMap {
            if (def.user.isNotEmpty() || !def.password.isNullOrEmpty()) {
                put("Authorization", "Basic " + Base64.encode("${def.user}:${def.password.orEmpty()}".toByteArray(Charsets.UTF_8)))
            }
        }
        val bytes = try {
            when (URI(url).scheme?.lowercase()) {
                "https" -> {
                    val res = http.get(url) {
                        header(HttpHeaders.UserAgent, "Dashboard (Android)")
                        headers.forEach { (k, v) -> header(k, v) }
                    }
                    val length = res.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                    if (length != null && length > MAX_BYTES) throw CameraException(L("画像が大きすぎます（4 MB まで）", "The image is too large (4 MB max)"))
                    check(res.status.value in 200..299) { "HTTP ${res.status.value}" }
                    res.readRawBytes()
                }
                "http" -> withContext(Dispatchers.IO) {
                    val r = lan(url, headers)
                    check(r.status in 200..299) { "HTTP ${r.status}" }
                    r.bytes
                }
                else -> throw CameraException(L("http:// か https:// の URL だけです", "Only http:// or https:// URLs"))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: CameraException) {
            throw e
        } catch (e: LanHttp.NotPrivate) {
            throw CameraException(L("LAN の外の機器へは、暗号化されていない http:// では接続しません（https:// を使ってください）", "Won't connect to a device outside the LAN over plain http:// (use https://)"))
        } catch (e: Exception) {
            val m = e.message.orEmpty()
            throw CameraException(
                when {
                    m.contains("401") || m.contains("403") -> L("認証に失敗しました（ユーザー名とパスワードを確認してください）", "Authentication failed (check the user name and password)")
                    m.startsWith("HTTP") -> L("カメラが応答しませんでした（$m）", "The camera did not respond ($m)")
                    else -> L("カメラに届きません", "Can't reach the camera")
                },
            )
        }
        if (bytes.size < 4 || !(bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) && !(bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte())) {
            throw CameraException(L("静止画（JPEG / PNG）ではありませんでした。スナップショットの URL か確認してください", "Not a still image (JPEG / PNG). Check that this is a snapshot URL"))
        }
        return bytes
    }

    private companion object {
        const val MAX_BYTES = 4L * 1024 * 1024
    }
}
