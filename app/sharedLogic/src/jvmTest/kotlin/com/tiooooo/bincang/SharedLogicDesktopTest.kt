package com.tiooooo.bincang

import kotlin.test.Test
import kotlin.test.assertEquals
import com.tiooooo.bincang.api.defaultApiBaseUrl
import com.tiooooo.bincang.session.clientPlatformCode
import com.tiooooo.bincang.session.selectJvmSessionStorage
import kotlin.test.assertNull

class SharedLogicDesktopTest {

    @Test
    fun usesDesktopClientDefaults() {
        assertEquals("DESKTOP", clientPlatformCode())
        assertEquals("http://localhost:8081", defaultApiBaseUrl())
    }

    @Test
    fun linuxWithoutSecretServiceUsesMemoryOnlyStorage() {
        val storage = selectJvmSessionStorage("Linux", linuxSecretToolAvailable = false)
        assertNull(storage.read())
        storage.write("temporary-session")
        assertEquals("temporary-session", storage.read())
        storage.clear()
        assertNull(storage.read())
    }
}
