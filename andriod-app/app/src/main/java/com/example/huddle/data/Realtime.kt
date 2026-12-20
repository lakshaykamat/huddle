package com.example.huddle.data

import android.os.Handler
import android.os.Looper
import com.example.huddle.BuildConfig
import com.google.gson.Gson
import io.socket.client.IO
import io.socket.client.Socket
import org.json.JSONObject

class Realtime(
    private val onConnected: () -> Unit,
    private val onDisconnected: () -> Unit,
    private val onExpired: (String) -> Unit,
    private val onMessage: (Message) -> Unit,
    private val onUpdated: (Message) -> Unit,
    private val onRead: (ReadEvent) -> Unit,
    private val onTyping: (TypingEvent) -> Unit,
    private val onPresence: (PresenceEvent) -> Unit,
    private val onProfile: (User) -> Unit,
    private val onPrivacy: (PrivacyEvent) -> Unit,
    private val onPreferences: (Conversation) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val gson = Gson()
    private var socket: Socket? = null

    fun connect(token: String) {
        close()
        val options = IO.Options.builder()
            .setForceNew(true)
            .setAuth(mapOf("token" to token))
            .build()
        val client = IO.socket(BuildConfig.BASE_URL, options)
        socket = client
        fun dispatch(action: () -> Unit) {
            main.post { if (socket === client) action() }
        }
        client.on(Socket.EVENT_CONNECT) { dispatch(onConnected) }
        client.on(Socket.EVENT_DISCONNECT) { args ->
            dispatch {
                onDisconnected()
                if (args.firstOrNull() == "io server disconnect") onExpired(token)
            }
        }
        client.on(Socket.EVENT_CONNECT_ERROR) { args ->
            dispatch {
                onDisconnected()
                if (args.firstOrNull().toString().contains("Unauthorized", ignoreCase = true)) onExpired(token)
            }
        }
        fun <T> listen(event: String, type: Class<T>, receive: (T) -> Unit) {
            client.on(event) { args ->
            val json = args.firstOrNull() as? JSONObject
            if (json != null) {
                val value = runCatching { gson.fromJson(json.toString(), type) }.getOrNull()
                if (value != null) dispatch { receive(value) }
            }
            }
        }
        listen("message:new", Message::class.java, onMessage)
        listen("message:updated", Message::class.java, onUpdated)
        listen("conversation:read", ReadEvent::class.java, onRead)
        listen("conversation:typing", TypingEvent::class.java, onTyping)
        listen("user:presence", PresenceEvent::class.java, onPresence)
        listen("user:updated", User::class.java, onProfile)
        listen("privacy:changed", PrivacyEvent::class.java, onPrivacy)
        listen("account:deleted", PrivacyEvent::class.java, onPrivacy)
        listen("conversation:preferences", Conversation::class.java, onPreferences)
        client.connect()
    }

    fun typing(conversationId: String, typing: Boolean) {
        val client = socket ?: return
        if (client.connected()) client.emit("conversation:typing",
            JSONObject().put("conversationId", conversationId).put("typing", typing))
    }

    fun close() {
        val client = socket
        socket = null
        client?.off()
        client?.disconnect()
    }
}

