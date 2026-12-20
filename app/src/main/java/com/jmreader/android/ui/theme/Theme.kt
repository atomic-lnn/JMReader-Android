package com.jmreader.android.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.jmreader.android.core.ThemePreference
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint

data class JMColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val card: Color,
    val accent: Color,
    val accentForeground: Color,
    val toggleTrackChecked: Color,
    val toggleTrackUnchecked: Color,
    val starAccent: Color,
    val text: Color,
    val textDim: Color,
    val stroke: Color,
    val glassSurface: Color,
    val glassTint: Color,
    val glassFallbackTint: Color,
    val glassBorder: Color,
    val glassRimTop: Color,
    val glassRimBottom: Color,
    val glassSheenTop: Color,
    val glassSheenBottom: Color,
    val activeThumb: Color,
    val activeThumbBorder: Color
) {
    fun cardBorder(): BorderStroke = BorderStroke(0.7.dp, stroke)

    fun glassRimBrush(): Brush = Brush.verticalGradient(
        colors = listOf(glassRimTop, glassBorder, glassRimBottom)
    )

    fun glassSheenBrush(): Brush = Brush.verticalGradient(
        colors = listOf(glassSheenTop, Color.Transparent, glassSheenBottom)
    )

    fun hazeStyle(): HazeStyle = HazeStyle(
        backgroundColor = background,
        tint = HazeTint(glassTint),
        blurRadius = 22.dp,
        noiseFactor = 0.04f,
        fallbackTint = HazeTint(glassFallbackTint)
    )
}

private val LightJMColors = JMColors(
    isDark = false,
    background = Color(0xFFE9E8E5),            // 柔和暖纸浅灰，护眼不刺眼并衬托液态玻璃高光
    surface = Color(0xFFF3F2F0),               // 柔和纸白卡片（非刺眼纯白）
    card = Color(0xFFDFDEDB),                  // 浅暖石占位/次级底面
    accent = Color(0xFF202125),                // 深炭墨强调色
    accentForeground = Color(0xFFF6F5F3),
    toggleTrackChecked = Color(0xFF2E3038),    // 浅色开关深墨黑轨道
    toggleTrackUnchecked = Color(0xFFCBC9C4),
    starAccent = Color(0xFFF28F0A),
    text = Color(0xFF202125),
    textDim = Color(0xFF636368),
    stroke = Color.Black.copy(alpha = 0.07f),
    glassSurface = Color(0xFFF7F6F3).copy(alpha = 0.78f),
    glassTint = Color(0xFFF7F6F4).copy(alpha = 0.56f),
    glassFallbackTint = Color(0xFFF3F2F0).copy(alpha = 0.88f),
    glassBorder = Color.White.copy(alpha = 0.55f),
    glassRimTop = Color.White.copy(alpha = 0.96f),
    glassRimBottom = Color.Black.copy(alpha = 0.09f),
    glassSheenTop = Color.White.copy(alpha = 0.36f),
    glassSheenBottom = Color.White.copy(alpha = 0.14f),
    activeThumb = Color.Black.copy(alpha = 0.085f),
    activeThumbBorder = Color.White.copy(alpha = 0.65f)
)

private val DarkJMColors = JMColors(
    isDark = true,
    background = Color(0xFF0E0F12),
    surface = Color(0xFF1C1D22),
    card = Color(0xFF25262C),
    accent = Color(0xFFF5F5F7),
    accentForeground = Color(0xFF111216),
    toggleTrackChecked = Color(0xFF70788A),    // 冷钛灰：与深灰关闭态和纯白滑块均有清晰反差
    toggleTrackUnchecked = Color(0xFF393B42),
    starAccent = Color(0xFFFF9F0A),
    text = Color(0xFFF5F5F7),
    textDim = Color(0xFFB0B2BA),
    stroke = Color.White.copy(alpha = 0.09f),
    glassSurface = Color(0xFF1C1E24).copy(alpha = 0.74f),
    glassTint = Color(0xFF1A1C22).copy(alpha = 0.56f),
    glassFallbackTint = Color(0xFF1C1D22).copy(alpha = 0.88f),
    glassBorder = Color.White.copy(alpha = 0.14f),
    glassRimTop = Color.White.copy(alpha = 0.34f),
    glassRimBottom = Color.White.copy(alpha = 0.08f),
    glassSheenTop = Color.White.copy(alpha = 0.14f),
    glassSheenBottom = Color.White.copy(alpha = 0.04f),
    activeThumb = Color.White.copy(alpha = 0.17f),
    activeThumbBorder = Color.White.copy(alpha = 0.16f)
)

val LocalJMColors = staticCompositionLocalOf { LightJMColors }

fun jmColorsFor(isDark: Boolean): JMColors = if (isDark) DarkJMColors else LightJMColors

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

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
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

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
