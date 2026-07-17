package com.tiooooo.bincang.http

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable

@Serializable
data class ApiInfo(
    val name: String,
    val version: String,
    val status: String,
)

@Serializable
data class HealthResponse(
    val status: String,
    val checks: Map<String, String> = emptyMap(),
)

@Serializable
data class ApiErrorEnvelope(
    val error: ApiErrorBody,
)

@Serializable
data class ApiErrorBody(
    val code: String,
    val message: String,
    val details: Map<String, String> = emptyMap(),
)

class ApiException(
    val status: HttpStatusCode,
    val code: String,
    override val message: String,
    val details: Map<String, String> = emptyMap(),
) : RuntimeException(message)
