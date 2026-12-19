package app.dashboard.ui.dashboard

import app.dashboard.i18n.L
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import app.dashboard.data.DisplayConfig
import app.dashboard.data.UnitsConfig
import app.dashboard.data.WeatherState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dashboard.data.PhotoConfig
import app.dashboard.data.PhotoState
import app.dashboard.ui.common.EmptyText
import app.dashboard.ui.common.Tabular
import app.dashboard.ui.common.WdCard
import app.dashboard.ui.theme.Wd
import app.dashboard.ui.theme.tu
import java.time.Instant
import java.time.ZoneId

/**
 * iCloud の共有アルバムの写真を、設定の間隔で切り替えて出す。写真はカードいっぱいに（はみ出す分は切る）。
 * 押すと待たずに次の写真へ、長押しでスクリーンセーバー（[PhotoScreen]）。左下に撮った日と説明（あれば）。
 */
@Composable
fun PhotoCard(
    frame: DashboardViewModel.PhotoFrame?,
    state: PhotoState?,
    config: PhotoConfig,
    onNext: () -> Unit,
    onScreensaver: () -> Unit,
    modifier: Modifier,
) {
    if (frame == null) {
        WdCard(L("写真", "Photos"), modifier, note = state?.albumName) {
            when {
                !config.enabled || config.albumUrl.isNullOrBlank() ->
                    EmptyText(L("写真は未設定です。設定画面の「写真」で iCloud の共有アルバムの URL を入れてください。", "Photos aren't set up. Enter an iCloud Shared Album URL under \"Photos\" in Settings."))
                state?.lastError != null -> EmptyText(L("取得できません: ${state.lastError}", "Unavailable: ${state.lastError}"), Wd.Red)
                else -> EmptyText(L("読み込み中…", "Loading…"))
            }
        }
        return
    }
    val shape = app.dashboard.ui.theme.cardShape()
    Box(
        modifier.clip(shape).background(Wd.Surface).border(1.dp, Wd.Border, shape)
            .pointerInput(Unit) { detectTapGestures(onTap = { onNext() }, onLongPress = { onScreensaver() }) },
    ) {
        Crossfade(frame, Modifier.fillMaxSize(), animationSpec = tween(900), label = "photo") { f ->
            Image(f.image, f.caption, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        val date = takenDate(frame.takenAt)
        val label = listOfNotNull(date, frame.caption?.trim()?.takeIf { it.isNotEmpty() }).joinToString("  ")
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))))
                .padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 9.dp),
        ) {
            if (label.isNotEmpty()) {
                Text(label, color = Color.White.copy(alpha = 0.9f), fontSize = 12.tu, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(
            "${frame.index} / ${frame.count}",
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 10.5f.tu,
            style = Tabular,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * 写真の全画面（スクリーンセーバー）。見せ方は設定の `photos.screensaverStyle`:
 * plain = 写真だけ、kenburns = ゆっくり拡大してずらす、clock = 右下に時計・日付・天気を重ねる、collage = 4 枚のタイル（新しい写真が来るたび 1 枚ずつ入れ替え）。
 * 「暗くしない」は無いので fullscreen には数えない。切り替えの間隔はカードと同じ（[PhotoConfig.intervalSec]）。
 */
@Composable
fun PhotoScreen(
    frame: DashboardViewModel.PhotoFrame?,
    collage: List<DashboardViewModel.PhotoFrame>,
    style: String,
    intervalSec: Int,
    now: Long,
    units: UnitsConfig,
    display: DisplayConfig,
    weather: WeatherState?,
    onBack: () -> Unit,
) {
    FullscreenFrame(Color.Black, keepAwake = false, onKeepAwake = {}, onBack = onBack, awakeToggle = false) { _, _ ->
        if (frame == null) {
            Text(L("読み込み中…", "Loading…"), color = Color.White.copy(alpha = 0.6f), fontSize = 16.tu, modifier = Modifier.align(Alignment.Center))
            return@FullscreenFrame
        }
        if (style == "collage" && collage.size >= 2) {
            Collage(collage)
            return@FullscreenFrame
        }
        Crossfade(frame, Modifier.fillMaxSize(), animationSpec = tween(1400), label = "screensaver") { f ->
            // 画面いっぱいに（縦横の比が画面と違う写真は、はみ出す分を切る。左右・上下に余白を出さない）
            if (style == "kenburns") {
                val progress = remember(f) { Animatable(0f) }
                LaunchedEffect(f) { progress.animateTo(1f, tween(intervalSec * 1000 + 1500, easing = LinearEasing)) }
                // 写真ごとに動く向きを変える（毎回同じ角へ寄らない）
                val dir = if (f.index % 2 == 0) 1f else -1f
                Image(
                    f.image, f.caption,
                    Modifier.fillMaxSize().graphicsLayer {
                        val scale = 1f + 0.14f * progress.value
                        scaleX = scale
                        scaleY = scale
                        translationX = dir * size.width * 0.035f * progress.value
                        translationY = -dir * size.height * 0.02f * progress.value
                    },
                    contentScale = ContentScale.Crop,
                )
            } else {
                Image(f.image, f.caption, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        if (style == "clock") ClockOverlay(now, units, display, weather)
        val label = listOfNotNull(takenDate(frame.takenAt), frame.caption?.trim()?.takeIf { it.isNotEmpty() }).joinToString("  ")
        if (label.isNotEmpty()) {
            Text(
                label, color = Color.White.copy(alpha = 0.75f), fontSize = 14.tu, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 18.dp, end = if (style == "clock") 300.dp else 24.dp)
                    .clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

/** 2 列のタイル（4 枚なら 2×2、2〜3 枚なら横に並べる）。それぞれ写真が変わるときはクロスフェード。 */
@Composable
private fun Collage(tiles: List<DashboardViewModel.PhotoFrame>) {
    val rows = tiles.chunked(2)
    Column(Modifier.fillMaxSize().padding(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        rows.forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                row.forEach { f ->
                    Crossfade(f, Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(6.dp)), animationSpec = tween(1400), label = "tile") { t ->
                        Image(t.image, t.caption, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** 右下の大きな時刻・日付・天気。焼き付き防止で 1 分ごとに少しずらす（設定で全画面のずらしを許したときだけ）。 */
@Composable
private fun BoxScope.ClockOverlay(now: Long, units: UnitsConfig, display: DisplayConfig, weather: WeatherState?) {
    val (hour, suffix, date) = clockParts(now, units, display)
    val minute = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).minute
    val drift = display.burnInShiftEnabled && display.fullscreenShiftEnabled
    val step = if (drift) minute % 5 else 0
    val cur = weather?.takeIf { it.available }?.current
    val line = if (cur != null) listOfNotNull(weatherLabel(cur.weatherCode).takeIf { it != "—" }, cur.temperature?.let { fmtTemp(it) }).joinToString("  ") else ""
    Column(
        Modifier.align(Alignment.BottomEnd).padding(end = (28 + step * 6).dp, bottom = (22 + step * 4).dp)
            .clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.38f)).padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                "$hour:%02d".format(minute), color = Color.White, fontSize = 64.tu, fontWeight = FontWeight.Light, style = Tabular,
            )
            if (suffix.isNotEmpty()) Text(suffix, color = Color.White.copy(alpha = 0.8f), fontSize = 20.tu, modifier = Modifier.padding(start = 6.dp, bottom = 10.dp))
        }
        Text(date, color = Color.White.copy(alpha = 0.85f), fontSize = 18.tu)
        if (line.isNotEmpty()) Text(line, color = Color.White.copy(alpha = 0.75f), fontSize = 16.tu, modifier = Modifier.padding(top = 2.dp))
    }
}

/** 共有アルバムの dateCreated（"2024-05-03T12:34:56Z"）→ "2024/5/3"。 */
private fun takenDate(s: String?): String? = s?.let {
    runCatching {
        val d = Instant.parse(it).atZone(ZoneId.systemDefault())
        "${d.year}/${d.monthValue}/${d.dayOfMonth}"
    }.getOrNull()
}
