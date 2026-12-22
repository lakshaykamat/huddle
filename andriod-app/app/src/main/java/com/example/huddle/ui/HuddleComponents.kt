package com.example.huddle.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import android.graphics.BitmapFactory
import com.example.huddle.data.Repository
import com.example.huddle.data.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class HuddleIcon(val image: ImageVector) {
    Back(Icons.AutoMirrored.Outlined.ArrowBack),
    Search(Icons.Outlined.Search),
    More(Icons.Outlined.MoreVert),
    Send(Icons.AutoMirrored.Filled.Send),
    Attach(Icons.Outlined.AttachFile),
    Mic(Icons.Outlined.Mic),
    Chats(Icons.Outlined.ChatBubbleOutline),
    Profile(Icons.Outlined.PersonOutline),
    Settings(Icons.Outlined.Settings)
}

@Composable
internal fun HuddleGlyph(icon: HuddleIcon, modifier: Modifier = Modifier.size(24.dp),
    color: Color = MaterialTheme.colorScheme.onSurface, description: String? = null) {
    Icon(imageVector = icon.image, contentDescription = description, modifier = modifier, tint = color)
}

@Composable
internal fun UserAvatar(user: User?, size: Dp = 44.dp, showPresence: Boolean = false) {
    val context = LocalContext.current
    val custom by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, user?.id, user?.avatarFileId) {
        val id = user?.id
        val fileId = user?.avatarFileId
        value = if (id == null || fileId == null) null else runCatching {
            withContext(Dispatchers.IO) {
                val bytes = Repository.get(context).avatar(context, id, fileId)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }.getOrNull()
    }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (custom == null) Portrait(user, Modifier.size(size))
        else Image(custom!!, contentDescription = "Profile picture of ${user?.displayName.orEmpty()}",
            modifier = Modifier.size(size).clip(CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        if (showPresence && user?.online == true) {
            Box(Modifier.align(Alignment.BottomEnd).offset(x = 1.dp, y = 1.dp).size(14.dp)
                .background(Color(0xFF34865C), CircleShape)
                .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape))
        }
    }
}

@Composable
internal fun AvatarPresetChoices(selectedPreset: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        (0..4).forEach { choice ->
            Surface(onClick = { onSelect(choice) }, shape = CircleShape,
                modifier = Modifier.semantics {
                    contentDescription = "Profile picture ${choice + 1}"
                    this.selected = selectedPreset == choice
                },
                border = BorderStroke(2.dp, if (selectedPreset == choice) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant),
                color = MaterialTheme.colorScheme.surface) {
                Box(Modifier.padding(3.dp)) { Portrait(null, Modifier.size(42.dp), choice) }
            }
        }
    }
}

@Composable
internal fun AvatarImagePreview(uri: android.net.Uri, user: User?, size: Dp) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
                val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 512)
                val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                resolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, options) }
            }.getOrNull()
        }
    }
    if (bitmap == null) Portrait(user, Modifier.size(size))
    else Image(bitmap!!.asImageBitmap(), "Selected profile picture", Modifier.size(size).clip(CircleShape),
        contentScale = ContentScale.Crop)
}
