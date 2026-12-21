package com.example.huddle.data

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.LruCache
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import com.example.huddle.BuildConfig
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

class Repository private constructor(private val store: SessionStore) {
    private val messageImages = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val imageDownloads = Semaphore(3)

    suspend fun messageImage(context: Context, message: Message, fullSize: Boolean = false): Bitmap {
        val attachment = requireNotNull(message.attachment)
        require(attachment.kind == "image" && attachment.size <= AttachmentTransfer.MAX_BYTES)
        if (session == null) throw SessionExpired()
        val key = attachment.fileId + if (fullSize) ":full" else ":thumbnail"
        messageImages.get(key)?.let { return it }
        return imageDownloads.withPermit {
            messageImages.get(key)?.let { return@withPermit it }
            val currentSession = session ?: throw SessionExpired()
            val body = authorized { api.download(it, message.conversationId, message.id) }
            withContext(Dispatchers.IO) {
                val temp = File.createTempFile("chat-image-", ".tmp", context.cacheDir)
                try {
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
                                }
                            }
                        }
                    }
                    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(temp)) { decoder, info, _ ->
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
        .baseUrl(BuildConfig.BASE_URL)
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
    suspend fun avatar(userId: String, fileId: String): ByteArray {
        synchronized(avatarCache) { avatarCache[fileId]?.let { return it } }
        val bytes = authorized { api.avatar(it, userId).use { body -> body.bytes() } }
        synchronized(avatarCache) { avatarCache[fileId] = bytes }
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

    suspend fun download(context: Context, id: String, message: Message, progress: (Float) -> Unit) =
        authorized { auth ->
            AttachmentTransfer(context).save(api.download(auth, id, message.id), requireNotNull(message.attachment), progress)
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
        store.clear()
    }

    companion object {
        @Volatile private var instance: Repository? = null
        fun get(context: Context): Repository = instance ?: synchronized(this) {
            instance ?: Repository(SessionStore(context.applicationContext)).also { instance = it }
        }
    }
}

class SessionExpired : Exception("Your session expired. Please sign in again.")

