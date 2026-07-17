package com.tiooooo.bincang.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

actual fun createPlatformHttpClient(): HttpClient = HttpClient(Darwin) {
    configureBincangClient()
}

actual fun defaultApiBaseUrl(): String = "http://localhost:8081"
