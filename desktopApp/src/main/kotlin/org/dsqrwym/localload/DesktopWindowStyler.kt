package org.dsqrwym.localload

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.awt.ComposeWindow
import org.dsqrwym.localload.storage.AppThemeMode
import java.awt.Color
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

private val DARK_BG = Color(0x20, 0x20, 0x20)
private val LIGHT_BG = Color(0xF3, 0xF3, 0xF3)

// Win32 DWM attributes (COLORREF is 0x00BBGGRR; both gray values are symmetric).
private const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20
private const val DWMWA_CAPTION_COLOR = 35
private const val DWMWA_TEXT_COLOR = 36
private const val DARK_CAPTION_COLORREF = 0x00202020
private const val LIGHT_CAPTION_COLORREF = 0x00F3F3F3
private const val DARK_TEXT_COLORREF = 0x00FFFFFF
private const val LIGHT_TEXT_COLORREF = 0x001A1A1A
private const val INT_BYTE_SIZE = 4

private val osNameLower: String = System.getProperty("os.name").orEmpty().lowercase()

private val dwmSetWindowAttribute: MethodHandle? by lazy {
    if (!osNameLower.startsWith("windows")) return@lazy null
    try {
        val linker = Linker.nativeLinker()
        val dwmapi = SymbolLookup.libraryLookup("dwmapi", Arena.global())
        val symbol = dwmapi.find("DwmSetWindowAttribute").orElse(null) ?: return@lazy null
        linker.downcallHandle(
            symbol,
            FunctionDescriptor.of(
                ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS,
                ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS,
                ValueLayout.JAVA_INT,
            ),
        )
    } catch (_: Throwable) {
        null
    }
}

@Composable
internal fun SyncDesktopWindowTheme(
    window: ComposeWindow,
    themeMode: AppThemeMode,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    val latestIsDark = rememberUpdatedState(isDark)

    SideEffect {
        window.applyNativeWindowTheme(isDark)
    }

    DisposableEffect(window) {
        val listener = object : WindowAdapter() {
            override fun windowOpened(e: WindowEvent?) {
                window.applyNativeWindowTheme(latestIsDark.value)
            }
        }
        window.addWindowListener(listener)
        onDispose {
            window.removeWindowListener(listener)
        }
    }
}

private fun ComposeWindow.applyNativeWindowTheme(isDark: Boolean) {
    val bg = if (isDark) DARK_BG else LIGHT_BG
    background = bg
    contentPane.background = bg

    when {
        osNameLower.contains("mac") -> {
            rootPane.putClientProperty(
                "apple.awt.application.appearance",
                if (isDark) "NSAppearanceNameDarkAqua" else "NSAppearanceNameAqua",
            )
        }
        osNameLower.startsWith("windows") -> {
            val handle = windowHandle
            val fn = dwmSetWindowAttribute ?: return
            if (handle == 0L) return
            try {
                val hwnd = MemorySegment.ofAddress(handle)
                Arena.ofConfined().use { arena ->
                    val darkFlag = arena.allocateFrom(ValueLayout.JAVA_INT, if (isDark) 1 else 0)
                    fn.invokeExact(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, darkFlag, INT_BYTE_SIZE) as Int

                    val captionColor = arena.allocateFrom(
                        ValueLayout.JAVA_INT,
                        if (isDark) DARK_CAPTION_COLORREF else LIGHT_CAPTION_COLORREF,
                    )
                    fn.invokeExact(hwnd, DWMWA_CAPTION_COLOR, captionColor, INT_BYTE_SIZE) as Int

                    val textColor = arena.allocateFrom(
                        ValueLayout.JAVA_INT,
                        if (isDark) DARK_TEXT_COLORREF else LIGHT_TEXT_COLORREF,
                    )
                    fn.invokeExact(hwnd, DWMWA_TEXT_COLOR, textColor, INT_BYTE_SIZE) as Int
                }
            } catch (_: Throwable) {
                // Ignore DWM attribute failures on unsupported Windows builds or headless sessions.
            }
        }
    }
}
