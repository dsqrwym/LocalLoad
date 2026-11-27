package org.dsqrwym.localload.engine

internal actual fun currentBrowserOrigin(): String? =
    js("typeof window !== 'undefined' && window.location ? window.location.origin : null") as? String

internal actual fun karmaBenchUrl(): String? =
    js("(typeof window !== 'undefined' && window.__karma__ && window.__karma__.config && window.__karma__.config.localloadBenchUrl) ? String(window.__karma__.config.localloadBenchUrl) : null") as? String
