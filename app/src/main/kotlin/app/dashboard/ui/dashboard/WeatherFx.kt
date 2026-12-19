package app.dashboard.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import app.dashboard.ui.common.TICK_MS
import app.dashboard.ui.common.awaitTick
import app.dashboard.ui.common.awaitUncovered
import app.dashboard.ui.theme.Wd
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/** 背景に重ねる天気の動き。 */
enum class Fx { NONE, RAIN, SNOW, STORM, FOG, STARS }

/** 設定（[app.dashboard.data.DisplayConfig.weatherFx]）と天気コードから、いま出す動きを決める。 */
fun fxFor(setting: String, code: Int?, isDay: Boolean): Fx = when (setting) {
    "rain" -> Fx.RAIN
    "snow" -> Fx.SNOW
    "storm" -> Fx.STORM
    "fog" -> Fx.FOG
    "stars" -> Fx.STARS
    "auto" -> when {
        code == null -> Fx.NONE
        code >= 95 -> Fx.STORM
        code in 51..67 || code in 80..82 -> Fx.RAIN
        code in 71..77 || code == 85 || code == 86 -> Fx.SNOW
        code == 45 || code == 48 -> Fx.FOG
        (code == 0 || code == 1 || code == 2) && !isDay -> Fx.STARS
        else -> Fx.NONE
    }
    else -> Fx.NONE
}

/**
 * 天気に合わせて、カードの下の背景に雨粒・雪・雷・霧・星を動かす。
 * 位置は時刻だけから決める（粒の状態を持たない）ので、描き直しのたびに配列を作らない。
 * 全画面・設定・ブラウズに覆われている間は止める（[awaitUncovered]）。[level] は 1〜3（粒の数）。
 */
@Composable
fun WeatherFx(fx: Fx, level: Int, modifier: Modifier = Modifier) {
    if (fx == Fx.NONE) return
    var time by remember(fx) { mutableLongStateOf(0L) }
    LaunchedEffect(fx) {
        var last = 0L
        while (true) {
            awaitUncovered()
            last = awaitTick(last, TICK_MS) { time = it }
        }
    }
    val ink = Wd.Text
    Canvas(modifier.fillMaxSize().graphicsLayer()) {
        when (fx) {
            Fx.RAIN -> rain(time, level, ink, wind = 0.18f)
            Fx.STORM -> {
                rain(time, level, ink, wind = 0.35f)
                lightning(time)
            }
            Fx.SNOW -> snow(time, level, ink)
            Fx.FOG -> fog(time, ink)
            Fx.STARS -> stars(time, level)
            Fx.NONE -> Unit
        }
    }
}

/** 0〜1 の疑似乱数（番号 [i] と種 [salt] から決まる。時刻に依らない）。 */
private fun rnd(i: Int, salt: Int): Float {
    var h = i * 374761393 + salt * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    h = h xor (h ushr 16)
    return (h and 0xFFFFFF) / 16777216f
}

private fun frac(x: Float) = x - floor(x)

private fun DrawScope.rain(t: Long, level: Int, ink: Color, wind: Float) {
    val n = 55 * level
    val w = size.width
    val h = size.height
    val len = h * 0.045f
    val stroke = (h / 720f).coerceIn(1f, 2.2f)
    for (i in 0 until n) {
        val speed = 0.55f + 0.55f * rnd(i, 1) // 画面の高さ / 秒
        val y = frac(rnd(i, 2) + t / 1000f * speed) * (h + len) - len
        val x = frac(rnd(i, 3) + wind * (y / h) * 0.15f) * w
        val a = 0.16f + 0.2f * rnd(i, 4)
        drawLine(ink.copy(alpha = a), Offset(x, y), Offset(x - len * wind, y + len), stroke, StrokeCap.Round)
    }
}

private fun DrawScope.lightning(t: Long) {
    // 7 秒ごとの枠のどこかで、短く 2 度光る
    val period = 7000L
    val n = (t / period).toInt()
    val start = (rnd(n, 9) * 5000).toLong()
    val dt = t % period - start
    val a = when {
        dt in 0..120 -> 0.20f * (1f - dt / 120f)
        dt in 200..420 -> 0.28f * (1f - (dt - 200) / 220f)
        else -> 0f
    }
    if (a > 0f) drawRect(Color.White.copy(alpha = a))
}

private fun DrawScope.snow(t: Long, level: Int, ink: Color) {
    val n = 40 * level
    val w = size.width
    val h = size.height
    val base = (h / 540f).coerceIn(1.4f, 3.2f)
    for (i in 0 until n) {
        val r = base * (0.6f + 1.1f * rnd(i, 5))
        val speed = 0.07f + 0.08f * rnd(i, 6)
        val y = frac(rnd(i, 7) + t / 1000f * speed) * (h + 2 * r) - r
        val sway = sin(t / 1000f * (0.6f + rnd(i, 8)) + rnd(i, 10) * 2f * PI.toFloat()) * w * 0.012f
        val x = rnd(i, 11) * w + sway
        drawCircle(ink.copy(alpha = 0.35f + 0.4f * rnd(i, 12)), r, Offset(x, y))
    }
}

private fun DrawScope.fog(t: Long, ink: Color) {
    val w = size.width
    val h = size.height
    for (i in 0 until 4) {
        val bandW = w * (0.9f + 0.5f * rnd(i, 13))
        val speed = 0.012f + 0.01f * rnd(i, 14)
        val x = frac(rnd(i, 15) + t / 1000f * speed * (if (i % 2 == 0) 1 else -1)) * (w + bandW) - bandW
        val y = h * (0.12f + 0.22f * i + 0.08f * rnd(i, 16))
        val bandH = h * 0.2f
        drawRect(
            Brush.horizontalGradient(
                listOf(Color.Transparent, ink.copy(alpha = 0.07f), Color.Transparent),
                startX = x, endX = x + bandW,
            ),
            Offset(x, y), androidx.compose.ui.geometry.Size(bandW, bandH),
        )
    }
}

private fun DrawScope.stars(t: Long, level: Int) {
    val n = 40 * level
    val w = size.width
    val h = size.height
    val r0 = (h / 900f).coerceIn(0.8f, 1.8f)
    for (i in 0 until n) {
        val x = rnd(i, 17) * w
        val y = rnd(i, 18) * h * 0.85f
        val tw = 0.5f + 0.5f * sin(t / 1000f * (0.5f + 1.5f * rnd(i, 19)) + rnd(i, 20) * 6.28f)
        drawCircle(Color.White.copy(alpha = 0.15f + 0.55f * tw * (0.4f + 0.6f * rnd(i, 21))), r0 * (0.7f + rnd(i, 22)), Offset(x, y))
    }
}
