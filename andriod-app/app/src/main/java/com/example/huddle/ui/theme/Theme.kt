package com.example.huddle.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.huddle.ThemeMode

private val LightColors = lightColorScheme(
    primary = Lavender, onPrimary = Color.White,
    primaryContainer = Lilac, onPrimaryContainer = Ink,
    secondary = Color(0xFF65587E), onSecondary = Color.White,
    secondaryContainer = Mist, onSecondaryContainer = Ink,
    tertiary = Color(0xFF79566B), onTertiary = Color.White,
    background = Paper, onBackground = Ink,
    surface = Paper, onSurface = Ink,
    surfaceVariant = Mist, onSurfaceVariant = MutedInk,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Paper,
    surfaceContainer = Mist, surfaceContainerHigh = Color(0xFFECE8F1),
    surfaceContainerHighest = Lilac, outline = Color(0xFF827A8B), outlineVariant = Line,
    error = Color(0xFFB3261E), onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFC8B8EE), onPrimary = Color(0xFF302345),
    primaryContainer = Color(0xFF493B62), onPrimaryContainer = Color(0xFFF0E6FF),
    secondary = Color(0xFFC9BCE2), onSecondary = Color(0xFF322742),
    secondaryContainer = Color(0xFF383042), onSecondaryContainer = Color(0xFFEEE5F5),
    tertiary = Color(0xFFE7B7D1), onTertiary = Color(0xFF48283B),
    background = Color(0xFF19161F), onBackground = Color(0xFFF0EAF4),
    surface = Color(0xFF211D28), onSurface = Color(0xFFF0EAF4),
    surfaceVariant = Color(0xFF302A39), onSurfaceVariant = Color(0xFFCCC3D3),
    surfaceContainerLowest = Color(0xFF15121A), surfaceContainerLow = Color(0xFF211D28),
    surfaceContainer = Color(0xFF2A2532), surfaceContainerHigh = Color(0xFF332D3C),
    surfaceContainerHighest = Color(0xFF3D3548), outline = Color(0xFF998FA2),
    outlineVariant = Color(0xFF494151), error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val HuddleShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun HuddleTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = Typography, shapes = HuddleShapes, content = content
    )
}
