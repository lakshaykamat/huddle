package com.example.huddle

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.huddle.ui.HuddleApp
import com.example.huddle.ui.theme.HuddleTheme

class MainActivity : ComponentActivity() {
    private val model: HuddleViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openNotification(intent)
        setContent {
            val state by model.state.collectAsState()
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
            LaunchedEffect(state.user?.id) {
                val preferences = getSharedPreferences("notifications", MODE_PRIVATE)
                if (state.user != null && BuildConfig.FIREBASE_CONFIGURED && Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                    !preferences.getBoolean("asked", false)) {
                    preferences.edit().putBoolean("asked", true).apply()
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            HuddleTheme(mode = state.theme) { HuddleApp(model) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openNotification(intent)
    }

    private fun openNotification(intent: Intent?) {
        intent?.getStringExtra("conversationId")?.takeIf { it.matches(Regex("[a-fA-F0-9]{24}")) }?.let {
            model.openFromNotification(it)
            intent.removeExtra("conversationId")
        }
    }

    override fun onStart() {
        super.onStart()
        model.onForeground()
    }

    override fun onStop() {
        model.onBackground()
        super.onStop()
    }
}

