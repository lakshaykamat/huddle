package com.example.huddle.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.huddle.HuddleState
import com.example.huddle.HuddleViewModel
import com.example.huddle.data.Message
import com.example.huddle.isAfter
import com.example.huddle.ui.HuddleGlyph
import com.example.huddle.ui.HuddleIcon
import com.example.huddle.ui.UserAvatar
import com.example.huddle.ui.attachments.AttachmentButtons
import com.example.huddle.ui.formatTime
import com.example.huddle.ui.HighlightedText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun Chat(state: HuddleState, model: HuddleViewModel) {
    val listState = rememberLazyListState()
    var lastLatestMessageId by remember { mutableStateOf<String?>(null) }
    val latestMessage = state.messages.firstOrNull()
    val isNewLatestMessage = latestMessage != null && lastLatestMessageId != null &&
        latestMessage.id != lastLatestMessageId
    val isDarkTheme = MaterialTheme.colorScheme.onSurface.luminance() > 0.5f
    val chatBackgroundTop = if (isDarkTheme) MaterialTheme.colorScheme.surfaceContainerLowest
        else MaterialTheme.colorScheme.surfaceContainerHigh
    val chatBackgroundBottom = if (isDarkTheme) MaterialTheme.colorScheme.background
        else MaterialTheme.colorScheme.surfaceContainerLow
    LaunchedEffect(state.messages.firstOrNull()?.id, state.user?.id) {
        val latest = state.messages.firstOrNull()
        if (latest != null) {
            lastLatestMessageId = latest.id
            if (latest.senderId == state.user?.id) listState.scrollToItem(0)
        }
    }
    LaunchedEffect(state.jumpMessageId, state.messages) {
        val target = state.jumpMessageId ?: return@LaunchedEffect
        val index = state.messages.indexOfFirst { it.id == target }
        if (index >= 0) {
            listState.animateScrollToItem(index)
            model.completeMessageJump()
        }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(chatBackgroundTop, chatBackgroundBottom)))) {
        ChatWallpaper(Modifier.matchParentSize())
        Column(Modifier.fillMaxSize()) {
        if (state.messages.isEmpty() && !state.loading) {
            Text("No messages yet.", Modifier.padding(16.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                reverseLayout = true,
                contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
            itemsIndexed(state.messages, key = { _, message -> message.id }) { index, message ->
                val mine = message.senderId == state.user?.id
                val isAnimating = (message.id == latestMessage?.id && isNewLatestMessage) ||
                    (mine && message.delivery == "Pending")
                val sendOffsetPx = with(LocalDensity.current) { 40.dp.toPx() } * if (mine) 1f else -1f
                val sendOffset = remember(message.id) {
                    Animatable(if (isAnimating) sendOffsetPx else 0f)
                }
                LaunchedEffect(message.id) {
                    if (isAnimating) sendOffset.animateTo(0f, tween(380, easing = LinearOutSlowInEasing))
                }
                val read = state.conversation?.let {
                    it.otherReadAt != null && !isAfter(message.createdAt, message.id, it.otherReadAt, it.otherReadId)
                } == true
                Column {
                val day = messageDay(message.createdAt)
                val olderDay = state.messages.getOrNull(index + 1)?.let { messageDay(it.createdAt) }
                if (day != null && day != olderDay) {
                    Surface(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp),
                        shape = CircleShape, color = MaterialTheme.colorScheme.surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        Text(day, Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
                MessageBubble(message, mine, read, state.messages.find { it.id == message.replyTo },
                    onReply = { model.replyTo(message) }, onEdit = { model.editMessage(message) },
                    onDelete = { model.deleteMessage(message) }, onOpen = { model.openAttachment(message) },
                    onRetry = { model.retryMessage(message) }, onDiscard = { model.discardMessage(message) },
                    onReact = { emoji -> model.react(message, emoji) }, onForward = { model.beginForward(message) },
                    currentUserId = state.user?.id, highlightQuery = state.highlightQuery,
                    modifier = Modifier.graphicsLayer { translationX = sendOffset.value })
                }
            }
            if (state.nextCursor != null) {
                item {
                    TextButton(onClick = model::loadOlder, enabled = !state.loading) { Text("Load older messages") }
                }
            }
            }
        }
        if (state.reply != null || state.editing != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (state.editing != null) "Editing message" else "Replying: " + state.reply?.text.orEmpty(),
                    Modifier.weight(1f), maxLines = 1)
                TextButton(onClick = model::cancelAction) { Text("Cancel") }
            }
        }
        if (state.conversation?.canSend == false) {
            Text("Messaging is unavailable for this conversation.", Modifier.padding(12.dp))
        } else Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 0.dp, end = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(state.draft, model::updateDraft,
                Modifier.weight(1f).heightIn(min = 56.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(24.dp)),
                placeholder = { Text("Message") }, maxLines = 4, shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                ),
                trailingIcon = {
                    if (state.editing == null) AttachmentButtons(model)
                })
            FilledIconButton(onClick = { model.send(state.draft) }, modifier = Modifier.size(52.dp),
                enabled = !state.sending) {
                if (state.editing != null) Text("Save")
                else HuddleGlyph(HuddleIcon.Send, color = MaterialTheme.colorScheme.onPrimary, description = "Send")
            }
        }
    }
    }
    state.forwardingMessage?.let {
        AlertDialog(onDismissRequest = model::cancelForward, title = { Text("Forward message") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(state.conversations.filter { chat -> chat.id != state.conversation?.id && chat.canSend }, key = { it.id }) { target ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = !state.loading) { model.forwardTo(target) }
                            .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            UserAvatar(target.otherUser, 40.dp)
                            Column(Modifier.weight(1f)) {
                                Text(target.otherUser?.displayName ?: "Conversation")
                                Text(target.otherUser?.let { user -> "@${user.username}" } ?: "Huddle chat",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = model::cancelForward) { Text("Cancel") } })
    }
    if (state.messageSearchOpen) {
        AlertDialog(onDismissRequest = model::closeMessageSearch, title = { Text("Search messages") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(state.messageSearchQuery, model::searchMessages, Modifier.fillMaxWidth(),
                        label = { Text("Search this conversation") }, singleLine = true)
                    when {
                        state.messageSearchLoading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        state.messageSearchError != null -> Text(state.messageSearchError,
                            color = MaterialTheme.colorScheme.error)
                        state.messageSearchQuery.isNotBlank() && state.messageSearchResults.isEmpty() ->
                            Text("No matching messages.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(state.messageSearchResults, key = { it.id }) { result ->
                            val text = result.text.ifBlank { result.forwardedFrom?.text.orEmpty() }
                            Column(Modifier.fillMaxWidth().clickable { model.jumpToMessage(result.id) }
                                .padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(formatTime(result.createdAt), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                HighlightedText(text.ifBlank { result.attachment?.name ?: "Attachment" },
                                    state.messageSearchQuery, maxLines = 3)
                            }
                            HorizontalDivider()
                        }
                    }
                    if (state.messageSearchNextCursor != null) {
                        TextButton(onClick = model::loadMoreMessageSearch, enabled = !state.messageSearchLoading) {
                            Text("Load more matches")
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = model::closeMessageSearch) { Text("Close") } })
    }
}

@Composable
private fun ChatWallpaper(modifier: Modifier = Modifier) {
    val motif = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    Canvas(modifier) {
        val unit = 88.dp.toPx()
        val radius = 15.dp.toPx()
        val stroke = 1.7.dp.toPx()
        val columns = (size.width / unit).toInt() + 2
        val rows = (size.height / unit).toInt() + 2
        for (row in 0..rows) {
            for (column in 0..columns) {
                val x = column * unit + if (row % 2 == 0) unit * 0.18f else unit * 0.62f
                val y = row * unit + unit * 0.18f
                when ((row + column) % 4) {
                    0, 2 -> {
                        // Repeating outline chat bubbles give the wallpaper a clear messaging theme.
                        drawRoundRect(motif, androidx.compose.ui.geometry.Offset(x, y),
                            androidx.compose.ui.geometry.Size(radius * 2.2f, radius * 1.45f),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius * 0.35f),
                            style = Stroke(stroke))
                        drawLine(motif, androidx.compose.ui.geometry.Offset(x + radius * 0.35f, y + radius * 1.45f),
                            androidx.compose.ui.geometry.Offset(x + radius * 0.18f, y + radius * 1.8f), strokeWidth = stroke)
                        drawLine(motif, androidx.compose.ui.geometry.Offset(x + radius * 0.18f, y + radius * 1.8f),
                            androidx.compose.ui.geometry.Offset(x + radius * 0.8f, y + radius * 1.45f), strokeWidth = stroke)
                    }
                    1 -> {
                        drawCircle(motif, radius * 0.5f, androidx.compose.ui.geometry.Offset(x, y), style = Stroke(stroke))
                        drawLine(motif, androidx.compose.ui.geometry.Offset(x - radius * 0.35f, y),
                            androidx.compose.ui.geometry.Offset(x + radius * 0.35f, y), strokeWidth = stroke)
                    }
                    else -> {
                        drawCircle(motif, radius * 0.18f, androidx.compose.ui.geometry.Offset(x, y))
                        drawCircle(motif, radius * 0.18f, androidx.compose.ui.geometry.Offset(x + radius * 0.7f, y))
                        drawCircle(motif, radius * 0.18f, androidx.compose.ui.geometry.Offset(x + radius * 1.4f, y))
                    }
                }
            }
        }
    }
}

private fun messageDay(timestamp: String): String? = runCatching {
    val zone = ZoneId.systemDefault()
    val date = Instant.parse(timestamp).atZone(zone).toLocalDate()
    val today = java.time.LocalDate.now(zone)
    when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
    }
}.getOrNull()
