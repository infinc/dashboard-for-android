package app.dashboard.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class KmoniScanTest {
    private fun argb(r: Int, g: Int, b: Int, a: Int = 255) = (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun `projection matches known capes`() {
        // 宗谷岬（北端）、犬吠埼、野付崎の東（根室半島の先）
        val soya = KmoniScan.pixelOf(45.52, 141.94)!!
        assertEquals(270.0, soya.first, 0.5); assertEquals(17.0, soya.second, 0.5)
        val inubo = KmoniScan.pixelOf(35.71, 140.87)!!
        assertEquals(248.0, inubo.first, 2.0); assertEquals(258.0, inubo.second, 2.0)
        val shiono = KmoniScan.pixelOf(33.43, 135.76)!!
        assertEquals(145.0, shiono.first, 3.0); assertEquals(313.0, shiono.second, 3.0)
        // 日本の外（ロンドン）は範囲外
        assertNull(KmoniScan.pixelOf(51.5, -0.1))
        assertNotNull(KmoniScan.pixelOf(35.68, 139.69))
    }

    @Test
    fun `colors map to levels`() {
        assertEquals(0, KmoniScan.levelOf(argb(0, 0, 205)))          // 青
        assertEquals(0, KmoniScan.levelOf(argb(255, 255, 0, a = 0))) // 透明
        assertEquals(0, KmoniScan.levelOf(argb(128, 128, 128)))      // 灰色
        assertEquals(1, KmoniScan.levelOf(argb(0, 208, 139)))        // 緑
        assertEquals(2, KmoniScan.levelOf(argb(180, 255, 40)))       // 黄緑
        assertEquals(3, KmoniScan.levelOf(argb(255, 255, 0)))        // 黄
        assertEquals(4, KmoniScan.levelOf(argb(255, 140, 0)))        // 橙
        assertEquals(5, KmoniScan.levelOf(argb(255, 0, 0)))          // 赤
        assertEquals(6, KmoniScan.levelOf(argb(200, 0, 130)))        // 紫
    }

    @Test
    fun `scan takes the strongest pixel near the point`() {
        val px = IntArray(KmoniScan.WIDTH * KmoniScan.HEIGHT)
        val (cx, cy) = KmoniScan.pixelOf(35.68, 139.69)!!
        val x = cx.toInt() + 4
        val y = cy.toInt() - 3
        px[y * KmoniScan.WIDTH + x] = argb(255, 140, 0)
        assertEquals(4, KmoniScan.levelAround(px, 35.68, 139.69))
        // 遠い点（大阪）の赤は拾わない
        val (ox, oy) = KmoniScan.pixelOf(34.69, 135.5)!!
        px[oy.toInt() * KmoniScan.WIDTH + ox.toInt()] = argb(255, 0, 0)
        assertEquals(4, KmoniScan.levelAround(px, 35.68, 139.69))
        assertEquals(5, KmoniScan.levelAround(px, 34.69, 135.5))
    }
}
