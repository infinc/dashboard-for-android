package app.dashboard.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WidgetShareTest {
    private val def = WidgetDef(
        id = "w2", title = "居間の温度", source = "http", style = "gauge",
        url = "https://example.com/api/temp?key=SECRET&lat=35.1",
        headerName = "Authorization", headerValue = "Bearer TOPSECRET",
        path = "attributes.temp", unit = "℃", decimals = 1, scale = 0.1, min = 10.0, max = 40.0,
        warnAt = 28.0, alertAt = 32.0, notify = true, tone = "chime", intervalMin = 10,
        targets = listOf(WidgetTarget("自宅", "http://192.168.0.5/")),
    )

    @Test
    fun `秘密は書き出されない`() {
        val out = WidgetShare.export(def)
        assertFalse(out.text.contains("SECRET"))
        assertFalse(out.text.contains("TOPSECRET"))
        assertFalse(out.text.contains("Authorization"))
        assertFalse(out.text.contains("192.168"))
        assertFalse(out.text.contains("lat="))
        assertTrue(out.urlTrimmed)
        assertTrue(out.text.contains("https://example.com/api/temp"))
    }

    @Test
    fun `往復で同じ作り方になる（ヘッダー・音・監視先は除く）`() {
        val back = WidgetShare.import(WidgetShare.export(def).text, "w3")
        assertEquals("w3", back.id)
        val expected = WidgetSanitize.def(
            def.copy(
                id = "w3", url = "https://example.com/api/temp",
                headerName = "", headerValue = null, notify = false, tone = "", targets = emptyList(),
            ),
        )
        assertEquals(expected, back)
    }

    private fun failure(text: String): String? = try { WidgetShare.import(text, "w1"); null } catch (e: WidgetShare.ShareException) { e.message }

    @Test
    fun `壊れた・別の物・大きすぎる入力は断る`() {
        assertTrue(failure("") != null)
        assertTrue(failure("これは JSON ではない") != null)
        assertTrue(failure("[1,2,3]") != null)
        assertTrue(failure("""{"format":"other","version":1}""") != null)
        assertTrue(failure("""{"format":"dashboard-widget"}""") != null)
        assertTrue(failure("{" + "\"a\":1,".repeat(3000) + "}") != null)
    }

    @Test
    fun `新しすぎる版・中継・監視・URL の形は断る`() {
        assertTrue(failure("""{"format":"dashboard-widget","version":99}""") != null)
        assertTrue(failure("""{"format":"dashboard-widget","version":1,"source":"relay"}""") != null)
        assertTrue(failure("""{"format":"dashboard-widget","version":1,"source":"monitor"}""") != null)
        assertTrue(failure("""{"format":"dashboard-widget","version":1,"url":"javascript:alert(1)"}""") != null)
        assertTrue(failure("""{"format":"dashboard-widget","version":1,"url":"file:///etc/passwd"}""") != null)
    }

    @Test
    fun `未知の項目は無視し、値は直して取り込む`() {
        val d = WidgetShare.import(
            """{"format":"dashboard-widget","version":1,"title":"${"あ".repeat(100)}","style":"nonsense","min":5,"max":1,"headerValue":"X","pushToken":"Y","extra":{"a":1},"decimals":99,"intervalMin":7}""",
            "w1",
        )
        assertEquals(30, d.title.length)
        assertEquals("number", d.style)
        assertTrue(d.max > d.min)
        assertEquals(6, d.decimals)
        assertEquals(null, d.headerValue)
        assertTrue(d.intervalMin in WIDGET_INTERVALS)
    }

    @Test
    fun `空の URL でも取り込める`() {
        val d = WidgetShare.import("""{"format":"dashboard-widget","version":1,"source":"push"}""", "w4")
        assertEquals("push", d.source)
        assertEquals("", d.url)
        if (d.id != "w4") fail()
    }
}
