package com.example.huddle.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.huddle.HuddleState
import com.example.huddle.HuddleViewModel
import com.example.huddle.Screen
import com.example.huddle.ThemeMode
import com.example.huddle.isAfter
import com.example.huddle.data.Conversation
import com.example.huddle.data.Message
import com.example.huddle.data.OfflineStore
import com.example.huddle.data.User
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun HuddleApp(model: HuddleViewModel) {
    val state by model.state.collectAsState()
    BackHandler(state.screen == Screen.SEARCH || state.screen == Screen.CHAT || state.screen == Screen.PROFILE || state.screen == Screen.ATTACHMENT || state.screen == Screen.PRIVACY) {
        when (state.screen) {
            Screen.PROFILE -> model.closeProfile()
            Screen.ATTACHMENT -> model.closeAttachment()
            Screen.PRIVACY -> model.closePrivacy()
            else -> model.backToChats()
        }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            Header(state, model)
            state.error?.let { error ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                    if (state.screen == Screen.CHAT || state.screen == Screen.CHATS) {
                        TextButton(onClick = model::retryRefresh) { Text("Refresh") }
                    }
                    TextButton(onClick = model::dismissError) { Text("Dismiss") }
                }
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            when (state.screen) {
                Screen.RESTORE -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Restoring your session", style = MaterialTheme.typography.titleLarge)
                    if (!state.loading) {
                        Button(onClick = model::restore) { Text("Retry") }
                        TextButton(onClick = model::logout) { Text("Sign out") }
                    }
                }
                Screen.AUTH -> AuthJourney(state.loading, model::registerEmail) { identifier, password ->
                    model.authenticate(false, identifier, "", password)
                }
                Screen.CHATS -> Chats(state, model)
                Screen.SEARCH -> Search(state, model)
                Screen.CHAT -> Chat(state, model)
                Screen.PROFILE -> Profile(state, model)
                Screen.ATTACHMENT -> AttachmentPreview(state, model)
                Screen.PRIVACY -> PrivacyScreen(state, model)
            }
        }
    }
}

@Composable
private fun Header(state: HuddleState, model: HuddleViewModel) {
    if (state.screen == Screen.AUTH || state.screen == Screen.RESTORE) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.screen != Screen.CHATS) {
            IconButton(onClick = {
                when (state.screen) {
                    Screen.PROFILE -> model.closeProfile()
                    Screen.ATTACHMENT -> model.closeAttachment()
                    Screen.PRIVACY -> model.closePrivacy()
                    else -> model.backToChats()
                }
            }, enabled = !state.transferring) { HuddleGlyph(HuddleIcon.Back, description = "Back") }
        }
        if (state.screen == Screen.CHATS) {
            HuddleLogo(Modifier.size(38.dp))
            Text("huddle", Modifier.weight(1f).padding(start = 6.dp),
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        } else {
            if (state.screen == Screen.CHAT) {
                val user = state.conversation?.otherUser
                if (user != null) {
                    AvatarProfileButton(user, 40.dp) { model.showProfile(user.id) }
                } else UserAvatar(null, 40.dp)
            }
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(when (state.screen) {
                    Screen.SEARCH -> "New chat"
                    Screen.CHAT -> state.conversation?.otherUser?.displayName ?: "Conversation"
                    Screen.PROFILE -> "Profile"
                    Screen.ATTACHMENT -> "Attachment"
                    Screen.PRIVACY -> "Blocked users"
                    else -> ""
                }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state.screen == Screen.CHAT) {
                Text(if (state.typing) "Typing…" else if (!state.connected) "Reconnecting"
                    else presenceText(state.conversation?.otherUser),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            }
        }
        if (state.screen == Screen.CHATS) {
            state.user?.let { user ->
                AvatarProfileButton(user, 36.dp) { model.showProfile(user.id) }
            }
            ActionsMenu(listOf(
                (if (state.showArchived) "Active chats" else "Archived chats") to model::toggleArchived,
                "Blocked users" to model::showPrivacy,
                "Sign out" to model::logout,
            ))
        }
        if (state.screen == Screen.CHAT) {
            state.conversation?.let { chat ->
                ActionsMenu(listOf(
                    (if (chat.muted) "Unmute" else "Mute") to { model.setPreferences(muted = !chat.muted) },
                    (if (chat.archived) "Unarchive" else "Archive") to { model.setPreferences(archived = !chat.archived) },
                ))
            }
        }
    }
    if (state.screen != Screen.CHATS) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun AvatarProfileButton(user: User, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).semantics { contentDescription = "Profile" }
        .clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        UserAvatar(user, size, true)
    }
}

