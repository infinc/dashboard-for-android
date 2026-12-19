package app.dashboard.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dashboard.data.HomeDevice
import app.dashboard.data.HomePublic
import app.dashboard.data.HomeState
import app.dashboard.i18n.L
import app.dashboard.ui.common.EmptyText
import app.dashboard.ui.common.Hairline
import app.dashboard.ui.common.Tabular
import app.dashboard.ui.common.WdCard
import app.dashboard.ui.theme.LocalAccent
import app.dashboard.ui.theme.Wd
import app.dashboard.ui.theme.tu
import java.util.Locale

/**
 * スマートホームのカード。Nature Remo と SwitchBot の機器ごとに、温度・湿度・照度・人感・電力を 1 行ずつ。
 * 電力は直近の推移を小さな折れ線で添える。出す機器は設定の「スマートホーム」で選ぶ。
 */
@Composable
fun HomeCard(s: HomeState?, c: HomePublic, now: Long, modifier: Modifier) {
    val configured = c.remoSet || c.switchbotSet
    val devices = s?.devices.orEmpty().filter { it.key !in c.hidden }
    val note = when {
        !configured || s == null || s.fetchedAt == 0L -> null
        else -> relative(s.fetchedAt, now)
    }
    WdCard(L("スマートホーム", "Smart home"), modifier, note = note) {
        when {
            !configured -> EmptyText(L("設定の「スマートホーム」でトークンを入れてください", "Enter a token in Settings → Smart home"))
            s == null || s.fetchedAt == 0L -> EmptyText(s?.lastError ?: L("取得中…", "Loading…"), if (s?.lastError != null) Wd.Red else Wd.Text3)
            devices.isEmpty() -> EmptyText(L("表示できる機器がありません", "No devices to show"))
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                devices.forEachIndexed { i, d ->
                    if (i > 0) Hairline()
                    DeviceRow(d)
                }
                s.lastError?.let {
                    Text(it, color = Wd.Amber, fontSize = 11.tu, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun DeviceRow(d: HomeDevice) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(d.name, fontSize = 13.5f.tu, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(d.kind, color = Wd.Text3, fontSize = 11.tu, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (d.powerHistory.size >= 2) {
            val color = LocalAccent.current
            Canvas(Modifier.width(56.dp).height(22.dp).padding(horizontal = 4.dp)) {
                val lo = d.powerHistory.min().toFloat()
                val hi = d.powerHistory.max().toFloat().let { if (it - lo < 1f) lo + 1f else it }
                val step = size.width / (d.powerHistory.size - 1)
                val path = Path()
                d.powerHistory.forEachIndexed { i, v ->
                    val y = size.height * (1f - (v - lo) / (hi - lo))
                    if (i == 0) path.moveTo(0f, y) else path.lineTo(i * step, y)
                }
                drawPath(path, color, style = Stroke(1.6f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            d.temperature?.let { Value("%.1f°".format(Locale.US, it), Wd.Text) }
            d.humidity?.let { Value("$it%", Wd.Text2) }
            d.illuminance?.let { Value("%.0f lx".format(Locale.US, it), Wd.Text3) }
            d.powerW?.let { Value("$it W", Wd.Text) }
            d.motion?.let { Value(if (it) L("人あり", "Motion") else L("人なし", "Clear"), if (it) Wd.Green else Wd.Text3) }
        }
    }
}

@Composable
private fun Value(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(text, color = color, fontSize = 13.tu, fontWeight = FontWeight.Medium, style = Tabular, maxLines = 1)
}
