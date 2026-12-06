package org.dsqrwym.localload.platform

internal actual fun webLocalStorageGet(key: String): String? =
    js("typeof window !== 'undefined' && window.localStorage ? window.localStorage.getItem(key) : null") as? String

internal actual fun webLocalStorageSet(key: String, value: String) {
    js("if (typeof window !== 'undefined' && window.localStorage) { window.localStorage.setItem(key, value); }")
}
