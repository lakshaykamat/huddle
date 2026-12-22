package com.example.huddle.ui.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.huddle.HuddleState
import com.example.huddle.HuddleViewModel
import com.example.huddle.ThemeMode
import com.example.huddle.data.User
import com.example.huddle.ui.AvatarImagePreview
import com.example.huddle.ui.AvatarPresetChoices
import com.example.huddle.ui.UserAvatar
import com.example.huddle.ui.formatTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun presenceText(user: User?): String = when {
    user == null -> "Status unavailable"
    user.online -> "Online"
    user.lastSeen != null -> "Last seen " + formatTime(user.lastSeen)
    else -> "Offline"
}

@Composable
internal fun Profile(state: HuddleState, model: HuddleViewModel) {
    val user = state.profile ?: return
    val mine = user.id == state.user?.id
    var name by remember(user.id, user.displayName) { mutableStateOf(user.displayName) }
    var username by remember(user.id, user.username) { mutableStateOf(user.username) }
    var bio by remember(user.id, user.bio) { mutableStateOf(user.bio.orEmpty()) }
    var phone by remember(user.id, user.phoneNumber) { mutableStateOf(user.phoneNumber.orEmpty()) }
    var preset by remember(user.id, user.avatarPreset) { mutableIntStateOf(user.avatarPreset?.takeIf { it in 0..4 } ?: 0) }
    var pickedAvatar by remember(user.id) { mutableStateOf<Uri?>(null) }
    var uploadStartedWith by remember(user.id) { mutableStateOf<String?>(null) }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { pickedAvatar = it }
    LaunchedEffect(user.avatarFileId, state.loading) {
        if (uploadStartedWith != null && !state.loading && user.avatarFileId != uploadStartedWith) {
            pickedAvatar = null
            uploadStartedWith = null
        }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.border(2.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape).padding(4.dp)) {
                if (pickedAvatar == null) UserAvatar(user, 76.dp, true)
                else AvatarImagePreview(pickedAvatar!!, user, 76.dp)
            }
            Text(user.displayName, style = MaterialTheme.typography.titleLarge)
            Text("@" + user.username, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (mine) {
            HuddlePanel {
                Text("Profile picture", style = MaterialTheme.typography.titleMedium)
                AvatarPresetChoices(preset) { preset = it }
                OutlinedButton(onClick = {
                    avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, enabled = !state.loading, modifier = Modifier.fillMaxWidth()) { Text("Choose a photo") }
                if (pickedAvatar != null) {
                    Button(onClick = { uploadStartedWith = user.avatarFileId; model.uploadAvatar(pickedAvatar!!) },
                        enabled = !state.loading, modifier = Modifier.fillMaxWidth()) { Text("Upload photo") }
                    Text("Previewing your selected photo. JPEG, PNG, or WebP up to 5 MB.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (user.avatarFileId != null) {
                    TextButton(onClick = { model.removeAvatar(); pickedAvatar = null }, enabled = !state.loading) {
                        Text("Remove custom photo")
                    }
                    TextButton(onClick = { model.saveProfile(username, name, bio, preset, phone.trim()); pickedAvatar = null },
                        enabled = !state.loading) { Text("Use selected preset") }
                }
                if (state.transferring) {
                    LinearProgressIndicator(progress = { state.transferProgress }, modifier = Modifier.fillMaxWidth())
                    Text("Uploading profile picture… ${(state.transferProgress * 100).toInt()}%")
                }
            }
            HuddlePanel {
            OutlinedTextField(name, { if (it.length <= 80) name = it }, Modifier.fillMaxWidth(), label = { Text("Display name") })
            OutlinedTextField(username, { if (it.length <= 30) username = it.lowercase() }, Modifier.fillMaxWidth(),
                label = { Text("Username") }, singleLine = true,
                supportingText = { Text("3–30 letters, numbers, or underscores") })
            OutlinedTextField(bio, { if (it.length <= 300) bio = it }, Modifier.fillMaxWidth(), label = { Text("Bio") })
            OutlinedTextField(phone, { phone = it }, Modifier.fillMaxWidth(), label = { Text("Phone number (optional)") },
                placeholder = { Text("+14155552671") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                supportingText = { Text("International format. Clear the field to remove it.") },
                isError = phone.isNotBlank() && !Regex("^\\+[1-9]\\d{7,14}$").matches(phone.trim()))
            Button(onClick = { model.saveProfile(username, name, bio,
                preset.takeIf { user.avatarFileId == null && it != user.avatarPreset }, phone.trim()) },
                enabled = name.isNotBlank() && username.matches(Regex("[a-z0-9_]{3,30}")) &&
                    (phone.isBlank() || Regex("^\\+[1-9]\\d{7,14}$").matches(phone.trim())) && !state.loading &&
                    (username != user.username || name != user.displayName || bio != user.bio.orEmpty() ||
                        phone.trim() != user.phoneNumber.orEmpty() || (user.avatarFileId == null && preset != user.avatarPreset))) {
                Text("Save profile")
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
internal fun SettingsScreen(state: HuddleState, model: HuddleViewModel) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        HuddlePanel {
            Text("Appearance", style = MaterialTheme.typography.titleMedium)
            ThemeMode.entries.forEach { mode ->
                Row(
                    Modifier.fillMaxWidth().clickable { model.setTheme(mode) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = state.theme == mode, onClick = { model.setTheme(mode) })
                    Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }, Modifier.padding(start = 8.dp))
                }
            }
        }
        HuddlePanel {
            Text("Privacy", style = MaterialTheme.typography.titleMedium)
            Text("Manage people you have blocked.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = model::showPrivacy, modifier = Modifier.fillMaxWidth()) {
                Text("Blocked users")
            }
        }
        OutlinedButton(onClick = model::logout, modifier = Modifier.fillMaxWidth()) {
            Text("Sign out")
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
internal fun PrivacyScreen(state: HuddleState, model: HuddleViewModel) {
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

