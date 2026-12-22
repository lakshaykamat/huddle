package com.example.huddle.ui.chat

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.huddle.data.Message
import com.example.huddle.data.Repository
import kotlinx.coroutines.CancellationException

@Composable
fun ChatMessageImage(message: Message, onOpen: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var bitmap by remember(message.id, message.attachment?.fileId) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(message.id, message.attachment?.fileId) { mutableStateOf(false) }
    var progress by remember(message.id, message.attachment?.fileId) { mutableFloatStateOf(0f) }
    var attempt by remember(message.id, message.attachment?.fileId) { mutableIntStateOf(0) }
    LaunchedEffect(message.id, message.attachment?.fileId, attempt) {
        failed = false
        try {
            bitmap = Repository.get(context).messageImage(context, message, progress = { progress = it })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val image = bitmap
    val ratio = image?.let { (it.width.toFloat() / it.height).coerceIn(0.45f, 2.2f) } ?: 1.5f
    Box(
        Modifier.width(minOf(300f, 320f * ratio).dp).aspectRatio(ratio)
            .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp,
                bottomStart = 0.dp, bottomEnd = 0.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { if (failed) attempt++ else if (image != null) onOpen() },
        contentAlignment = Alignment.Center,
    ) {
        when {
            image != null -> Image(image.asImageBitmap(), message.attachment?.name ?: "Chat image",
                Modifier.matchParentSize(), contentScale = ContentScale.Fit)
            failed -> Text("Image unavailable · Tap to retry", style = MaterialTheme.typography.labelMedium)
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.width(36.dp),
                    trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                )
                if (progress > 0f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.width(130.dp))
            }
        }
    }
}
