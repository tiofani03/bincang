package com.tiooooo.bincang

import kotlin.test.Test
import kotlin.test.assertEquals
import com.tiooooo.bincang.api.defaultApiBaseUrl
import com.tiooooo.bincang.session.clientPlatformCode

class SharedLogicAndroidHostTest {

    @Test
    fun usesAndroidEmulatorClientDefaults() {
        assertEquals("ANDROID", clientPlatformCode())
        assertEquals("http://10.0.2.2:8081", defaultApiBaseUrl())
    }
}
