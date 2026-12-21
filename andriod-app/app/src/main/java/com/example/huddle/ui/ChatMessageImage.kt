package com.example.huddle.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.huddle.data.Message
import com.example.huddle.data.Repository
import kotlinx.coroutines.CancellationException

@Composable
fun ChatMessageImage(message: Message, onOpen: () -> Unit, overlayTime: String?, mine: Boolean, read: Boolean) {
    val context = LocalContext.current.applicationContext
    var bitmap by remember(message.id, message.attachment?.fileId) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(message.id, message.attachment?.fileId) { mutableStateOf(false) }
    var attempt by remember(message.id, message.attachment?.fileId) { mutableIntStateOf(0) }
    LaunchedEffect(message.id, message.attachment?.fileId, attempt) {
        failed = false
        try {
            bitmap = Repository.get(context).messageImage(context, message)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val image = bitmap
    val ratio = image?.let { (it.width.toFloat() / it.height).coerceIn(0.45f, 2.2f) } ?: 1.5f
    Box(
        Modifier.width(minOf(250f, 320f * ratio).dp).aspectRatio(ratio)
            .then(if (overlayTime == null) Modifier.clip(RoundedCornerShape(12.dp)) else Modifier)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { if (failed) attempt++ else if (image != null) onOpen() },
        contentAlignment = Alignment.Center,
    ) {
        when {
            image != null -> Image(image.asImageBitmap(), message.attachment?.name ?: "Chat image",
                Modifier.matchParentSize(), contentScale = ContentScale.Fit)
            failed -> Text("Image unavailable · Tap to retry", style = MaterialTheme.typography.labelMedium)
            else -> CircularProgressIndicator()
        }
        if (overlayTime != null) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(44.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)))))
            Row(Modifier.align(Alignment.BottomEnd).padding(horizontal = 7.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(overlayTime, color = Color.White, style = MaterialTheme.typography.labelSmall)
                if (mine) DeliveryTicks(read, message.delivery, onImage = true)
            }
        }
    }
}
