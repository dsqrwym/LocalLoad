@file:OptIn(ExperimentalWasmJsInterop::class)

package org.dsqrwym.localload.engine

private fun jsBrowserOrigin(): String? =
    js("typeof window !== 'undefined' && window.location ? window.location.origin : null")

private fun jsKarmaBenchUrl(): String? =
    js("(typeof window !== 'undefined' && window.__karma__ && window.__karma__.config && window.__karma__.config.localloadBenchUrl) ? String(window.__karma__.config.localloadBenchUrl) : null")

internal actual fun currentBrowserOrigin(): String? = jsBrowserOrigin()

internal actual fun karmaBenchUrl(): String? = jsKarmaBenchUrl()
