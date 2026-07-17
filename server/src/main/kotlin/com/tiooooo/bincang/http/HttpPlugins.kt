package com.tiooooo.bincang.http

import com.tiooooo.bincang.config.ServerConfig
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.websocket.WebSockets
import kotlinx.serialization.json.Json
import org.slf4j.event.Level
import java.net.URI

fun Application.configureHttp(config: ServerConfig) {
    install(CallLogging) {
        level = Level.INFO
    }
    install(ContentNegotiation) {
        json(
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
            },
        )
    }
    install(CORS) {
        allowCredentials = true
        config.allowedOrigins.forEach { origin ->
            val uri = URI(origin)
            allowHost(uri.authority, schemes = listOfNotNull(uri.scheme))
        }
        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.ContentType)
        allowMethod(HttpMethod.Delete)
        allowMethod(HttpMethod.Patch)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
    }
    install(WebSockets) {
        pingPeriodMillis = 20_000
        timeoutMillis = 20_000
        maxFrameSize = 64 * 1024
        masking = false
    }
    install(StatusPages) {
        exception<ApiException> { call, error ->
            call.respond(
                error.status,
                ApiErrorEnvelope(ApiErrorBody(error.code, error.message, error.details)),
            )
        }
        exception<Throwable> { call, error ->
            this@configureHttp.log.error("Unhandled request failure", error)
            call.respond(
                HttpStatusCode.InternalServerError,
                ApiErrorEnvelope(ApiErrorBody("internal_error", "The server could not complete the request")),
            )
        }
        status(HttpStatusCode.NotFound) { call, status ->
            call.respond(
                status,
                ApiErrorEnvelope(ApiErrorBody("not_found", "The requested resource does not exist")),
            )
        }
    }
}
