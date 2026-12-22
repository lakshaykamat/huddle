package com.example.huddle.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.File
import java.util.UUID

data class SelectedAttachment(val uri: Uri, val name: String, val mimeType: String, val size: Long)

class AttachmentTransfer(private val context: Context) {
    fun describe(uri: Uri, mimeOverride: String? = null): SelectedAttachment {
        val resolver = context.contentResolver
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "attachment"
        var size = -1L
        if (uri.scheme == "file") {
            val file = File(requireNotNull(uri.path))
            name = file.name
            size = file.length()
        } else {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) {
                    if (!it.isNull(0)) name = it.getString(0)
                    if (!it.isNull(1)) size = it.getLong(1)
                }
            }
        }
        return SelectedAttachment(uri, name, mimeOverride ?: resolver.getType(uri) ?: "application/octet-stream", size)
    }

    fun part(file: SelectedAttachment, progress: (Float) -> Unit): MultipartBody.Part {
        require(file.size <= MAX_BYTES) { "File exceeds 25 MB" }
        val body = object : RequestBody() {
            override fun contentType() = file.mimeType.toMediaType()
            override fun contentLength() = file.size
            override fun writeTo(sink: BufferedSink) {
                val input = context.contentResolver.openInputStream(file.uri) ?: error("Cannot open file")
                input.use {
                    val buffer = ByteArray(8192)
                    var sent = 0L
                    while (true) {
                        val count = it.read(buffer)
                        if (count < 0) break
                        sent += count
                        require(sent <= MAX_BYTES) { "File exceeds 25 MB" }
                        sink.write(buffer, 0, count)
                        if (file.size > 0) progress((sent.toFloat() / file.size).coerceIn(0f, 1f))
                    }
                }
            }
        }
        return MultipartBody.Part.createFormData("file", file.name, body)
    }

    suspend fun save(body: okhttp3.ResponseBody, attachment: Attachment, progress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val directory = File(context.cacheDir, "attachments").apply { mkdirs() }
            val extension = attachment.name.substringAfterLast('.', "").takeIf { it.matches(Regex("[a-zA-Z0-9]{1,8}")) }
            val file = File(directory, UUID.randomUUID().toString() + (extension?.let { ".$it" } ?: ""))
            try {
                body.use {
                    it.byteStream().use { input ->
                        file.outputStream().use { output ->
                            val buffer = ByteArray(8192)
                            var received = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                require(received + count <= MAX_BYTES) { "File exceeds 25 MB" }
                                output.write(buffer, 0, count)
                                received += count
                                if (attachment.size > 0) progress((received.toFloat() / attachment.size).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                file
            } catch (error: Exception) {
                file.delete()
                throw error
            }
        }

    companion object { const val MAX_BYTES = 25L * 1024 * 1024 }
}
