package com.example.huddle.data

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.LruCache
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

class Repository private constructor(private val context: Context, private val store: SessionStore) {
    private val messageImages = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val imageDownloads = Semaphore(3)

    private fun diskImage(context: Context, key: String): File {
        val name = java.security.MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(context.cacheDir, "huddle-images"), name)
    }

    suspend fun messageImage(context: Context, message: Message, fullSize: Boolean = false,
        progress: (Float) -> Unit = {}): Bitmap {
        val attachment = requireNotNull(message.attachment)
        require(attachment.kind == "image" && attachment.size <= AttachmentTransfer.MAX_BYTES)
        if (session == null) throw SessionExpired()
        val key = "${attachment.fileId}:${if (fullSize) "full" else "thumbnail"}"
        messageImages.get(key)?.let { return it }
        return imageDownloads.withPermit {
            messageImages.get(key)?.let { return@withPermit it }
            val currentSession = session ?: throw SessionExpired()
            withContext(Dispatchers.IO) {
                val cached = diskImage(context, key)
                val temp = File.createTempFile("chat-image-", ".tmp", context.cacheDir)
                try {
                    if (cached.isFile) progress(1f)
                    if (!cached.isFile) {
                        val body = authorized { api.download(it, message.conversationId, message.id) }
                        body.use { response ->
                            response.byteStream().use { input ->
                                temp.outputStream().use { output ->
                                    val buffer = ByteArray(8192)
                                    var total = 0L
                                    while (true) {
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        total += count
                                        require(total <= AttachmentTransfer.MAX_BYTES)
                                        output.write(buffer, 0, count)
                                        if (attachment.size > 0) progress((total.toFloat() / attachment.size).coerceIn(0f, 1f))
                                    }
                                }
                            }
                        }
                        cached.parentFile?.mkdirs()
                        if (!temp.renameTo(cached)) temp.copyTo(cached, overwrite = true)
                    }
                    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(cached)) { decoder, info, _ ->
                        val width = info.size.width
                        val height = info.size.height
                        val target = if (fullSize) 2560f else 1024f
                        val scale = minOf(1f, target / maxOf(width, height))
                        decoder.setTargetSize(maxOf(1, (width * scale).toInt()), maxOf(1, (height * scale).toInt()))
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                    if (session == currentSession) messageImages.put(key, bitmap)
                    bitmap
                } finally {
                    temp.delete()
                }
            }
        }
    }
    private val api = Retrofit.Builder()
        .baseUrl(BackendConfig.baseUrl)
        .client(OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build())
        .addConverterFactory(GsonConverterFactory.create())
        .build().create(HuddleApi::class.java)
    private val refreshLock = Mutex()
    private val avatarCache = object : LinkedHashMap<String, ByteArray>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > 100
    }
    var session: Session? = store.read()
        private set

    private fun save(value: Session) {
        store.save(value)
        session = value
    }

    suspend fun login(email: String, password: String) = save(api.login(LoginRequest(email.trim(), password)))
    suspend fun registerEmail(email: String, password: String, avatarPreset: Int, phoneNumber: String?) =
        save(api.register(RegisterRequest(email.trim(), password, avatarPreset, phoneNumber?.trim()?.takeIf(String::isNotEmpty))))

    suspend fun refreshToken(previous: String): String = refreshLock.withLock {
        val current = session ?: throw SessionExpired()
        if (current.accessToken != previous) return@withLock current.accessToken
        try {
            val updated = api.refresh(RefreshRequest(current.refreshToken))
            if (session != current) throw SessionExpired()
            save(updated)
            updated.accessToken
        } catch (error: HttpException) {
            if (error.code() == 401) {
                clear()
                throw SessionExpired()
            }
            throw error
        }
    }

    private suspend fun <T> authorized(call: suspend (String) -> T): T {
        val token = session?.accessToken ?: throw SessionExpired()
        return try {
            call("Bearer " + token)
        } catch (error: HttpException) {
            if (error.code() != 401) throw error
            call("Bearer " + refreshToken(token))
        }
    }

    suspend fun me() = authorized { api.me(it) }
    suspend fun search(query: String) = authorized { api.search(it, query) }
    suspend fun matchContacts(phoneNumbers: List<String>) = authorized { api.matchContacts(it, MatchContactsRequest(phoneNumbers)) }
    suspend fun conversations() = authorized { api.conversations(it) }
    suspend fun createConversation(id: String) = authorized { api.createConversation(it, CreateConversation(id)) }
    suspend fun messages(id: String, before: String? = null) = authorized { api.messages(it, id, before) }
    suspend fun searchMessages(id: String, query: String, before: String? = null) =
        authorized { api.searchMessages(it, id, query, before) }
    suspend fun messageContext(id: String, messageId: String) = authorized { api.messageContext(it, id, messageId) }
    suspend fun send(id: String, text: String, replyTo: String? = null, clientId: String? = null) =
        authorized { api.send(it, id, SendMessage(text, replyTo, clientId)) }
    suspend fun read(id: String, messageId: String) = authorized { api.read(it, id, ReadMessage(messageId)) }
    suspend fun react(id: String, messageId: String, emoji: String) =
        authorized { api.react(it, id, messageId, ToggleReaction(emoji)) }
    suspend fun forward(sourceId: String, messageId: String, targetId: String) =
        authorized { api.forward(it, sourceId, messageId, ForwardMessage(targetId)) }
    suspend fun edit(id: String, messageId: String, text: String) =
        authorized { api.edit(it, id, messageId, EditMessage(text)) }
    suspend fun remove(id: String, messageId: String) = authorized { api.remove(it, id, messageId) }
    suspend fun profile(id: String) = authorized { api.profile(it, id) }
    suspend fun updateProfile(username: String, name: String, bio: String, avatarPreset: Int?, phoneNumber: String?) = authorized {
        api.updateProfile(it, UpdateProfile(username, name, bio, avatarPreset, phoneNumber))
    }
    suspend fun uploadAvatar(context: Context, uri: Uri, progress: (Float) -> Unit) = authorized { auth ->
        val file = AttachmentTransfer(context).describe(uri)
        require(file.mimeType in setOf("image/jpeg", "image/png", "image/webp")) { "Choose a JPEG, PNG, or WebP image" }
        require(file.size <= 5L * 1024 * 1024) { "Profile pictures must be 5 MB or smaller" }
        api.uploadAvatar(auth, AttachmentTransfer(context).part(file, progress))
    }
    suspend fun removeAvatar() = authorized { api.removeAvatar(it) }
    suspend fun avatar(context: Context, userId: String, fileId: String): ByteArray {
        val key = "avatar:$userId:$fileId"
        synchronized(avatarCache) { avatarCache[key]?.let { return it } }
        val file = diskImage(context, key)
        val bytes = if (file.isFile) withContext(Dispatchers.IO) { file.readBytes() } else {
            val downloaded = authorized { api.avatar(it, userId).use { body -> body.bytes() } }
            withContext(Dispatchers.IO) {
                file.parentFile?.mkdirs()
                val temp = File.createTempFile("avatar-", ".tmp", context.cacheDir)
                try { temp.writeBytes(downloaded); if (!temp.renameTo(file)) temp.copyTo(file, overwrite = true) }
                finally { temp.delete() }
            }
            downloaded
        }
        synchronized(avatarCache) { avatarCache[key] = bytes }
        return bytes
    }
    suspend fun registerDevice(token: String) = authorized { api.registerDevice(it, DeviceToken(token)) }
    suspend fun sync(id: String, since: String?, cursor: String?) = authorized { api.sync(it, id, since, cursor) }
    suspend fun preferences(id: String, muteForMinutes: Int? = null, archived: Boolean? = null) =
        authorized { api.preferences(it, id, ConversationPreferences(muteForMinutes, archived)) }
    suspend fun blocked() = authorized { api.blocked(it) }
    suspend fun block(id: String) = authorized { api.block(it, id) }
    suspend fun unblock(id: String) = authorized { api.unblock(it, id) }
    suspend fun deleteAccount(password: String) = authorized { api.deleteAccount(it, DeleteAccount(password)) }

    suspend fun upload(context: Context, id: String, file: SelectedAttachment, text: String, replyTo: String?, clientId: String?,
        progress: (Float) -> Unit): Message {
        val transfer = AttachmentTransfer(context)
        val part = transfer.part(file, progress)
        val plain = "text/plain".toMediaType()
        return authorized { api.upload(it, id, part, text.takeIf(String::isNotBlank)?.toRequestBody(plain),
            replyTo?.toRequestBody(plain), clientId?.toRequestBody(plain)) }
    }

    suspend fun download(context: Context, id: String, message: Message, progress: (Float) -> Unit): File {
        val attachment = requireNotNull(message.attachment)
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(attachment.fileId.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val extension = attachment.name.substringAfterLast('.', "").takeIf { it.matches(Regex("[a-zA-Z0-9]{1,8}")) }
        val directory = File(context.cacheDir, "attachments").apply { mkdirs() }
        val cached = File(directory, digest + (extension?.let { ".$it" } ?: ""))
        if (cached.isFile && cached.length() == attachment.size) {
            progress(1f)
            return cached
        }
        return authorized { auth ->
            val downloaded = AttachmentTransfer(context).save(api.download(auth, id, message.id), attachment, progress)
            if (!downloaded.renameTo(cached)) downloaded.copyTo(cached, overwrite = true).also { downloaded.delete() }
            cached
        }
    }

    suspend fun logout(deviceToken: String? = null) {
        val current = session
        clear()
        if (current != null) {
            if (deviceToken != null) try {
                api.unregisterDevice("Bearer " + current.accessToken, DeviceToken(deviceToken))
            } catch (_: Exception) { }
            api.logout(RefreshRequest(current.refreshToken))
        }
    }

    fun clear() {
        session = null
        messageImages.evictAll()
        File(context.cacheDir, "huddle-images").deleteRecursively()
        store.clear()
    }

    companion object {
        @Volatile private var instance: Repository? = null
        fun get(context: Context): Repository = instance ?: synchronized(this) {
            instance ?: Repository(context.applicationContext, SessionStore(context.applicationContext)).also { instance = it }
        }
    }
}

class SessionExpired : Exception("Your session expired. Please sign in again.")

