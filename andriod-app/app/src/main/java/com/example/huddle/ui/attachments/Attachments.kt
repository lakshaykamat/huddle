package com.example.huddle.ui.attachments

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.media.MediaPlayer
import android.net.Uri
import android.provider.MediaStore
import android.os.ParcelFileDescriptor
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.example.huddle.HuddleState
import com.example.huddle.HuddleViewModel
import com.example.huddle.ui.HuddleGlyph
import com.example.huddle.ui.HuddleIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun AttachmentButtons(model: HuddleViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { model.selectAttachment(it) }
    }
    Row {
        IconButton(onClick = { picker.launch(arrayOf("image/*", "video/*", "application/pdf", "text/plain",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation")) }) {
            HuddleGlyph(HuddleIcon.Attach, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant, "Attach file")
        }
    }
}

@Composable
fun AttachmentPreview(state: HuddleState, model: HuddleViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selected = state.selectedAttachment
    val attachment = state.previewMessage?.attachment
    val uri = selected?.uri ?: state.previewFile?.let(Uri::fromFile)
    val mime = selected?.mimeType ?: attachment?.mimeType.orEmpty()
    val name = selected?.name ?: attachment?.name.orEmpty()
    var caption by remember(selected) { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(name, style = MaterialTheme.typography.titleLarge)
        if (state.transferring) {
            LinearProgressIndicator(progress = { state.transferProgress }, modifier = Modifier.fillMaxWidth())
            Text("${(state.transferProgress * 100).toInt()}%")
        }
        if (uri != null) {
            when {
                mime.startsWith("image/") -> ImagePreview(uri)
                mime.startsWith("video/") -> VideoPreview(uri)
                mime.startsWith("audio/") -> AudioPreview(uri)
                mime == "application/pdf" -> PdfPreview(uri)
                mime == "text/plain" -> TextPreview(uri)
                else -> Text("Document")
            }
        }
        if (selected != null) {
            OutlinedTextField(caption, { if (it.length <= 4000) caption = it }, Modifier.fillMaxWidth(),
                label = { Text("Caption (optional)") })
            Button(onClick = { model.sendAttachment(caption) }, enabled = !state.transferring) { Text("Send attachment") }
        } else if (state.previewFile != null && attachment != null) {
            val file = state.previewFile
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { saveToDownloads(context, file, name, mime) } }
                        Toast.makeText(context, if (result.isSuccess) "Saved to Downloads" else "Could not save file", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Save to Downloads") }
            }
            if (attachment.kind == "document") {
                TextButton(onClick = {
                    val content = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(content, mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { context.startActivity(intent) }.onFailure {
                        Toast.makeText(context, "No document viewer available", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Open document") }
            }
        } else if (!state.transferring && state.previewMessage != null) {
            TextButton(onClick = { model.previewAttachment(state.previewMessage) }) { Text("Retry download") }
        }
    }
}

@Composable
private fun PdfPreview(uri: Uri) {
    val context = LocalContext.current
    val bitmap = remember(uri) {
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    if (renderer.pageCount == 0) null else renderer.openPage(0).use { page ->
                        val width = 1000
                        val height = (width.toLong() * page.height / page.width).coerceIn(1, 1800).toInt()
                        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                            eraseColor(android.graphics.Color.WHITE)
                            page.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
        }.getOrNull()
    }
    if (bitmap != null) Image(bitmap.asImageBitmap(), "First page", Modifier.fillMaxWidth().heightIn(max = 500.dp).clip(MaterialTheme.shapes.large))
    else Text("PDF preview unavailable")
}

@Composable
private fun TextPreview(uri: Uri) {
    val context = LocalContext.current
    val text = remember(uri) {
        runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
            val chars = CharArray(4000)
            val count = reader.read(chars)
            if (count > 0) String(chars, 0, count) else ""
        } }.getOrNull()
    }
    Text(text ?: "Text preview unavailable")
}

@Composable
private fun ImagePreview(uri: Uri) {
    val context = LocalContext.current
    val bitmap = remember(uri) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull()
    }
    if (bitmap != null) Image(bitmap.asImageBitmap(), "Image preview", Modifier.fillMaxWidth().heightIn(max = 400.dp).clip(MaterialTheme.shapes.large))
    else Text("Image preview unavailable")
}

@Composable
private fun VideoPreview(uri: Uri) {
    AndroidView(factory = { context ->
        VideoView(context).apply {
            val controls = MediaController(context)
            controls.setAnchorView(this)
            setMediaController(controls)
            setVideoURI(uri)
            setOnPreparedListener { start() }
        }
    }, modifier = Modifier.fillMaxWidth().height(260.dp), onRelease = { it.stopPlayback() })
}

@Composable
private fun AudioPreview(uri: Uri) {
    val context = LocalContext.current
    var player by remember(uri) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(uri) { mutableStateOf(false) }
    DisposableEffect(uri) {
        val next = runCatching { MediaPlayer.create(context, uri) }.getOrNull()
        player = next
        next?.setOnCompletionListener { playing = false }
        onDispose { next?.release() }
    }
    Button(enabled = player != null, onClick = {
        val current = player ?: return@Button
        if (playing) current.pause() else current.start()
        playing = !playing
    }) { Text(if (playing) "Pause" else "Play voice note") }
}

private fun saveToDownloads(context: Context, file: File, name: String, mime: String) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, name)
        put(MediaStore.Downloads.MIME_TYPE, mime)
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
    try {
        requireNotNull(resolver.openOutputStream(uri)).use { output -> file.inputStream().use { it.copyTo(output) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
    } catch (error: Exception) {
        resolver.delete(uri, null, null)
        throw error
    }
}
