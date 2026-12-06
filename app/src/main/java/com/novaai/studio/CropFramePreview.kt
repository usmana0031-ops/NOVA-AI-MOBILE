package com.novaai.studio

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Displays a real video frame and the crop bounds currently selected for export. */
@Composable
internal fun CropFramePreview(
    source: Uri?,
    targetAspectRatio: Float?,
    leftInsetPercent: Int,
    rightInsetPercent: Int,
    topInsetPercent: Int,
    bottomInsetPercent: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var frame by remember(source) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(source) {
        frame = if (source == null) null else withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, source)
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (_: Exception) {
                null
            } finally {
                retriever.release()
            }
        }
    }
    Box(
        modifier = modifier.fillMaxWidth().height(190.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF080D18)),
        contentAlignment = Alignment.Center
    ) {
        val bitmap = frame
        if (bitmap == null) {
            Text(
                if (source == null) "Choose a video to preview its crop" else "Loading video frame…",
                color = Color(0xFF94A3B8)
            )
        } else {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Video crop preview",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
            val crop = remember(bitmap, targetAspectRatio, leftInsetPercent, rightInsetPercent, topInsetPercent, bottomInsetPercent) {
                targetAspectRatio?.let {
                    VideoCrop.centeredForAspect(bitmap.width, bitmap.height, it)
                } ?: VideoCrop(
                    leftInsetPercent.coerceIn(0, 40),
                    rightInsetPercent.coerceIn(0, 40),
                    topInsetPercent.coerceIn(0, 40),
                    bottomInsetPercent.coerceIn(0, 40)
                )
            }
            Canvas(Modifier.fillMaxSize()) {
                val scale = minOf(size.width / bitmap.width, size.height / bitmap.height)
                val frameWidth = bitmap.width * scale
                val frameHeight = bitmap.height * scale
                val frameLeft = (size.width - frameWidth) / 2f
                val frameTop = (size.height - frameHeight) / 2f
                val left = frameLeft + frameWidth * crop.leftInsetPercent / 100f
                val right = frameLeft + frameWidth * (1f - crop.rightInsetPercent / 100f)
                val top = frameTop + frameHeight * crop.topInsetPercent / 100f
                val bottom = frameTop + frameHeight * (1f - crop.bottomInsetPercent / 100f)
                drawRect(
                    color = Color(0xFF22D3EE),
                    topLeft = androidx.compose.ui.geometry.Offset(left, top),
                    size = androidx.compose.ui.geometry.Size(right - left, bottom - top),
                    style = Stroke(width = 3.dp.toPx())
                )
            }
        }
    }
}
