package com.tiooooo.bincang

import kotlin.test.Test
import kotlin.test.assertEquals
import com.tiooooo.bincang.api.defaultApiBaseUrl
import com.tiooooo.bincang.session.clientPlatformCode

class SharedLogicIOSTest {

    @Test
    fun usesIosSimulatorClientDefaults() {
        assertEquals("IOS", clientPlatformCode())
        assertEquals("http://localhost:8081", defaultApiBaseUrl())
    }
}
