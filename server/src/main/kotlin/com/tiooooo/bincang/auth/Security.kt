package com.tiooooo.bincang.auth

import com.tiooooo.bincang.http.ApiErrorBody
import com.tiooooo.bincang.http.ApiErrorEnvelope
import com.tiooooo.bincang.http.ApiException
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.principal
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.response.respond

const val ACCESS_TOKEN_AUTH = "access-token"

fun Application.configureAuthentication(tokenService: TokenService) {
    install(Authentication) {
        jwt(ACCESS_TOKEN_AUTH) {
            realm = "Bincang API"
            verifier(tokenService.verifier)
            validate { credential ->
                credential.payload.subject
                    ?.takeIf(String::isNotBlank)
                    ?.let { JWTPrincipal(credential.payload) }
            }
            challenge { _, _ ->
                call.respond(
                    HttpStatusCode.Unauthorized,
                    ApiErrorEnvelope(ApiErrorBody("invalid_access_token", "A valid access token is required")),
                )
            }
        }
    }
}

fun ApplicationCall.authenticatedUserId(): String =
    principal<JWTPrincipal>()?.payload?.subject
        ?: throw ApiException(HttpStatusCode.Unauthorized, "invalid_access_token", "A valid access token is required")

fun ApplicationCall.authenticatedDeviceId(): String =
    principal<JWTPrincipal>()?.payload?.getClaim("deviceId")?.asString()?.takeIf(String::isNotBlank)
        ?: throw ApiException(HttpStatusCode.Unauthorized, "invalid_access_token", "The access token has no device context")
