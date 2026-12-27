package org.dsqrwym.localload.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import kotlinx.browser.window
import org.w3c.dom.events.Event
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.js

@Composable
actual fun ProvideAppLocale(
    languageTag: String?,
    content: @Composable () -> Unit,
) {
    val normalizedTag = languageTag?.trim()?.ifEmpty { null }
    remember(normalizedTag) {
        // Dispatch synchronously so WebPlatformLocaleDelegate refreshes before content composes.
        applyWebLocaleOverride(normalizedTag)
    }
    key(normalizedTag) {
        content()
    }
}

private fun applyWebLocaleOverride(languageTag: String?) {
    installAndUpdateNavigatorLanguages(languageTag)
    window.dispatchEvent(Event("languagechange"))
}

@OptIn(ExperimentalWasmJsInterop::class)
private fun installAndUpdateNavigatorLanguages(languageTag: String?): Unit = js(
    """{
        try {
            var nav = window.navigator;
            if (!window.__localloadLocalePatched && nav && typeof Object.defineProperty === 'function') {
                var proto = Object.getPrototypeOf(nav);
                var origLanguagesDesc = proto ? Object.getOwnPropertyDescriptor(proto, 'languages') : null;
                var origLanguageDesc = proto ? Object.getOwnPropertyDescriptor(proto, 'language') : null;
                Object.defineProperty(nav, 'languages', {
                    configurable: true,
                    get: function () {
                        var custom = window.__localloadCustomLocale;
                        var base = origLanguagesDesc && origLanguagesDesc.get ? origLanguagesDesc.get.call(this) : [];
                        return custom ? [custom].concat(Array.prototype.slice.call(base)) : base;
                    }
                });
                Object.defineProperty(nav, 'language', {
                    configurable: true,
                    get: function () {
                        var custom = window.__localloadCustomLocale;
                        if (custom) return custom;
                        return origLanguageDesc && origLanguageDesc.get ? origLanguageDesc.get.call(this) : 'en';
                    }
                });
                window.__localloadLocalePatched = true;
            }
            window.__localloadCustomLocale = languageTag || null;
        } catch (e) {
            // Keep browser default locale if navigator properties are non-configurable.
        }
    }"""
)
