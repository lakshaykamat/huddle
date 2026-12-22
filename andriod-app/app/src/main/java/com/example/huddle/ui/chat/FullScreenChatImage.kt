package com.example.huddle.ui.chat

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.layout.onSizeChanged
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.huddle.data.Message
import com.example.huddle.data.Repository
import kotlinx.coroutines.CancellationException
import kotlin.math.abs

@Composable
fun FullScreenChatImage(message: Message, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var bitmap by remember(message.id) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(message.id) { mutableStateOf(false) }
    var attempt by remember(message.id) { mutableIntStateOf(0) }
    LaunchedEffect(message.id, attempt) {
        failed = false
        try {
            val repository = Repository.get(context)
            bitmap = repository.messageImage(context, message)
            bitmap = try {
                repository.messageImage(context, message, fullSize = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                bitmap
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
        }
        var scale by remember(message.id) { mutableFloatStateOf(1f) }
        var offset by remember(message.id) { mutableStateOf(Offset.Zero) }
        var viewport by remember { mutableStateOf(IntSize.Zero) }
        val image = bitmap
        fun bounded(value: Offset, zoom: Float): Offset {
            if (image == null || viewport.width == 0 || viewport.height == 0 || zoom <= 1f) return Offset.Zero
            val fit = minOf(viewport.width.toFloat() / image.width, viewport.height.toFloat() / image.height)
            val x = maxOf(0f, (image.width * fit * zoom - viewport.width) / 2f)
            val y = maxOf(0f, (image.height * fit * zoom - viewport.height) / 2f)
            return Offset(value.x.coerceIn(-x, x), value.y.coerceIn(-y, y))
        }
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            if (image != null) {
                Box(Modifier.fillMaxSize().onSizeChanged { viewport = it }
                    .pointerInput(image, viewport) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val next = (scale * zoom).coerceIn(1f, 5f)
                            offset = bounded(offset + pan, next)
                            scale = next
                        }
                    }.pointerInput(image, viewport) {
                        detectTapGestures(onDoubleTap = {
                            val next = if (abs(scale - 1f) < 0.01f) 2.5f else 1f
                            offset = Offset.Zero
                            scale = next
                        })
                    }, contentAlignment = Alignment.Center) {
                    Image(image.asImageBitmap(), message.attachment?.name ?: "Chat image",
                        Modifier.fillMaxSize().graphicsLayer {
                            scaleX = scale; scaleY = scale
                            translationX = offset.x; translationY = offset.y
                        }, contentScale = ContentScale.Fit)
                }
            } else if (failed) {
                TextButton(onClick = { attempt++ }) { Text("Image unavailable · Retry", color = Color.White) }
            } else CircularProgressIndicator(color = Color.White)
            Row(Modifier.align(Alignment.TopStart).displayCutoutPadding().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("✕", color = Color.White) }
                Text(message.attachment?.name.orEmpty(), color = Color.White, maxLines = 1)
            }
        }
    }
}
