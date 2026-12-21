package com.example.huddle.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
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

internal enum class HuddleIcon(val path: String) {
    Back("M20 12H4 M11 5L4 12L11 19"),
    Search("M16.5 16.5L21 21 M18 10.5A7.5 7.5 0 1 1 3 10.5A7.5 7.5 0 1 1 18 10.5"),
    More("M12 5L12 5.2 M12 12L12 12.2 M12 19L12 19.2"),
    Send("M3 3L21 12L3 21L7 12L3 3 M7 12H21"),
    Attach("M8 12L15 5A4 4 0 0 1 21 11L11 21A6 6 0 0 1 3 13L13 3 M7 15L16 6"),
    Mic("M9 5A3 3 0 0 1 15 5V12A3 3 0 0 1 9 12Z M6 11V12A6 6 0 0 0 18 12V11 M12 18V22 M8 22H16"),
    Bear("M5 8C1 5 4 1 8 4C10 3 14 3 16 4C20 1 23 5 19 8C22 14 18 20 10 20L5 22L6 18C2 15 2 11 5 8Z M7 11Q8.5 9 10 11 M14 11Q15.5 9 17 11 M10 14Q12 16 14 14 M12 13V14")
}

@Composable
internal fun HuddleGlyph(icon: HuddleIcon, modifier: Modifier = Modifier.size(24.dp),
    color: Color = MaterialTheme.colorScheme.onSurface, description: String? = null) {
    val path = remember(icon) { PathParser().parsePathString(icon.path).toPath() }
    val accessible = if (description == null) modifier else modifier.semantics { contentDescription = description }
    Canvas(accessible) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            drawPath(path, color, style = Stroke(width = if (icon == HuddleIcon.More) 3f else 1.8f,
                cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun UserAvatar(user: User?, size: Dp = 44.dp, showPresence: Boolean = false) {
    val context = LocalContext.current
    val custom by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, user?.id, user?.avatarFileId) {
        val id = user?.id
        val fileId = user?.avatarFileId
        value = if (id == null || fileId == null) null else runCatching {
            withContext(Dispatchers.IO) {
                val bytes = Repository.get(context).avatar(id, fileId)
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
