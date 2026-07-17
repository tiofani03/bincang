package com.tiooooo.bincang.auth

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import com.tiooooo.bincang.config.ServerConfig
import com.tiooooo.bincang.http.RateLimitService
import com.tiooooo.bincang.http.ApiException
import io.ktor.http.HttpHeaders
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.delete
import io.ktor.server.routing.post
import io.ktor.server.routing.route

private const val WEB_REFRESH_COOKIE = "bincang_refresh"

fun Route.authRoutes(authService: AuthService, recoveryService: AccountRecoveryService, rateLimitService: RateLimitService, config: ServerConfig) {
    route("/v1/auth") {
        post("/register") {
            rateLimitService.requireAllowed("auth-register", call.request.local.remoteHost, 10, 60)
            val request = call.receive<RegisterRequest>()
            val session = authService.register(request)
            call.respond(HttpStatusCode.Created, call.webSession(session, request.platform, config))
        }
        post("/login") {
            rateLimitService.requireAllowed("auth-login", call.request.local.remoteHost, 10, 60)
            val request = call.receive<LoginRequest>()
            val session = authService.login(request)
            call.respond(call.webSession(session, request.platform, config))
        }
        post("/refresh") {
            rateLimitService.requireAllowed("auth-refresh", call.request.local.remoteHost, 30, 60)
            val request = call.receive<RefreshSessionRequest>()
            val cookieToken = call.request.cookies[WEB_REFRESH_COOKIE]
            if (cookieToken != null) call.requireTrustedWebOrigin(config)
            val session = authService.refresh(RefreshSessionRequest(request.refreshToken ?: cookieToken))
            call.respond(if (cookieToken != null) call.webSession(session, "WEB", config) else session)
        }
        post("/verify-email") {
            rateLimitService.requireAllowed("auth-verify-email", call.request.local.remoteHost, 20, 60)
            recoveryService.verifyEmail(call.receive<VerifyEmailRequest>().token)
            call.respond(AcceptedResponse())
        }
        post("/forgot-password") {
            rateLimitService.requireAllowed("auth-forgot-password", call.request.local.remoteHost, 5, 60)
            recoveryService.requestPasswordReset(call.receive<ForgotPasswordRequest>().email)
            call.respond(HttpStatusCode.Accepted, AcceptedResponse())
        }
        post("/reset-password") {
            rateLimitService.requireAllowed("auth-reset-password", call.request.local.remoteHost, 10, 60)
            recoveryService.resetPassword(call.receive<ResetPasswordRequest>())
            call.respond(AcceptedResponse())
        }
    }

    authenticate(ACCESS_TOKEN_AUTH) {
        route("/v1") {
            get("/me") {
                call.respond(authService.currentUser(call.authenticatedUserId()))
            }
            delete("/me") {
                authService.deleteAccount(call.authenticatedUserId(), call.receive<DeleteAccountRequest>())
                if (call.request.cookies[WEB_REFRESH_COOKIE] != null) call.expireWebSession(config)
                call.respond(HttpStatusCode.NoContent)
            }
            post("/auth/logout") {
                val request = call.receive<LogoutRequest>()
                val cookieToken = call.request.cookies[WEB_REFRESH_COOKIE]
                if (cookieToken != null) call.requireTrustedWebOrigin(config)
                authService.logout(call.authenticatedUserId(), LogoutRequest(request.refreshToken ?: cookieToken))
                if (cookieToken != null) call.expireWebSession(config)
                call.respond(HttpStatusCode.NoContent)
            }
            post("/auth/resend-verification") {
                rateLimitService.requireAllowed("auth-resend-verification", call.authenticatedUserId(), 3, 60 * 60)
                recoveryService.resendEmailVerification(call.authenticatedUserId())
                call.respond(HttpStatusCode.Accepted, AcceptedResponse())
            }
        }
    }
}

private fun ApplicationCall.requireTrustedWebOrigin(config: ServerConfig) {
    val origin = request.headers[HttpHeaders.Origin]
    if (origin == null || origin !in config.allowedOrigins) {
        throw ApiException(HttpStatusCode.Forbidden, "invalid_origin", "The request origin is not allowed")
    }
}

private fun ApplicationCall.webSession(session: SessionResponse, platform: String, config: ServerConfig): SessionResponse {
    if (!platform.equals("WEB", ignoreCase = true)) return session
    response.cookies.append(
        name = WEB_REFRESH_COOKIE,
        value = session.refreshToken,
        maxAge = config.jwt.refreshTokenTtlSeconds,
        path = "/v1/auth",
        secure = config.webCookieSecure,
        httpOnly = true,
        extensions = mapOf("SameSite" to "Lax"),
    )
    return session.copy(refreshToken = "")
}

private fun ApplicationCall.expireWebSession(config: ServerConfig) {
    response.cookies.append(
        name = WEB_REFRESH_COOKIE,
        value = "",
        maxAge = 0,
        path = "/v1/auth",
        secure = config.webCookieSecure,
        httpOnly = true,
        extensions = mapOf("SameSite" to "Lax"),
    )
}
