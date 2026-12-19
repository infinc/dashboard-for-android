package app.dashboard.data

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 強震モニタ（防災科研）のリアルタイム震度画像から、自分の地点のまわりの揺れの強さを目安で読む。
 *
 * 画像（352×400、`jma_s`）は透明な背景に観測点の色の点だけがあり、色は震度に応じた連続の配色（青 → 緑 → 黄 → 橙 → 赤 → 紫）。
 * 地図は緯度経度をほぼそのまま（経度 1° = 約 20.4 画素、緯度 1° = 約 24.5 画素 = 1 / cos 33°）並べたもので、
 * 宗谷岬・野付崎・潮岬・犬吠埼などの位置から合わせてある。位置の誤差は 10 km ほど。
 * 色から読む震度は目安（公式の震度ではない）。点が小さいので 1 画素でも色があれば数える。
 */
object KmoniScan {
    const val WIDTH = 352
    const val HEIGHT = 400

    private const val X0 = 270.0 // 宗谷岬（東経 141.94°）
    private const val Y0 = 17.0 // 宗谷岬（北緯 45.52°）
    private const val LON0 = 141.94
    private const val LAT0 = 45.52
    private const val PX_PER_LON = 20.4
    private const val PX_PER_LAT = 24.48

    /** 緯度経度 → 画像の画素（小数）。範囲の外なら null。 */
    fun pixelOf(lat: Double, lon: Double): Pair<Double, Double>? {
        val x = X0 + PX_PER_LON * (lon - LON0)
        val y = Y0 + PX_PER_LAT * (LAT0 - lat)
        return if (x in 0.0..WIDTH.toDouble() && y in 0.0..HEIGHT.toDouble()) x to y else null
    }

    /**
     * 画素の色（ARGB）から、震度の目安の段階（0 = 色なし・弱い揺れ、1〜2 = 弱い、3、4、5、6 = 強い）を返す。
     * 彩度・明るさが低い（灰色の縁など）か、透明なら 0。
     */
    fun levelOf(argb: Int): Int {
        val a = argb ushr 24
        if (a < 128) return 0
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        if (mx < 130 || mx == 0) return 0
        val sat = (mx - mn).toFloat() / mx
        if (sat < 0.55f) return 0
        val d = (mx - mn).toFloat()
        var hue = when (mx) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        if (hue < 0) hue += 360f
        return when {
            hue in 280f..330f -> 6 // 紫（震度 6 強以上）
            hue >= 330f || hue < 15f -> 5 // 赤
            hue < 40f -> 4 // 橙
            hue < 70f -> 3 // 黄
            hue < 100f -> 2 // 黄緑
            hue < 200f -> 1 // 緑〜水色
            else -> 0 // 青（ほぼ揺れなし）
        }
    }

    /**
     * 画像の画素（[WIDTH]×[HEIGHT]、行ごとに左から）から、地点のまわり [radius] 画素の最大の段階を返す。
     * 地点が画像の外（日本の外）なら 0。
     */
    fun levelAround(pixels: IntArray, lat: Double, lon: Double, radius: Int = 10): Int {
        if (pixels.size < WIDTH * HEIGHT) return 0
        val (cx, cy) = pixelOf(lat, lon) ?: return 0
        val x0 = max(0, cx.roundToInt() - radius)
        val x1 = min(WIDTH - 1, cx.roundToInt() + radius)
        val y0 = max(0, cy.roundToInt() - radius)
        val y1 = min(HEIGHT - 1, cy.roundToInt() + radius)
        var best = 0
        for (y in y0..y1) for (x in x0..x1) {
            val dx = x - cx
            val dy = y - cy
            if (dx * dx + dy * dy > radius * radius) continue
            best = max(best, levelOf(pixels[y * WIDTH + x]))
        }
        return best
    }
}
