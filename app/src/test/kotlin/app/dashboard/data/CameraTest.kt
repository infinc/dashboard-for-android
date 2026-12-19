package app.dashboard.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CameraTest {
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)

    @Test
    fun `URL に入れた認証は分ける`() {
        val (url, u, p) = CameraSanitize.splitUrl("http://admin:p%40ss@192.168.1.5/snap.jpg")!!
        assertEquals("http://192.168.1.5/snap.jpg", url)
        assertEquals("admin", u)
        assertEquals("p@ss", p)
        assertNull(CameraSanitize.splitUrl("ftp://host/x"))
        assertNull(CameraSanitize.splitUrl("not a url"))
        assertNull(CameraSanitize.splitUrl(""))
    }

    @Test
    fun `一覧の入れ替えでパスワードを引き継ぎ、読み出しには出さない`() {
        val before = CameraConfig(listOf(CameraDef("c1", "玄関", "http://192.168.1.5/a.jpg", "u", "secret", 5)))
        val patched = CameraSanitize.patch(before, CameraPatch(listOf(CameraPatchItem(id = "c1", name = "玄関2", url = "http://192.168.1.5/a.jpg", user = "u", intervalSec = 10))))
        assertEquals("secret", patched.items.single().password)
        assertEquals(10, patched.items.single().intervalSec)
        val info = CameraSanitize.info(patched)
        assertTrue(info.items.single().passwordSet)
        assertFalse(Http.json.encodeToString(CameraInfo.serializer(), info).contains("secret"))
        val cleared = CameraSanitize.patch(patched, CameraPatch(listOf(CameraPatchItem(id = "c1", url = "http://192.168.1.5/a.jpg", clearPassword = true))))
        assertNull(cleared.items.single().password)
    }

    @Test
    fun `台数は 4 台まで・間隔は選択肢へ・ID は重ならない`() {
        val items = (1..6).map { CameraPatchItem(url = "https://cam$it.example.com/a.jpg", intervalSec = 7) }
        val c = CameraSanitize.patch(CameraConfig(), CameraPatch(items))
        assertEquals(listOf("c1", "c2", "c3", "c4"), c.items.map { it.id })
        assertTrue(c.items.all { it.intervalSec in CAMERA_INTERVALS })
    }

    @Test
    fun `動体検知は 3 コマ続けたときだけ知らせ、続けては知らせない`() {
        val still = ByteArray(MotionDetector.WIDTH * MotionDetector.HEIGHT) { 100 }
        val a = ByteArray(still.size) { 0 }
        val b = ByteArray(still.size) { 200.toByte() }
        val t = MotionTracker()
        assertFalse(t.feed(still, 0))
        assertFalse(t.feed(still, 1_000))
        // 大きく変わるコマを 3 つ続ける
        assertFalse(t.feed(a, 2_000))
        assertFalse(t.feed(b, 3_000))
        assertTrue(t.feed(a, 4_000))
        // 知らせた直後は黙る
        assertFalse(t.feed(b, 5_000))
        assertFalse(t.feed(a, 6_000))
        assertFalse(t.feed(b, 7_000))
    }

    @Test
    fun `小さな変化は動きとしない`() {
        val a = ByteArray(MotionDetector.WIDTH * MotionDetector.HEIGHT) { 100 }
        val b = a.copyOf().also { for (i in 0 until 10) it[i] = 255.toByte() }
        assertFalse(MotionDetector.isMotion(a, b))
        assertEquals(0.0, MotionDetector.changedRatio(a, ByteArray(3)), 0.0)
    }

    private fun repo(status: HttpStatusCode = HttpStatusCode.OK, body: ByteArray = jpeg, seen: MutableList<String> = mutableListOf()): CameraRepository {
        val client = HttpClient(MockEngine) {
            engine { addHandler { req -> seen += req.headers[HttpHeaders.Authorization].orEmpty(); respond(body, status, headersOf(HttpHeaders.ContentType, "image/jpeg")) } }
        }
        return CameraRepository(client) { _, headers -> seen += headers["Authorization"].orEmpty(); LanHttp.Response(status.value, emptyMap(), "", body) }
    }

    @Test
    fun `https は Basic 認証つきで取り、LAN の http は LanHttp で取る`() = runBlocking {
        val seen = mutableListOf<String>()
        val r = repo(seen = seen)
        assertEquals(jpeg.size, r.fetch(CameraDef("c1", url = "https://cam.example.com/a.jpg", user = "u", password = "p")).size)
        assertEquals(jpeg.size, r.fetch(CameraDef("c1", url = "http://192.168.1.5/a.jpg", user = "u", password = "p")).size)
        // "u:p" の Base64
        assertEquals(listOf("Basic dTpw", "Basic dTpw"), seen)
    }

    @Test
    fun `画像でない応答・認証エラー・LAN の外の http は断る`() = runBlocking {
        fun fails(r: CameraRepository, def: CameraDef) = try { runBlocking { r.fetch(def) }; fail("例外になるはず") } catch (_: CameraException) {}
        fails(repo(body = "<html>".toByteArray()), CameraDef("c1", url = "https://cam.example.com/a.jpg"))
        fails(repo(status = HttpStatusCode.Unauthorized), CameraDef("c1", url = "https://cam.example.com/a.jpg"))
        val outside = CameraRepository(HttpClient(MockEngine) { engine { addHandler { respond("", HttpStatusCode.OK) } } }) { _, _ -> throw LanHttp.NotPrivate("8.8.8.8") }
        fails(outside, CameraDef("c1", url = "http://8.8.8.8/a.jpg"))
    }
}
