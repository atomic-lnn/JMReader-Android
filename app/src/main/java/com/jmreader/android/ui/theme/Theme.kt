package com.jmreader.android.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.jmreader.android.core.ThemePreference

data class JMColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val card: Color,
    val accent: Color,
    val accentForeground: Color,
    val starAccent: Color,
    val text: Color,
    val textDim: Color,
    val stroke: Color,
    val glassSurface: Color,
    val glassBorder: Color
) {
    fun cardBorder(): BorderStroke = BorderStroke(0.7.dpCompat, glassBorder)
}

private val LightJMColors = JMColors(
    isDark = false,
    background = Color(0xFFF7F7F9),
    surface = Color.White,
    card = Color(0xFFEFEFF2),
    accent = Color(0xFF17181C),
    accentForeground = Color.White,
    starAccent = Color(0xFFF28F0A),
    text = Color(0xFF17181C),
    textDim = Color(0xFF7D7F85),
    stroke = Color.Black.copy(alpha = 0.08f),
    glassSurface = Color.White.copy(alpha = 0.92f),
    glassBorder = Color.Black.copy(alpha = 0.09f)
)

private val DarkJMColors = JMColors(
    isDark = true,
    background = Color(0xFF0E0F12),
    surface = Color(0xFF1B1C21),
    card = Color(0xFF23242A),
    accent = Color(0xFFF5F5F7),
    accentForeground = Color(0xFF111216),
    starAccent = Color(0xFFFF9F0A),
    text = Color(0xFFF5F5F7),
    textDim = Color(0xFF8C8F98),
    stroke = Color.White.copy(alpha = 0.10f),
    glassSurface = Color(0xFF1B1C21).copy(alpha = 0.92f),
    glassBorder = Color.White.copy(alpha = 0.14f)
)

private val Number.dpCompat: androidx.compose.ui.unit.Dp
    get() = androidx.compose.ui.unit.Dp(this.toFloat())

val LocalJMColors = staticCompositionLocalOf { LightJMColors }

fun jmColorsFor(isDark: Boolean): JMColors = if (isDark) DarkJMColors else LightJMColors

@Composable
fun JMReaderTheme(
    preference: ThemePreference,
    content: @Composable () -> Unit
) {
    val isDark = when (preference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    val jm = jmColorsFor(isDark)
    val m3Scheme = if (isDark) {
        darkColorScheme(
            primary = jm.accent,
            onPrimary = jm.accentForeground,
            background = jm.background,
            onBackground = jm.text,
            surface = jm.surface,
            onSurface = jm.text,
            surfaceVariant = jm.card,
            onSurfaceVariant = jm.textDim
        )
    } else {
        lightColorScheme(
            primary = jm.accent,
            onPrimary = jm.accentForeground,
            background = jm.background,
            onBackground = jm.text,
            surface = jm.surface,
            onSurface = jm.text,
            surfaceVariant = jm.card,
            onSurfaceVariant = jm.textDim
        )
    }

    CompositionLocalProvider(LocalJMColors provides jm) {
        MaterialTheme(colorScheme = m3Scheme, content = content)
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.1f MB".format(mb)
    val gb = mb / 1024.0
    return "%.2f GB".format(gb)
}
