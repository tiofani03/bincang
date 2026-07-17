package com.tiooooo.bincang.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO

actual fun createPlatformHttpClient(): HttpClient = HttpClient(CIO) {
    configureBincangClient()
}

actual fun defaultApiBaseUrl(): String = "http://localhost:8081"
