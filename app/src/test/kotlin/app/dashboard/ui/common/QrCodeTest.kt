package app.dashboard.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeTest {
    @Test
    fun `URL は正方形の行列になり、左上に位置検出の枠がある`() {
        val m = qrMatrix("http://192.168.0.10:8080/settings")
        assertNotNull(m)
        m!!
        assertEquals(m.size, m[0].size)
        // 位置検出パターン: 左上 7×7 の外周は黒、その内側の 1 マスは白、中央の 3×3 は黒
        for (i in 0..6) {
            assertTrue(m[0][i]); assertTrue(m[6][i]); assertTrue(m[i][0]); assertTrue(m[i][6])
        }
        assertTrue(!m[1][1] && !m[1][5] && m[3][3])
        // バージョン 1〜（21 マス以上、4 マスずつ増える）
        assertEquals(0, (m.size - 17) % 4)
    }

    @Test
    fun `入りきらない長さは null`() {
        assertNull(qrMatrix("x".repeat(5000)))
    }

    @Test
    fun `同じ文字列は同じ行列`() {
        val a = qrMatrix("http://a/remote")!!
        val b = qrMatrix("http://a/remote")!!
        assertTrue(a.indices.all { a[it].contentEquals(b[it]) })
    }
}
