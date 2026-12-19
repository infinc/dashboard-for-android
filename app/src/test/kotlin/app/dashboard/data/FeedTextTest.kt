package app.dashboard.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedTextTest {
    @Test
    fun `タグと実体参照を落として空白をまとめる`() {
        assertEquals("一行目 二行目 AT&T", FeedText.clean("<p>一行目</p><p>二行目&nbsp;AT&amp;T</p>"))
        assertEquals("a b", FeedText.clean("a<br/>b"))
        assertEquals("© 2026 — ok", FeedText.clean("&#169; 2026 &mdash; ok"))
        assertEquals("A", FeedText.clean("&#x41;"))
    }

    @Test
    fun `二重に包まれた HTML も落とす`() {
        assertEquals("本文", FeedText.clean("&lt;p&gt;本文&lt;/p&gt;"))
    }

    @Test
    fun `script と style の中身は捨てる`() {
        assertEquals("見える", FeedText.clean("<style>.a{color:red}</style><script>alert(1)</script>見える"))
    }

    @Test
    fun `波括弧と角括弧を含む文でも落ちない`() {
        assertEquals("a {b} [c] ] }", FeedText.clean("a {b} [c] ] }"))
    }

    @Test
    fun `長いものは切って省略記号`() {
        val out = FeedText.clean("あ".repeat(500))!!
        assertEquals(FeedText.MAX, out.length)
        assertTrue(out.endsWith("…"))
    }

    @Test
    fun `空や変な実体参照`() {
        assertNull(FeedText.clean(null))
        assertNull(FeedText.clean("  <p> </p> "))
        assertEquals("&unknownx; ok", FeedText.clean("&unknownx; ok"))
        assertEquals("&#0; &#1114112; ok", FeedText.clean("&#0; &#1114112; ok"))
    }

    @Test
    fun `リンクは http と https だけ`() {
        assertEquals("https://example.com/a", FeedText.safeLink(" https://example.com/a "))
        assertEquals("http://example.com", FeedText.safeLink("http://example.com"))
        assertNull(FeedText.safeLink("javascript:alert(1)"))
        assertNull(FeedText.safeLink("file:///etc/passwd"))
        assertNull(FeedText.safeLink(null))
        assertNull(FeedText.safeLink("https://x/" + "a".repeat(3000)))
    }
}
