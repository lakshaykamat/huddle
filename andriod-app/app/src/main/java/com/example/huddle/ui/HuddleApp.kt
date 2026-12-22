package com.example.huddle.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.huddle.HuddleState
import com.example.huddle.HuddleViewModel
import com.example.huddle.Screen
import com.example.huddle.ThemeMode
import com.example.huddle.isAfter
import com.example.huddle.data.Message
import com.example.huddle.data.User
import java.time.Instant
import com.example.huddle.ui.attachments.AttachmentPreview
import com.example.huddle.ui.chat.Chat
import com.example.huddle.ui.conversations.Chats
import com.example.huddle.ui.conversations.Contacts
import com.example.huddle.ui.conversations.Search
import com.example.huddle.ui.profile.Profile
import com.example.huddle.ui.profile.PrivacyScreen
import com.example.huddle.ui.profile.SettingsScreen
import com.example.huddle.ui.profile.presenceText
import androidx.compose.ui.platform.LocalContext
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun HuddleApp(model: HuddleViewModel) {
    val state by model.state.collectAsState()
    BackHandler(state.screen == Screen.SEARCH || state.screen == Screen.CONTACTS || state.screen == Screen.CHAT || state.screen == Screen.PROFILE || state.screen == Screen.ATTACHMENT || state.screen == Screen.PRIVACY || state.screen == Screen.SETTINGS) {
        when (state.screen) {
            Screen.CHAT -> when {
                state.messageSearchOpen -> model.closeMessageSearch()
                state.forwardingMessage != null -> model.cancelForward()
                else -> model.backToChats()
            }
            Screen.PROFILE -> model.closeProfile()
            Screen.ATTACHMENT -> model.closeAttachment()
            Screen.PRIVACY -> model.closePrivacy()
            Screen.SETTINGS -> model.showChats()
            else -> model.backToChats()
        }
    }

    val showBottomBar = state.screen == Screen.CHATS || state.screen == Screen.SETTINGS ||
        (state.screen == Screen.PROFILE && state.profile?.id == state.user?.id)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = { if (showBottomBar) HuddleBottomBar(state, model) }
    ) { padding ->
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
                Screen.AUTH -> AuthJourney(state.loading, model::registerEmail, { email, password ->
                    model.login(email, password)
                }, state.error)
                Screen.WELCOME -> WelcomeScreen(state.user?.displayName.orEmpty())
                Screen.CHATS -> Chats(state, model)
                Screen.SEARCH -> Search(state, model)
                Screen.CONTACTS -> Contacts(state, model)
                Screen.CHAT -> Chat(state, model)
                Screen.PROFILE -> Profile(state, model)
                Screen.ATTACHMENT -> AttachmentPreview(state, model)
                Screen.PRIVACY -> PrivacyScreen(state, model)
                Screen.SETTINGS -> SettingsScreen(state, model)
            }
        }
    }
}

