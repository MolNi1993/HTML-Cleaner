package app.htmlcleaner.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.htmlcleaner.core.ThemeMode

private val Light = lightColorScheme(
    primary = Color(0xFF1E40AF), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE4FF), onPrimaryContainer = Color(0xFF001550),
    secondary = Color(0xFF0E7490), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDEFF7), onSecondaryContainer = Color(0xFF002025),
    tertiary = Color(0xFFC2410C), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDBCC), onTertiaryContainer = Color(0xFF370E00),
    background = Color(0xFFFBFCFF), surface = Color(0xFFFBFCFF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFB5C4FF), onPrimary = Color(0xFF00257A),
    primaryContainer = Color(0xFF1E3A8A), onPrimaryContainer = Color(0xFFDCE4FF),
    secondary = Color(0xFF7FD3E8), onSecondary = Color(0xFF00363F),
    secondaryContainer = Color(0xFF004E5B), onSecondaryContainer = Color(0xFFCDEFF7),
    tertiary = Color(0xFFFFB597), onTertiary = Color(0xFF5A1B00),
    background = Color(0xFF111318), surface = Color(0xFF111318),
)

@Composable
fun HtmlCleanerTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
    val ctx = LocalContext.current
    val scheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else if (dark) Dark else Light
    MaterialTheme(colorScheme = scheme, content = content)
}
