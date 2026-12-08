package com.novaai.studio

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun AudioWaveformPreview(uri: Uri, accent: Color = Color(0xFF67E8F9)) {
    val context = LocalContext.current
    var peaks by remember(uri) { mutableStateOf<FloatArray?>(null) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    var loading by remember(uri) { mutableStateOf(true) }

    LaunchedEffect(uri) {
        loading = true
        error = null
        peaks = null
        runCatching { AudioWaveformExtractor.extract(context, uri) }
            .onSuccess { peaks = it }
            .onFailure { error = it.message ?: "Could not analyze this audio file." }
        loading = false
    }

    Column {
        when {
            loading -> Text("ANALYZING AUDIO WAVEFORM…", color = Color(0xFF94A3B8), fontSize = 10.sp)
            error != null -> Text("Waveform unavailable: $error", color = Color(0xFFFCA5A5), fontSize = 10.sp)
            peaks != null -> {
                Text("AUDIO WAVEFORM • DECODED FROM SOURCE", color = Color(0xFF94A3B8), fontSize = 9.sp)
                Canvas(Modifier.fillMaxWidth().height(48.dp)) {
                    drawAudioPeaks(peaks!!, accent)
                }
            }
        }
    }
}

private fun DrawScope.drawAudioPeaks(peaks: FloatArray, color: Color) {
    if (peaks.isEmpty()) return
    val gap = 2.dp.toPx()
    val barWidth = ((size.width - gap * (peaks.size - 1)) / peaks.size).coerceAtLeast(0.5f)
    val center = size.height / 2f
    peaks.forEachIndexed { index, peak ->
        val amplitude = peak.coerceIn(0f, 1f)
        val barHeight = (size.height * (0.08f + amplitude * 0.92f)).coerceAtLeast(2.dp.toPx())
        val left = index * (barWidth + gap)
        drawRoundRect(
            color = color.copy(alpha = 0.35f + amplitude * 0.65f),
            topLeft = Offset(left, center - barHeight / 2f),
            size = Size(barWidth, barHeight),
            cornerRadius = CornerRadius(barWidth / 2f)
        )
    }
}
