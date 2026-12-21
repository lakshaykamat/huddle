package com.example.huddle.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun AuthJourney(
    loading: Boolean,
    register: (String, String, Int, String?) -> Unit,
    login: (String, String) -> Unit,
    error: String? = null
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    var signingUp by rememberSaveable { mutableStateOf(false) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var preset by rememberSaveable { mutableIntStateOf((0..4).random()) }
    var phone by rememberSaveable { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    fun back() {
        if (step > 0) { step--; visible = false }
        else if (signingUp) { signingUp = false; password = "" }
    }
    BackHandler(enabled = !loading && (step > 0 || signingUp)) { back() }
    val bounce = remember { Animatable(0.88f) }
    LaunchedEffect(signingUp, step) {
        if (reducedMotion) bounce.snapTo(1f) else {
            bounce.snapTo(0.88f)
            bounce.animateTo(1f, spring(dampingRatio = 0.55f))
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0 || signingUp) {
                IconButton(onClick = { back() }, enabled = !loading) {
                    HuddleGlyph(HuddleIcon.Back, description = "Back")
                }
            }
            Spacer(Modifier.weight(1f))
            Text(if (signingUp) "${step + 1} of 4" else "${step + 1} of 2",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            HuddleLogo(Modifier.size(100.dp).graphicsLayer {
                scaleX = bounce.value
                scaleY = bounce.value
            })
        }
        Spacer(Modifier.height(20.dp))
        AnimatedContent(targetState = signingUp to step, modifier = Modifier.fillMaxWidth(),
            transitionSpec = { if (reducedMotion) fadeIn() togetherWith fadeOut()
                else (slideInHorizontally { it / 6 } + fadeIn()) togetherWith fadeOut() },
            label = "Account step") { (registering, page) ->
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                val title = when {
                    page == 0 && registering -> "Create your account"
                    page == 0 -> "Welcome to Huddle"
                    page == 1 && registering -> "Set your password"
                    page == 1 -> "Enter your password"
                    page == 2 -> "Make it yours"
                    else -> "Find your people"
                }
                val subtitle = when {
                    page == 0 && registering -> "Start with your email address."
                    page == 0 -> "Sign in to continue your conversations."
                    page == 1 && registering -> "Choose a password with at least 8 characters."
                    page == 1 -> "Use the password for your account."
                    page == 2 -> "Choose a Huddle picture. You can set your display name later."
                    else -> "Add your phone number so people who know you can find you. This is optional."
                }
                Text(title, style = MaterialTheme.typography.headlineLarge)
                Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when (page) {
                    0 -> OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(),
                        label = { Text("Email") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        isError = email.isNotBlank() && !android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches(),
                        supportingText = { if (email.isNotBlank() && !android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()) Text("Enter a valid email address") })
                    1 -> OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(),
                        label = { Text("Password") }, singleLine = true,
                        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = { TextButton(onClick = { visible = !visible }) { Text(if (visible) "Hide" else "Show") } })
                    2 -> {
                        Text("Profile picture", style = MaterialTheme.typography.titleMedium)
                        AvatarPresetChoices(preset) { preset = it }
                    }
                    3 -> OutlinedTextField(phone, { phone = it }, Modifier.fillMaxWidth(),
                        label = { Text("Phone number (optional)") }, singleLine = true,
                        placeholder = { Text("+14155552671") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        supportingText = { Text("Use international format, including + and country code") },
                        isError = phone.isNotBlank() && !Regex("^\\+[1-9]\\d{7,14}$").matches(phone.trim()))
                }
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { contentDescription = "Account error: $error" })
                val validEmail = android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
                val canContinue = when (page) {
                    0 -> validEmail
                    1 -> if (registering) password.length in 8..128 else password.isNotBlank()
                    2 -> true
                    else -> phone.isBlank() || Regex("^\\+[1-9]\\d{7,14}$").matches(phone.trim())
                }
                Button(onClick = {
                    when {
                        page == 0 -> step = 1
                        page == 1 && registering -> { step = 2; visible = false }
                        page == 1 -> login(email.trim(), password)
                        page == 2 && registering -> step = 3
                        else -> register(email.trim(), password, preset, phone.trim().takeIf(String::isNotEmpty))
                    }
                }, modifier = Modifier.fillMaxWidth(), enabled = canContinue && !loading) {
                    Text(if (page == 0 || (page == 1 && registering) || (page == 2 && registering)) "Continue"
                        else if (registering) "Create account" else "Sign in")
                }
            }
        }
        TextButton(onClick = {
            signingUp = !signingUp
            step = 0
            password = ""
            visible = false
            preset = (0..4).random()
        }, enabled = !loading, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(if (signingUp) "Already have an account? Sign in" else "Create an account")
        }
    }
}
