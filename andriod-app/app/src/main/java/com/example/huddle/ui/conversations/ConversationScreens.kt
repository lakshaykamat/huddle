package com.example.huddle.ui.conversations

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.example.huddle.HuddleState
import com.example.huddle.HuddleViewModel
import com.example.huddle.data.Conversation
import com.example.huddle.data.OfflineStore
import com.example.huddle.data.User
import com.example.huddle.ui.HuddleGlyph
import com.example.huddle.ui.HuddleIcon
import com.example.huddle.ui.UserAvatar
import com.example.huddle.ui.relativeTime

@Composable
internal fun Contacts(state: HuddleState, model: HuddleViewModel) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.matchContacts(readContactNumbers(context))
    }
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Find people you know", style = MaterialTheme.typography.titleLarge)
        Text("Huddle checks phone numbers on your device against registered accounts. Your address book is sent securely for matching and is not stored. Only people who joined Huddle appear here.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = {
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                model.matchContacts(readContactNumbers(context))
            else launcher.launch(android.Manifest.permission.READ_CONTACTS)
        }, enabled = !state.loading) { Text("Check contacts") }
        TextButton(onClick = model::backToChats) { Text("Skip") }
        if (state.contactResults.isEmpty() && !state.loading) Text("No Huddle users found in your contacts.")
        LazyColumn { items(state.contactResults, key = { it.id }) { user ->
            Row(Modifier.fillMaxWidth().clickable { model.startConversation(user) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                UserAvatar(user, 44.dp, true)
                Column(Modifier.weight(1f)) {
                    Text(user.displayName, style = MaterialTheme.typography.titleMedium)
                    Text("@${user.username}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { model.startConversation(user) }) { Text("Message") }
            }
        } }
    }
}

private fun readContactNumbers(context: android.content.Context): List<String> {
    val numbers = LinkedHashSet<String>()
    val projection = arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
    context.contentResolver.query(android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        projection, null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
        while (cursor.moveToNext() && numbers.size < 1000) {
            if (index >= 0) cursor.getString(index)?.let { raw ->
                val compact = raw.trim().replace(Regex("[\\s().-]"), "")
                if (Regex("^\\+[1-9]\\d{7,14}$").matches(compact)) numbers.add(compact)
            }
        }
    }
    return numbers.toList()
}

@Composable
internal fun Chats(state: HuddleState, model: HuddleViewModel) {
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
internal fun Search(state: HuddleState, model: HuddleViewModel) {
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

