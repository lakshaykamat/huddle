package com.example.huddle.notifications

import android.content.Context
import com.example.huddle.BuildConfig
import com.example.huddle.data.Repository
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

object DeviceRegistration {
    fun token(context: Context): String? =
        context.getSharedPreferences("fcm", Context.MODE_PRIVATE).getString("token", null)

    fun save(context: Context, token: String) {
        context.getSharedPreferences("fcm", Context.MODE_PRIVATE).edit().putString("token", token).apply()
    }

    fun obtain(context: Context, onToken: (String) -> Unit) {
        if (!BuildConfig.FIREBASE_CONFIGURED) return
        FirebaseMessaging.getInstance().token.addOnSuccessListener {
            save(context, it)
            onToken(it)
        }
    }
}

class HuddleMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        DeviceRegistration.save(this, token)
        val repository = Repository.get(this)
        if (repository.session != null) runBlocking {
            // Registration is retried when the signed-in app next enters the foreground.
            withTimeoutOrNull(10_000) { runCatching { repository.registerDevice(token) } }
        }
    }
}
