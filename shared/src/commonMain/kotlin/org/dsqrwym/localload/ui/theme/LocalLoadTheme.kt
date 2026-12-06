package org.dsqrwym.localload.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import io.github.composefluent.FluentTheme
import io.github.composefluent.darkColors
import io.github.composefluent.lightColors
import org.dsqrwym.localload.storage.AppThemeMode

private val LocalLoadAccent = Color(0xFF0067C0)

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
    FluentTheme(colors = colors, content = content)
}
