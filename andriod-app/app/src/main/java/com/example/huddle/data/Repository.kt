package com.example.huddle.data

import com.example.huddle.BuildConfig
import android.content.Context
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
    private val api = Retrofit.Builder()
        .baseUrl(BuildConfig.BASE_URL)
        .client(OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build())
        .addConverterFactory(GsonConverterFactory.create())
        .build().create(HuddleApi::class.java)
    private val refreshLock = Mutex()
    var session: Session? = store.read()
        private set

    private fun save(value: Session) {
        store.save(value)
        session = value
    }

    suspend fun login(identifier: String, password: String) = save(api.login(LoginRequest(identifier, password)))
    suspend fun register(username: String, name: String, password: String) =
        save(api.register(RegisterRequest(username, name, password)))
    suspend fun registerEmail(email: String, name: String, password: String, avatarPreset: Int) =
        save(api.register(RegisterRequest(null, name, password, email, avatarPreset)))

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
    suspend fun conversations() = authorized { api.conversations(it) }
    suspend fun createConversation(id: String) = authorized { api.createConversation(it, CreateConversation(id)) }
    suspend fun messages(id: String, before: String? = null) = authorized { api.messages(it, id, before) }
    suspend fun send(id: String, text: String, replyTo: String? = null, clientId: String? = null) =
        authorized { api.send(it, id, SendMessage(text, replyTo, clientId)) }
    suspend fun read(id: String, messageId: String) = authorized { api.read(it, id, ReadMessage(messageId)) }
    suspend fun edit(id: String, messageId: String, text: String) =
        authorized { api.edit(it, id, messageId, EditMessage(text)) }
    suspend fun remove(id: String, messageId: String) = authorized { api.remove(it, id, messageId) }
    suspend fun profile(id: String) = authorized { api.profile(it, id) }
    suspend fun updateProfile(name: String, bio: String) = authorized { api.updateProfile(it, UpdateProfile(name, bio)) }
    suspend fun registerDevice(token: String) = authorized { api.registerDevice(it, DeviceToken(token)) }
    suspend fun sync(id: String, since: String?, cursor: String?) = authorized { api.sync(it, id, since, cursor) }
    suspend fun preferences(id: String, muted: Boolean? = null, archived: Boolean? = null) =
        authorized { api.preferences(it, id, ConversationPreferences(muted, archived)) }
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