@Composable
private fun ActionsMenu(actions: List<Pair<String, () -> Unit>>) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) { HuddleGlyph(HuddleIcon.More, description = "More options") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            actions.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { expanded = false; action() })
            }
        }
    }
}

@Composable
private fun AuthForm(loading: Boolean, submit: (Boolean, String, String, String) -> Unit) {
    var registering by rememberSaveable { mutableStateOf(false) }
    var identifier by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(32.dp))
        HuddleLogo(Modifier.size(60.dp))
        Text("huddle", style = MaterialTheme.typography.headlineLarge)
        Text(if (registering) "Create an account" else "Sign in", style = MaterialTheme.typography.titleLarge)
        if (registering) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Display name") }, singleLine = true)
        }
        OutlinedTextField(identifier, { identifier = it }, Modifier.fillMaxWidth(),
            label = { Text(if (registering) "Username" else "Username or email") }, singleLine = true)
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(),
            label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        Button(
            onClick = { submit(registering, identifier, name, password) }, modifier = Modifier.fillMaxWidth(),
            enabled = !loading && identifier.isNotBlank() && password.isNotBlank() && (!registering || name.isNotBlank()),
        ) { Text(if (registering) "Register" else "Sign in") }
        TextButton(enabled = !loading, onClick = { registering = !registering; password = "" }) {
            Text(if (registering) "Already registered? Sign in" else "Create an account")
        }
    }
}

@Composable
private fun Chats(state: HuddleState, model: HuddleViewModel) {
    val chats = state.conversations.filter { it.archived == state.showArchived }
    val context = LocalContext.current
    val store = remember(context.applicationContext) { OfflineStore(context.applicationContext) }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
            .clickable(onClick = model::showSearch),
        shape = CircleShape, color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HuddleGlyph(HuddleIcon.Search, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Search people...", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        }
    }
    if (state.showArchived) {
        Text("Archived chats", Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleMedium)
    }
    if (chats.isEmpty() && !state.loading) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (state.showArchived) "No archived conversations." else "No conversations yet.")
            if (!state.showArchived) Button(onClick = model::showSearch) { Text("Find someone") }
            TextButton(onClick = model::loadChats) { Text("Refresh") }
        }
    } else {
        LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            items(chats, key = { it.id }) { conversation ->
                ConversationRow(conversation, state.user?.id, store) { model.openChat(conversation) }
            }
        }
    }
}