@Composable
private fun HuddleBottomBar(state: HuddleState, model: HuddleViewModel) {
    val ownProfile = state.screen == Screen.PROFILE && state.profile?.id == state.user?.id
    val selected = when {
        state.screen == Screen.SETTINGS -> "Settings"
        ownProfile -> "Profile"
        else -> "Chats"
    }
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp
    ) {
        listOf("Chats", "Profile", "Settings").forEach { label ->
            val icon = when (label) {
                "Chats" -> HuddleIcon.Chats
                "Profile" -> HuddleIcon.Profile
                else -> HuddleIcon.Settings
            }
            NavigationBarItem(
                selected = selected == label,
                onClick = {
                    when (label) {
                        "Chats" -> model.showChats()
                        "Profile" -> state.user?.id?.let(model::showProfile)
                        else -> model.showSettings()
                    }
                },
                icon = { HuddleGlyph(icon, color = if (selected == label) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
                label = { Text(label) },
                alwaysShowLabel = true
            )
        }
    }
}

@Composable
private fun WelcomeScreen(name: String) {
    Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        HuddleWordmark(Modifier.size(width = 196.dp, height = 230.dp))
        Spacer(Modifier.height(24.dp))
        Text("Welcome to Huddle, $name!", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text("Your conversations are waiting.", style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Header(state: HuddleState, model: HuddleViewModel) {
    if (state.screen == Screen.AUTH || state.screen == Screen.RESTORE) return
    var notificationDialogOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ownProfile = state.screen == Screen.PROFILE && state.profile?.id == state.user?.id
        if (state.screen != Screen.CHATS && state.screen != Screen.SETTINGS && !ownProfile) {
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
                    Screen.CONTACTS -> "Contacts on Huddle"
                    Screen.CHAT -> state.conversation?.otherUser?.displayName ?: "Conversation"
                    Screen.PROFILE -> "Profile"
                    Screen.ATTACHMENT -> "Attachment"
                    Screen.PRIVACY -> "Blocked users"
                    Screen.SETTINGS -> "Settings"
                    else -> ""
                }, style = if (state.screen == Screen.CHAT) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state.screen == Screen.CHAT) {
                Spacer(Modifier.height(2.dp))
                Text(if (state.typing) "Typing…" else if (!state.connected) "Reconnecting"
                    else presenceText(state.conversation?.otherUser),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            }
        }
        if (state.screen == Screen.CHATS) {
            ActionsMenu(listOf(
                "Find contacts" to model::showContacts,
                (if (state.showArchived) "Active chats" else "Archived chats") to model::toggleArchived,
                "Blocked users" to model::showPrivacy,
                "Sign out" to model::logout,
            ))
        }
        if (state.screen == Screen.CHAT) {
            state.conversation?.let { chat ->
                val actions = buildList<Pair<String, () -> Unit>> {
                    add((if (chat.notificationsMuted) "Change notification silence" else "Silence notifications") to {
                        notificationDialogOpen = true
                    })
                    if (chat.notificationsMuted) add("Turn notifications on" to { model.setPreferences(muteForMinutes = 0) })
                    add((if (chat.archived) "Unarchive" else "Archive") to { model.setPreferences(archived = !chat.archived) })
                    add("Search messages" to model::showMessageSearch)
                }
                ActionsMenu(actions)
                if (notificationDialogOpen) {
                    var selectedDuration by remember(chat.id) { mutableIntStateOf(60) }
                    AlertDialog(
                        onDismissRequest = { notificationDialogOpen = false },
                        title = { Text("Silence notifications") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                chat.mutedUntil?.takeIf { chat.notificationsMuted }?.let {
                                    Text("Currently silenced until ${muteUntilLabel(it)}.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                listOf(60 to "1 hour", 480 to "8 hours", 1440 to "1 day", 10080 to "1 week")
                                    .forEach { (minutes, label) ->
                                        Row(Modifier.fillMaxWidth().clickable { selectedDuration = minutes }
                                            .padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                            RadioButton(selected = selectedDuration == minutes,
                                                onClick = { selectedDuration = minutes })
                                            Text(label, Modifier.padding(start = 8.dp))
                                        }
                                    }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                notificationDialogOpen = false
                                model.setPreferences(muteForMinutes = selectedDuration)
                            }) { Text("Silence") }
                        },
                        dismissButton = {
                            TextButton(onClick = { notificationDialogOpen = false }) { Text("Cancel") }
                        },
                    )
                }
            }
        }
    }
    if (state.screen != Screen.CHATS) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

private fun muteUntilLabel(timestamp: String): String = runCatching {
    Instant.parse(timestamp).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, h:mm a"))
}.getOrDefault(timestamp)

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

private val timeFormat = DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(ZoneId.systemDefault())

internal fun formatTime(timestamp: String): String =
    runCatching { timeFormat.format(Instant.parse(timestamp)) }.getOrDefault(timestamp)

internal fun relativeTime(timestamp: String): String = runCatching {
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

@Composable
internal fun HighlightedText(text: String, query: String, maxLines: Int = Int.MAX_VALUE) {
    val highlightStyle = SpanStyle(
        background = MaterialTheme.colorScheme.tertiaryContainer,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
    )
    val marked = buildAnnotatedString {
        append(text)
        if (query.isNotBlank()) {
            var start = 0
            while (start < text.length) {
                val match = text.indexOf(query, start, ignoreCase = true)
                if (match < 0) break
                addStyle(highlightStyle, match, match + query.length)
                start = match + query.length
            }
        }
    }
    Text(marked, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}
