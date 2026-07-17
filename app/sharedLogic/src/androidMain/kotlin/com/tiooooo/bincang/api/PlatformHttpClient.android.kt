package com.tiooooo.bincang.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp

actual fun createPlatformHttpClient(): HttpClient = HttpClient(OkHttp) {
    configureBincangClient()
}

actual fun defaultApiBaseUrl(): String = "http://10.0.2.2:8081"
