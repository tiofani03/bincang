package com.tiooooo.bincang.session

import web.storage.localStorage

actual fun platformSecureStorage(kind: String): SessionStorage = BrowserSessionStorage(kind)

actual fun clientPlatformCode(): String = "WEB"

private class BrowserSessionStorage(kind: String) : SessionStorage {
    private val key = "bincang.secure.$kind"

    override fun read(): String? = localStorage.getItem(key)

    override fun write(value: String) {
        localStorage.setItem(key, value)
    }

    override fun clear() {
        localStorage.removeItem(key)
    }
}
