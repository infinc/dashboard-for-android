package app.dashboard.ui.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.dashboard.data.QuakeInfo
import app.dashboard.i18n.L
import app.dashboard.ui.theme.tu
import app.dashboard.ui.theme.vhText

/**
 * 強震モニタの画像で強い揺れを見つけたときの全画面の警報（[DashboardViewModel.quakeAlert]）。
 * 気象庁の緊急地震速報ではなく、画像の色から読んだ目安。押すか戻る操作で閉じる（鳴動も止まる）。
 * [latest] は気象庁の最新の地震情報（あれば添える）。
 */
@Composable
fun QuakeAlertScreen(alert: DashboardViewModel.QuakeAlert, latest: QuakeInfo?, onDismiss: () -> Unit) {
    BackHandler(onBack = onDismiss)
    val pulse by rememberInfiniteTransition(label = "quake").animateFloat(
        0.78f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "pulse",
    )
    Box(
        Modifier.fillMaxSize().background(Color(0xFF8E0F14).copy(alpha = 0.97f)).clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(L("強い揺れを検知しました", "Strong shaking detected"), color = Color.White.copy(alpha = pulse), fontSize = vhText(7f, 26f, 56f), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(
                L("身の安全を確保してください", "Protect yourself — drop, cover and hold on"),
                color = Color.White, fontSize = vhText(4.2f, 18f, 34f), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            )
            Text(
                L("強震モニタの画像から読んだ、地点のまわりの揺れの目安は震度 ${alert.level} 相当以上です（公式の震度・緊急地震速報ではありません）",
                    "Estimated from the seismic monitor image: about intensity ${alert.level} or higher around your location (not an official intensity or early warning)"),
                color = Color.White.copy(alpha = 0.85f), fontSize = 14.tu, textAlign = TextAlign.Center, lineHeight = 1.5.em,
            )
            latest?.let { q ->
                val line = listOfNotNull(
                    q.occurredAt, app.dashboard.data.Jma.pick(q.epicenter ?: "", q.epicenterEn),
                    q.magnitude?.let { "M$it" }, q.maxIntensity?.let { L("最大震度 $it", "Max intensity $it") },
                ).filter { it.isNotBlank() }.joinToString(L(" ・ ", " · "))
                if (line.isNotEmpty()) Text(L("気象庁の最新の地震情報: ", "Latest JMA report: ") + line, color = Color.White.copy(alpha = 0.8f), fontSize = 13.tu, textAlign = TextAlign.Center)
            }
            Text(
                L("閉じる（画面を押す）", "Dismiss (tap anywhere)"),
                color = Color.White, fontSize = 15.tu, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 22.dp, vertical = 12.dp),
            )
        }
    }
}
