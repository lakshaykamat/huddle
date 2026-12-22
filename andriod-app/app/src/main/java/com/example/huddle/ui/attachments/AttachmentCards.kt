package com.example.huddle.ui.attachments

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.example.huddle.data.Message
import com.example.huddle.data.Repository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ChatPdfPreview(message: Message, onOpen: () -> Unit) {
    val context = LocalContext.current
    val attachment = message.attachment ?: return
    var progress by remember(message.id, attachment.fileId) { mutableFloatStateOf(0f) }
    var failed by remember(message.id, attachment.fileId) { mutableStateOf(false) }
    val preview by produceState<Pair<Bitmap, Int>?>(null, message.id, attachment.fileId) {
        try {
            val file = Repository.get(context).download(context, message.conversationId, message) { progress = it }
            value = withContext(Dispatchers.IO) {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        if (renderer.pageCount == 0) null else renderer.openPage(0).use { page ->
                            val width = 720
                            val height = (width.toLong() * page.height / page.width).coerceIn(1, 1000).toInt()
                            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                                eraseColor(android.graphics.Color.WHITE)
                                page.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            } to renderer.pageCount
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    Column(
        Modifier.width(300.dp).clip(RoundedCornerShape(
            topStart = 10.dp, topEnd = 10.dp, bottomStart = 0.dp, bottomEnd = 0.dp,
        ))
            .clickable(onClick = onOpen)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f))
    ) {
        if (preview != null) {
            androidx.compose.foundation.Image(
                preview!!.first.asImageBitmap(), "Preview of ${attachment.name}",
                Modifier.fillMaxWidth().height(150.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        } else {
            Box(
                Modifier.fillMaxWidth().height(150.dp).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("PDF", color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (!failed && progress > 0f) {
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.width(160.dp))
                    }
                    if (failed) Text("Preview unavailable", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(color = MaterialTheme.colorScheme.error, shape = RoundedCornerShape(5.dp)) {
                Text("PDF", Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onError, style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f)) {
                Text(attachment.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall)
                Text("${preview?.second?.let { "$it pages · " } ?: ""}PDF · ${formatAttachmentSize(attachment.size)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun ChatFileCard(message: Message, onOpen: () -> Unit) {
    val context = LocalContext.current
    val attachment = message.attachment ?: return
    val scope = rememberCoroutineScope()
    var progress by remember(message.id, attachment.fileId) { mutableFloatStateOf(-1f) }
    var failed by remember(message.id, attachment.fileId) { mutableStateOf(false) }
    val extension = attachment.name.substringAfterLast('.', "FILE").uppercase().take(5)
    val badgeColor = when (extension) {
        "DOC", "DOCX" -> androidx.compose.ui.graphics.Color(0xFF2472C8)
        "PDF" -> MaterialTheme.colorScheme.error
        "ZIP", "RAR", "7Z" -> androidx.compose.ui.graphics.Color(0xFF858B91)
        "XLS", "XLSX", "CSV" -> androidx.compose.ui.graphics.Color(0xFF25865A)
        "PPT", "PPTX" -> androidx.compose.ui.graphics.Color(0xFFD56B35)
        else -> MaterialTheme.colorScheme.primary
    }

    Row(
        Modifier.width(300.dp).clip(RoundedCornerShape(
            topStart = 10.dp, topEnd = 10.dp, bottomStart = 0.dp, bottomEnd = 0.dp,
        ))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f))
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(color = badgeColor, shape = RoundedCornerShape(5.dp)) {
            Text(extension, Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            Text(attachment.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall)
            Text("$extension · ${formatAttachmentSize(attachment.size)}",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (progress in 0f..0.999f) {
            CircularProgressIndicator(
                progress = { progress },
                modifier = Modifier.width(26.dp),
                strokeWidth = 3.dp,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
            )
        } else {
            IconButton(onClick = {
                failed = false
                progress = 0f
                scope.launch {
                    try {
                        Repository.get(context).download(context, message.conversationId, message) { progress = it }
                        onOpen()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed = true
                        progress = -1f
                    }
                }
            }) {
                Icon(Icons.Outlined.FileDownload,
                    contentDescription = if (failed) "Retry download ${attachment.name}" else "Download ${attachment.name}",
                    tint = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun formatAttachmentSize(size: Long): String = when {
    size < 1024 -> "$size B"
    size < 1024 * 1024 -> "${size / 1024} kB"
    else -> String.format("%.1f MB", size / (1024f * 1024f))
}
