package com.example.huddle.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.huddle.data.Message
import com.example.huddle.ui.HighlightedText
import com.example.huddle.ui.attachments.ChatFileCard
import com.example.huddle.ui.attachments.ChatPdfPreview
import com.example.huddle.ui.formatTime
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun MessageBubble(message: Message, mine: Boolean, read: Boolean, parent: Message?,
    onReply: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onOpen: () -> Unit,
    onRetry: () -> Unit, onDiscard: () -> Unit, onReact: (String) -> Unit, onForward: () -> Unit,
    currentUserId: String?, highlightQuery: String, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showImage by remember(message.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val imageOnly = message.deletedAt == null && message.attachment?.kind == "image" &&
        message.text.isBlank() && message.forwardedFrom == null && message.replyTo == null
    val attachmentOnly = message.deletedAt == null && message.attachment != null &&
        message.text.isBlank() && message.forwardedFrom == null && message.replyTo == null
    val imageAttachment = message.deletedAt == null && message.attachment?.kind == "image"
    val details = buildList {
        add(runCatching { DateTimeFormatter.ofPattern("h:mm a").withZone(ZoneId.systemDefault())
            .format(Instant.parse(message.createdAt)) }.getOrDefault(formatTime(message.createdAt)))
        if (message.editedAt != null && message.deletedAt == null) add("Edited")
    }.joinToString(" · ")
    Row(modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom) {
        Box {
        Surface(
            color = if (mine) MaterialTheme.colorScheme.primaryContainer
                else if (MaterialTheme.colorScheme.onSurface.luminance() > 0.5f) MaterialTheme.colorScheme.surfaceContainerHigh
                else MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp,
                bottomStart = if (mine) 18.dp else 5.dp, bottomEnd = if (mine) 5.dp else 18.dp),
            contentColor = if (mine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.widthIn(max = 300.dp).clickable(enabled = message.deletedAt == null) { menu = true }
                .padding(
                    start = if (attachmentOnly || imageAttachment) 0.dp else 14.dp,
                    end = if (attachmentOnly || imageAttachment) 0.dp else 14.dp,
                    top = if (attachmentOnly || imageAttachment) 0.dp else 10.dp,
                    bottom = 10.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                message.forwardedFrom?.let { forwarded ->
                    Text("Forwarded", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(8.dp)) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${forwarded.displayName} · ${formatTime(forwarded.createdAt)}",
                                style = MaterialTheme.typography.labelMedium)
                            if (forwarded.text.isNotBlank()) HighlightedText(forwarded.text, highlightQuery, maxLines = 4)
                            forwarded.attachmentName?.let { Text("Attachment · $it", maxLines = 1) }
                        }
                    }
                }
                if (message.replyTo != null) {
                    Text(parent?.let { if (it.deletedAt != null) "Deleted message" else it.text } ?: "Reply to message",
                        style = MaterialTheme.typography.labelMedium, maxLines = 2)
                }
                if (message.deletedAt != null) Text("Message deleted")
                else {
                    message.attachment?.let {
                        if (it.kind == "image") ChatMessageImage(message, { showImage = true })
                        else if (it.mimeType == "application/pdf" || it.name.endsWith(".pdf", ignoreCase = true))
                            ChatPdfPreview(message, onOpen)
                        else ChatFileCard(message, onOpen)
                    }
                    if (message.text.isNotBlank()) {
                        Box(Modifier.padding(
                            start = if (imageAttachment) 14.dp else 0.dp,
                            top = if (imageAttachment) 6.dp else 0.dp,
                            end = if (imageAttachment) 14.dp else 0.dp,
                        )) {
                            HighlightedText(message.text, highlightQuery)
                        }
                    }
                }
                MessageStatusLine(
                    text = details,
                    mine = mine,
                    read = read,
                    delivery = message.delivery,
                    modifier = Modifier.align(Alignment.End)
                        .padding(end = if (attachmentOnly || imageAttachment) 18.dp else 0.dp)
                        .padding(top = if (message.attachment != null) 4.dp else 0.dp),
                )
                if (message.reactions.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        message.reactions.forEach { reaction ->
                            Surface(shape = RoundedCornerShape(12.dp), color = if (currentUserId in reaction.userIds)
                                MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.clickable { onReact(reaction.emoji) }) {
                                Text("${reaction.emoji} ${reaction.userIds.size}", Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (message.delivery == "Failed") {
                DropdownMenuItem(text = { Text("Retry") }, onClick = { menu = false; onRetry() })
                DropdownMenuItem(text = { Text("Discard") }, onClick = { menu = false; onDiscard() })
            }
            if (message.delivery == null) {
            if (message.attachment != null) {
                DropdownMenuItem(text = { Text("Open attachment") }, onClick = {
                    menu = false
                    if (message.attachment?.kind == "image") showImage = true else onOpen()
                })
            }
            DropdownMenuItem(text = { Text("Reply") }, onClick = { menu = false; onReply() })
            DropdownMenuItem(text = { Text("Forward") }, onClick = { menu = false; onForward() })
            listOf("👍", "❤️", "😂", "😮", "😢", "🎉").forEach { emoji ->
                DropdownMenuItem(text = { Text("React $emoji") }, onClick = { menu = false; onReact(emoji) })
            }
            if (message.text.isNotBlank()) DropdownMenuItem(text = { Text("Copy") }, onClick = {
                menu = false
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Message", message.text))
            })
            if (message.text.isNotBlank()) DropdownMenuItem(text = { Text("Share") }, onClick = {
                menu = false
                val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message.text)
                context.startActivity(Intent.createChooser(intent, null))
            })
            if (mine) {
                DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; onEdit() })
                DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; confirmDelete = true })
            }
            }
        }
        }
    }
    if (showImage && message.deletedAt == null && message.attachment?.kind == "image") {
        FullScreenChatImage(message) { showImage = false }
    }
    if (confirmDelete) {
        AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("Delete message?") },
            text = { Text("This message will be deleted for both participants.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
    }
}

