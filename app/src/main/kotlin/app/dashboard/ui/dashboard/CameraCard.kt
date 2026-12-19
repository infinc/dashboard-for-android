package app.dashboard.ui.dashboard

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dashboard.data.CameraDef
import app.dashboard.i18n.L
import app.dashboard.ui.common.EmptyText
import app.dashboard.ui.common.WdCard
import app.dashboard.ui.theme.Wd
import app.dashboard.ui.theme.tu

/**
 * ネットワークカメラのカード。1 台なら大きく、2〜4 台は 2 列のタイル。押すとその 1 台を全画面で出す。
 * 映像は端末の外へ出さず、保存もしない。
 */
@Composable
fun CameraCard(
    cameras: List<CameraDef>,
    frames: Map<String, DashboardViewModel.CameraFrame>,
    errors: Map<String, String>,
    now: Long,
    onOpen: (String) -> Unit,
    modifier: Modifier,
) {
    val set = cameras.filter { it.url.isNotEmpty() }
    WdCard(L("カメラ", "Camera"), modifier) {
        if (set.isEmpty()) {
            EmptyText(L("カメラが未設定です。設定の「カメラ」でスナップショットの URL を登録してください。", "No camera set. Add a snapshot URL under Camera in Settings."))
            return@WdCard
        }
        val rows = if (set.size == 1) listOf(set) else set.chunked(2)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            rows.forEach { row ->
                Row(Modifier.weight(1f).fillMaxSize().let { it }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { c -> CameraTile(c, frames[c.id], errors[c.id], now, { onOpen(c.id) }, Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun CameraTile(def: CameraDef, frame: DashboardViewModel.CameraFrame?, error: String?, now: Long, onClick: () -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Color.Black).clickable(onClick = onClick)) {
        if (frame != null) {
            Image(frame.image, def.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text(
                error ?: L("読み込み中…", "Loading…"), color = if (error != null) Wd.Red else Color.White.copy(alpha = 0.6f), fontSize = 12.tu,
                modifier = Modifier.align(Alignment.Center).padding(8.dp),
            )
        }
        val label = def.name.ifEmpty { def.id.uppercase() } + if (frame != null && error != null) "  ⚠" else ""
        Text(
            label, color = Color.White, fontSize = 11.tu, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(5.dp)).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** 1 台の全画面。 */
@Composable
fun CameraScreen(def: CameraDef?, frame: DashboardViewModel.CameraFrame?, error: String?, onBack: () -> Unit) {
    FullscreenFrame(Color.Black, keepAwake = false, onKeepAwake = {}, onBack = onBack, awakeToggle = false) { _, _ ->
        if (frame != null) {
            Image(frame.image, def?.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            Text(error ?: L("読み込み中…", "Loading…"), color = Color.White.copy(alpha = 0.7f), fontSize = 16.tu, modifier = Modifier.align(Alignment.Center))
        }
        Text(
            (def?.name?.ifEmpty { null } ?: def?.id?.uppercase().orEmpty()) + if (frame != null && error != null) "  ⚠ $error" else "",
            color = Color.White.copy(alpha = 0.8f), fontSize = 14.tu, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 18.dp, end = 24.dp)
                .clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.4f)).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
