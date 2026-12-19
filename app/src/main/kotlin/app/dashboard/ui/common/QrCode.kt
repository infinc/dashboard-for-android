package app.dashboard.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** [text] の QR コード。行ごとの「黒いか」（余白は含まない）。入りきらない長さなどで作れなければ null。 */
fun qrMatrix(text: String): Array<BooleanArray>? = runCatching {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0)
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
    Array(m.height) { y -> BooleanArray(m.width) { x -> m.get(x, y) } }
}.getOrNull()

/** QR コード（白地に黒。余白 [quiet] マス。読み取りやすいよう明暗は固定でテーマに合わせない）。 */
@Composable
fun QrImage(text: String, size: Dp, modifier: Modifier = Modifier, quiet: Int = 2) {
    val matrix = remember(text) { qrMatrix(text) } ?: return
    Canvas(modifier.size(size)) {
        val n = matrix.size + quiet * 2
        val cell = this.size.minDimension / n
        drawRect(Color.White, Offset.Zero, Size(cell * n, cell * n))
        for (y in matrix.indices) for (x in matrix[y].indices) {
            if (matrix[y][x]) drawRect(Color.Black, Offset((x + quiet) * cell, (y + quiet) * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}
