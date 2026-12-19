package app.dashboard.ui.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.dashboard.i18n.L
import app.dashboard.ui.common.QrImage
import app.dashboard.ui.settings.ActionButton
import app.dashboard.ui.theme.LocalAccent
import app.dashboard.ui.theme.Wd
import app.dashboard.ui.theme.tu

/**
 * 設定・リモコンの URL の QR コード（フッターのボタンから）。スマホのカメラでかざして開く。
 * QR に入れるのは URL だけ。PIN は入れない。
 */
@Composable
fun QrDialog(settingsUrl: String, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = MutableInteractionSource(), indication = null) {}
            .padding(vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(min = 320.dp, max = 460.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Wd.Surface)
                .border(1.dp, LocalAccent.current.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                .padding(horizontal = 26.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            var remote by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            val url = if (remote) settingsUrl.replace("/settings", "/remote") else settingsUrl
            Text(L("スマホでかざして開く", "Scan with your phone"), color = Wd.Text, fontSize = 17.tu)
            QrImage(url, 220.dp)
            Text(url, color = Wd.Text2, fontSize = 12.tu)
            Text(L("PIN は QR に入っていません。開いたあとで入力します。", "The PIN isn't in the QR code; enter it after opening."), color = Wd.Text3, fontSize = 11.tu)
            Spacer(Modifier.height(2.dp))
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(if (remote) L("設定の URL", "Settings URL") else L("リモコンの URL", "Remote URL"), { remote = !remote })
                ActionButton(L("閉じる", "Close"), onClose, primary = true)
            }
        }
    }
}
