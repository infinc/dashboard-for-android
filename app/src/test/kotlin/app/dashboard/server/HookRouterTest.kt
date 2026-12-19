package app.dashboard.server

import app.dashboard.data.HookDef
import app.dashboard.data.HookPatchItem
import app.dashboard.data.HookSanitize
import app.dashboard.data.HooksConfig
import app.dashboard.data.HooksPatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HookRouterTest {
    @Test
    fun `IFTTT 形式の JSON から項目を読む`() {
        val i = HookRouter.parse("application/json", """{"value1":"玄関","value2":"開きました","value3":3,"nested":{"a":1},"list":[1]}""")
        assertEquals("玄関", i.fields["value1"])
        assertEquals("3", i.fields["value3"])
        assertNull(i.fields["nested"])
        assertNull(i.fields["list"])
    }

    @Test
    fun `JSON でない本文は body に入る`() {
        val i = HookRouter.parse("text/plain", "  ただの文字  ")
        assertEquals("ただの文字", i.fields["body"])
        assertEquals("ただの文字", HookRouter.notifyText("", i))
    }

    @Test
    fun `壊れた JSON でも落ちない`() {
        val i = HookRouter.parse("application/json", "{broken")
        assertEquals("{broken", i.fields["body"])
    }

    @Test
    fun `テンプレートを差し込む`() {
        val f = mapOf("value1" to "玄関", "value2" to "開")
        assertEquals("玄関: 開", HookRouter.expand("{value1}: {value2}", f))
        assertEquals("a  b", HookRouter.expand("a {nothing} b", f))
        // 閉じていない・空・変な名前はそのまま
        assertEquals("{value1", HookRouter.expand("{value1", f))
        assertEquals("{}", HookRouter.expand("{}", f))
        assertEquals("{a b}", HookRouter.expand("{a b}", f))
        assertEquals("{ x }", HookRouter.expand("{ x }", f))
    }

    @Test
    fun `文は上限で切る`() {
        assertEquals(NotifyGate.MAX_TEXT, HookRouter.expand("x".repeat(1000), emptyMap()).length)
        val big = mapOf("a" to "y".repeat(1000))
        assertEquals(NotifyGate.MAX_TEXT, HookRouter.expand("{a}", big).length)
    }

    @Test
    fun `通知の文は text message value1 body の順`() {
        assertEquals("T", HookRouter.notifyText("", HookRouter.parse("application/json", """{"message":"M","text":"T"}""")))
        assertEquals("M", HookRouter.notifyText("", HookRouter.parse("application/json", """{"message":"M","value1":"V"}""")))
        assertEquals("", HookRouter.notifyText("", HookRouter.parse("application/json", """{"other":"O"}""").let { HookRouter.Input("", it.fields - "body") }))
    }

    @Test
    fun `見出しは設定、受けた title、なしの順`() {
        val i = HookRouter.parse("application/json", """{"title":"受けた"}""")
        assertEquals("設定", HookRouter.notifyTitle("設定", i))
        assertEquals("受けた", HookRouter.notifyTitle("", i))
        assertNull(HookRouter.notifyTitle("", HookRouter.parse("text/plain", "x")))
    }

    @Test
    fun `トークンはヘッダー優先、無ければクエリ`() {
        assertEquals("Bearer H", HookRouter.authHeader("Bearer H", "Q"))
        assertEquals("Bearer Q", HookRouter.authHeader(null, "Q"))
        assertEquals("Bearer Q", HookRouter.authHeader("", "Q"))
        assertNull(HookRouter.authHeader(null, null))
        assertNull(HookRouter.authHeader(null, ""))
    }

    @Test
    fun `口の名前は英小文字・数字・ハイフンだけ`() {
        assertTrue(HookSanitize.isValidName("door-1"))
        assertTrue(!HookSanitize.isValidName("Door"))
        assertTrue(!HookSanitize.isValidName("a/b"))
        assertTrue(!HookSanitize.isValidName("-a"))
        assertTrue(!HookSanitize.isValidName(""))
        assertTrue(!HookSanitize.isValidName("a".repeat(33)))
    }

    @Test
    fun `設定は整えられる`() {
        val c = HookSanitize.config(
            HooksConfig(
                items = listOf(
                    HookDef("Door", "t1", "notify"),
                    HookDef("bad name", "t2"),
                    HookDef("door", "t3", "weird", "x"),
                    HookDef("temp", "t4", "widget", "zzz"),
                    HookDef("p", "t5", "privacy", "maybe"),
                ) + (1..20).map { HookDef("h$it", "t") },
            ),
        )
        assertEquals("door", c.items[0].name)
        assertEquals("notify", c.items[0].action)
        assertEquals("w1", c.items.first { it.name == "temp" }.target)
        assertEquals("toggle", c.items.first { it.name == "p" }.target)
        assertTrue(c.items.none { it.name == "bad name" })
        assertEquals(c.items.map { it.name }.distinct(), c.items.map { it.name })
        assertEquals(8, c.items.size)
    }

    @Test
    fun `更新ではトークンを名前で引き継ぎ、新しい口には作る`() {
        var n = 0
        val make = { "new${++n}" }
        val cur = HooksConfig(items = listOf(HookDef("a", "keep")))
        val next = HookSanitize.patch(
            cur,
            HooksPatch(items = listOf(HookPatchItem("a", template = "{value1}"), HookPatchItem("b"), HookPatchItem("a2", regenerate = true))),
            make,
        )
        assertEquals("keep", next.items[0].token)
        assertEquals("{value1}", next.items[0].template)
        assertEquals("new1", next.items[1].token)
        assertEquals("new2", next.items[2].token)
        val again = HookSanitize.patch(next, HooksPatch(items = listOf(HookPatchItem("a", regenerate = true))), make)
        assertNotEquals("keep", again.items[0].token)
        // 操作の許可は items だけ送っても変わらない
        assertEquals(false, again.allowControl)
        assertEquals(true, HookSanitize.patch(again, HooksPatch(allowControl = true), make).allowControl)
    }
}