@Composable
private fun ConversationRow(conversation: Conversation, owner: String?, store: OfflineStore, onClick: () -> Unit) {
    val user = conversation.otherUser
    val messages = if (owner != null) {
        val flow = remember(store, owner, conversation.id) { store.messages(owner, conversation.id) }
        val cached by flow.collectAsState(initial = emptyList())
        cached
    } else emptyList()
    val latest = messages.firstOrNull()
    val preview = latest?.let {
        when {
            it.deletedAt != null -> "Message deleted"
            it.text.isNotBlank() -> it.text
            it.attachment != null -> it.attachment.name
            else -> null
        }
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick)
        .padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        UserAvatar(user, 48.dp, true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(user?.displayName ?: "Unknown user", style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            preview?.let { Text(it, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            conversation.updatedAt?.let {
                Text(relativeTime(it), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            if (conversation.unreadCount > 0) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                    Text(conversation.unreadCount.toString(), Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun Search(state: HuddleState, model: HuddleViewModel) {
    var query by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
            label = { Text("Username") }, singleLine = true, shape = CircleShape,
            leadingIcon = { HuddleGlyph(HuddleIcon.Search, color = MaterialTheme.colorScheme.onSurfaceVariant) })
        Button(onClick = { model.search(query) }, enabled = query.isNotBlank() && !state.loading) { Text("Search") }
        if (state.results.isEmpty() && !state.loading) Text("Search by username to find a person.")
        LazyColumn {
            items(state.results, key = { it.id }) { user ->
                Row(Modifier.fillMaxWidth().clickable(enabled = !state.loading) { model.startConversation(user) }
                    .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    UserAvatar(user)
                    Column {
                        Text(user.displayName, style = MaterialTheme.typography.titleMedium)
                        Text("@" + user.username, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun Chat(state: HuddleState, model: HuddleViewModel) {
    Column(Modifier.fillMaxSize()) {
        if (state.messages.isEmpty() && !state.loading) {
            Text("No messages yet.", Modifier.padding(16.dp))
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            reverseLayout = true,
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(state.messages, key = { _, message -> message.id }) { index, message ->
                val mine = message.senderId == state.user?.id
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
                MessageBubble(message, mine, read, state.conversation?.otherUser, state.messages.find { it.id == message.replyTo },
                    onReply = { model.replyTo(message) }, onEdit = { model.editMessage(message) },
                    onDelete = { model.deleteMessage(message) }, onOpen = { model.previewAttachment(message) },
                    onRetry = { model.retryMessage(message) }, onDiscard = { model.discardMessage(message) })
                }
            }
            if (state.nextCursor != null) {
                item {
                    TextButton(onClick = model::loadOlder, enabled = !state.loading) { Text("Load older messages") }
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
        } else Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(state.draft, model::updateDraft, Modifier.weight(1f).heightIn(min = 56.dp),
                placeholder = { Text("Message") }, maxLines = 4, shape = RoundedCornerShape(24.dp),
                trailingIcon = {
                    if (state.editing == null) AttachmentButtons(model)
                })
            FilledIconButton(onClick = { model.send(state.draft) }, modifier = Modifier.size(56.dp),
                enabled = !state.sending) {
                if (state.editing != null) Text("Save")
                else HuddleGlyph(HuddleIcon.Send, color = MaterialTheme.colorScheme.onPrimary, description = "Send")
            }
        }
    }
}

@Composable
private fun MessageBubble(message: Message, mine: Boolean, read: Boolean, sender: User?, parent: Message?,
    onReply: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onOpen: () -> Unit,
    onRetry: () -> Unit, onDiscard: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom) {
        if (!mine) {
            UserAvatar(sender, 32.dp)
            Spacer(Modifier.width(8.dp))
        }
        Box {
        Surface(
            color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp,
                bottomStart = if (mine) 18.dp else 5.dp, bottomEnd = if (mine) 5.dp else 18.dp),
            contentColor = if (mine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.widthIn(max = 300.dp).clickable(enabled = message.deletedAt == null) { menu = true }
                .padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (message.replyTo != null) {
                    Text(parent?.let { if (it.deletedAt != null) "Deleted message" else it.text } ?: "Reply to message",
                        style = MaterialTheme.typography.labelMedium, maxLines = 2)
                }
                if (message.deletedAt != null) Text("Message deleted")
                else {
                    message.attachment?.let { Text("${it.kind.replaceFirstChar { c -> c.uppercase() }} · ${it.name}") }
                    if (message.text.isNotBlank()) Text(message.text)
                }
                val details = buildList {
                    add(runCatching { DateTimeFormatter.ofPattern("h:mm a").withZone(ZoneId.systemDefault())
                        .format(Instant.parse(message.createdAt)) }.getOrDefault(formatTime(message.createdAt)))
                    if (message.editedAt != null && message.deletedAt == null) add("Edited")
                    if (mine) add(message.delivery ?: if (read) "Read" else "Sent")
                }
                Text(details.joinToString(" · "), Modifier.align(Alignment.End),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (message.delivery == "Failed") {
                DropdownMenuItem(text = { Text("Retry") }, onClick = { menu = false; onRetry() })
                DropdownMenuItem(text = { Text("Discard") }, onClick = { menu = false; onDiscard() })
            }
            if (message.delivery == null) {
            if (message.attachment != null) {
                DropdownMenuItem(text = { Text("Open attachment") }, onClick = { menu = false; onOpen() })
            }
            DropdownMenuItem(text = { Text("Reply") }, onClick = { menu = false; onReply() })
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
    if (confirmDelete) {
        AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("Delete message?") },
            text = { Text("This message will be deleted for both participants.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
    }
}

private fun presenceText(user: User?): String = when {
    user == null -> "Status unavailable"
    user.online -> "Online"
    user.lastSeen != null -> "Last seen " + formatTime(user.lastSeen)
    else -> "Offline"
}

@Composable
private fun Profile(state: HuddleState, model: HuddleViewModel) {
    val user = state.profile ?: return
    val mine = user.id == state.user?.id
    var name by remember(user.id, user.displayName) { mutableStateOf(user.displayName) }
    var bio by remember(user.id, user.bio) { mutableStateOf(user.bio.orEmpty()) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.border(2.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape).padding(4.dp)) {
                UserAvatar(user, 76.dp, true)
            }
            Text(user.displayName, style = MaterialTheme.typography.titleLarge)
            Text("@" + user.username, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (mine) {
            HuddlePanel {
            OutlinedTextField(name, { if (it.length <= 80) name = it }, Modifier.fillMaxWidth(), label = { Text("Display name") })
            OutlinedTextField(bio, { if (it.length <= 300) bio = it }, Modifier.fillMaxWidth(), label = { Text("Bio") })
            Button(onClick = { model.saveProfile(name, bio) },
                enabled = name.isNotBlank() && !state.loading && (name != user.displayName || bio != user.bio.orEmpty())) {
                Text("Save profile")
            }
            }
            Text("Theme", style = MaterialTheme.typography.titleMedium)
            HuddlePanel {
            ThemeMode.entries.forEach { mode ->
                Row(Modifier.fillMaxWidth().clickable { model.setTheme(mode) }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = state.theme == mode, onClick = { model.setTheme(mode) })
                    Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }, Modifier.padding(start = 8.dp))
                }
            }
            }
            var deleting by remember { mutableStateOf(false) }
            if (deleting) {
                var password by remember { mutableStateOf("") }
                AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete account?") },
                    text = {
                        Column {
                            Text("Your conversations and messages will be permanently removed for both participants.")
                            OutlinedTextField(password, { password = it }, label = { Text("Password") },
                                visualTransformation = PasswordVisualTransformation(), singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                        }
                    },
                    confirmButton = { TextButton(enabled = password.isNotBlank() && !state.loading,
                        onClick = { model.deleteAccount(password); deleting = false }) { Text("Delete permanently") } },
                    dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } })
            }
            OutlinedButton(onClick = { deleting = true }) { Text("Delete account", color = MaterialTheme.colorScheme.error) }
        } else {
            HuddlePanel {
                if (!user.bio.isNullOrBlank()) Text(user.bio)
                Text(presenceText(user), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val blocked = state.conversation?.blockedByMe == true
            var confirming by remember { mutableStateOf(false) }
            TextButton(onClick = { if (blocked) model.setBlocked(user, false) else confirming = true },
                enabled = !state.loading) { Text(if (blocked) "Unblock user" else "Block user") }
            if (confirming) {
                AlertDialog(onDismissRequest = { confirming = false }, title = { Text("Block user?") },
                    text = { Text("Neither of you will be able to send new messages to the other.") },
                    confirmButton = { TextButton(onClick = { confirming = false; model.setBlocked(user, true) }) { Text("Block") } },
                    dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } })
            }
        }
    }
}

@Composable
private fun HuddlePanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun PrivacyScreen(state: HuddleState, model: HuddleViewModel) {
    if (state.blockedUsers.isEmpty() && !state.loading) {
        Text("No blocked users.", Modifier.padding(16.dp))
    }
    LazyColumn {
        items(state.blockedUsers, key = { it.id }) { user ->
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                UserAvatar(user)
                Column(Modifier.weight(1f)) {
                    Text(user.displayName, style = MaterialTheme.typography.titleMedium)
                    Text("@${user.username}", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { model.setBlocked(user, false) }, enabled = !state.loading) { Text("Unblock") }
            }
            HorizontalDivider()
        }
    }
}

private val timeFormat = DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(ZoneId.systemDefault())

internal fun formatTime(timestamp: String): String =
    runCatching { timeFormat.format(Instant.parse(timestamp)) }.getOrDefault(timestamp)

private fun relativeTime(timestamp: String): String = runCatching {
    val instant = Instant.parse(timestamp)
    val minutes = java.time.Duration.between(instant, Instant.now()).toMinutes().coerceAtLeast(0)
    when {
        minutes < 1 -> "Now"
        minutes < 60 -> "${minutes}m ago"
        minutes < 1440 -> "${minutes / 60}h ago"
        minutes < 2880 -> "Yesterday"
        else -> DateTimeFormatter.ofPattern("MMM d").withZone(ZoneId.systemDefault()).format(instant)
    }
}.getOrDefault("")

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

