@file:OptIn(ExperimentalWasmJsInterop::class)

package org.dsqrwym.localload.platform

private fun jsStorageGet(key: String): String? =
    js("typeof window !== 'undefined' && window.localStorage ? window.localStorage.getItem(key) : null")

private fun jsStorageSet(key: String, value: String): Unit =
    js("if (typeof window !== 'undefined' && window.localStorage) { window.localStorage.setItem(key, value); }")

internal actual fun webLocalStorageGet(key: String): String? = jsStorageGet(key)

internal actual fun webLocalStorageSet(key: String, value: String) {
    jsStorageSet(key, value)
}
