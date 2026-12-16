package io.github.blelockrelay.relay.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import io.github.blelockrelay.protocol.PairingInfo
import kotlinx.coroutines.delay

/**
 * Shows the pairing QR until it is used, expires, or the screen is left. The QR holds a one-time secret:
 * the activity is FLAG_SECURE, so it cannot be screenshotted.
 */
@Composable
fun PairingScreen(info: PairingInfo, remainingMillis: () -> Long, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val bitmap = remember(info) { qrBitmap(info.toUri()) }
    var remaining by remember { mutableLongStateOf(remainingMillis()) }
    LaunchedEffect(info) {
        while (true) {
            remaining = remainingMillis()
            if (remaining <= 0) {
                onClose()
                break
            }
            delay(500)
        }
    }
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("ペアリング", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("持ち歩くスマホのアプリでこのQRを読み取ってください。1回だけ使えます。")
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "ペアリング用QR",
            filterQuality = FilterQuality.None,
            modifier = Modifier.size(280.dp),
        )
        Text("残り ${(remaining + 999) / 1000} 秒", fontWeight = FontWeight.Bold)
        Text(
            "このQRを読み取った人は、この鍵の状態を見たり施錠したりできるようになります（解錠は、解錠を有効にしている間だけ）。" +
                "人に見せたり、写真を撮らせたりしないでください。",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("やめる") }
    }
}

private fun qrBitmap(text: String): Bitmap {
    val matrix = QRCodeWriter().encode(
        text,
        BarcodeFormat.QR_CODE,
        0,
        0,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2),
    )
    val w = matrix.width
    val h = matrix.height
    val pixels = IntArray(w * h) { i -> if (matrix.get(i % w, i / w)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
}
