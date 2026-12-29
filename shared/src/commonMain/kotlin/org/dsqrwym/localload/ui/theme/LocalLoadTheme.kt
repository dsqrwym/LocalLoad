package org.dsqrwym.localload.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import io.github.composefluent.FluentTheme
import io.github.composefluent.darkColors
import io.github.composefluent.lightColors
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.ic_localload
import org.dsqrwym.localload.shared.resources.jetbrains_mono_regular
import org.dsqrwym.localload.storage.AppThemeMode
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.painterResource

private val LocalLoadAccent = Color(0xFF0067C0)

internal val LocalMonospaceFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Monospace }

@Composable
fun rememberAppIconPainter(): Painter = painterResource(Res.drawable.ic_localload)

object ChartColors {
    val Rps = Color(0xFF0078D4)
    val P50 = Color(0xFF107C10)
    val P95 = Color(0xFFD83B01)
    val P99 = Color(0xFFC50F1F)
    val Baseline = Color(0xFF6B69D6)
    val Current = Color(0xFF0099BC)
}

@Composable
fun LocalLoadTheme(
    themeMode: AppThemeMode,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    val colors = if (isDark) darkColors(accent = LocalLoadAccent) else lightColors(accent = LocalLoadAccent)
    val monoFont = Font(Res.font.jetbrains_mono_regular, weight = FontWeight.Normal)
    val monoFontFamily = remember(monoFont) { FontFamily(monoFont) }
    CompositionLocalProvider(LocalMonospaceFontFamily provides monoFontFamily) {
        FluentTheme(colors = colors, content = content)
    }
}
