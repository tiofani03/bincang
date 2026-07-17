package com.tiooooo.bincang.session

interface SessionStorage {
    fun read(): String?
    fun write(value: String)
    fun clear()
}

class InMemorySessionStorage : SessionStorage {
    private var value: String? = null

    override fun read(): String? = value

    override fun write(value: String) {
        this.value = value
    }

    override fun clear() {
        value = null
    }
}

fun platformSessionStorage(): SessionStorage = platformSecureStorage("session")

expect fun platformSecureStorage(kind: String): SessionStorage

expect fun clientPlatformCode(): String
