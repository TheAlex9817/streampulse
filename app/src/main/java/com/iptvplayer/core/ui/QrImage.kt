package com.iptvplayer.core.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/**
 * A QR for a URL the viewer is meant to open on a phone.
 *
 * Drawn as a white square with a quiet zone, because the scanner needs the
 * contrast and a transparent background scans badly on a dark theme.
 */
@Composable
fun QrImage(text: String, size: Dp = 260.dp, modifier: Modifier = Modifier) {
    val bitmap = remember(text, size) { qrBitmap(text, size) }
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = null,
        modifier = modifier
            .size(size)
            .background(Color.White)
            .padding(10.dp),
    )
}

private fun qrBitmap(text: String, size: Dp): android.graphics.Bitmap {
    val px = size.value.toInt().coerceAtLeast(64)
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px)
    val bitmap = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
    for (x in 0 until px) {
        for (y in 0 until px) {
            bitmap.setPixel(
                x,
                y,
                if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE,
            )
        }
    }
    return bitmap
}
