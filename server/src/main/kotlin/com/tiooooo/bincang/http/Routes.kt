package com.tiooooo.bincang.http

import com.tiooooo.bincang.auth.AuthService
import com.tiooooo.bincang.auth.authRoutes
import com.tiooooo.bincang.auth.AccountRecoveryService
import com.tiooooo.bincang.chat.ChatService
import com.tiooooo.bincang.chat.chatRoutes
import com.tiooooo.bincang.call.CallService
import com.tiooooo.bincang.call.TurnCredentialService
import com.tiooooo.bincang.call.callRoutes
import com.tiooooo.bincang.realtime.RealtimeHub
import com.tiooooo.bincang.realtime.RealtimeTicketService
import com.tiooooo.bincang.realtime.realtimeRoutes
import com.tiooooo.bincang.realtime.RealtimeDistribution
import com.tiooooo.bincang.database.DatabaseFactory
import com.tiooooo.bincang.device.DeviceService
import com.tiooooo.bincang.device.deviceRoutes
import com.tiooooo.bincang.config.ServerConfig
import com.tiooooo.bincang.observability.AppMetrics
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

fun Application.configureRouting(
    database: DatabaseFactory,
    authService: AuthService,
    accountRecoveryService: AccountRecoveryService,
    chatService: ChatService,
    realtimeTicketService: RealtimeTicketService,
    realtimeHub: RealtimeHub,
    callService: CallService,
    turnCredentialService: TurnCredentialService,
    realtimeDistribution: RealtimeDistribution? = null,
    deviceService: DeviceService = DeviceService(database),
    rateLimitService: RateLimitService = RateLimitService(realtimeDistribution),
    config: ServerConfig,
    metrics: AppMetrics,
) {
    routing {
        get("/") {
            call.respond(ApiInfo(name = "Bincang API", version = "v1", status = "running"))
        }
        route("/health") {
            get("/live") {
                call.respond(HealthResponse(status = "ok"))
            }
            get("/ready") {
                val checks = buildMap {
                    put("database", if (database.isReady()) "ok" else "failed")
                    realtimeDistribution?.let { put("redis", if (it.isReady()) "ok" else "failed") }
                }
                if (checks.values.all { it == "ok" }) {
                    call.respond(HealthResponse(status = "ok", checks = checks))
                } else {
                    call.respond(
                        HttpStatusCode.ServiceUnavailable,
                        HealthResponse(status = "unavailable", checks = checks),
                    )
                }
            }
        }
        get("/v1") {
            call.respond(ApiInfo(name = "Bincang API", version = "v1", status = "available"))
        }
        get("/openapi/v1.yaml") {
            val contract = checkNotNull(javaClass.getResource("/openapi/v1.yaml")) {
                "Missing OpenAPI contract"
            }.readText()
            call.respondText(contract, ContentType.parse("application/yaml"))
        }
        get("/schema/realtime-v1.json") {
            val contract = checkNotNull(javaClass.getResource("/schema/realtime-v1.json")) {
                "Missing realtime event schema"
            }.readText()
            call.respondText(contract, ContentType.parse("application/schema+json"))
        }
        get("/metrics") {
            val requiredToken = config.metricsBearerToken
            val providedToken = call.request.headers[io.ktor.http.HttpHeaders.Authorization]
                ?.removePrefix("Bearer ")
            if (requiredToken != null && providedToken != requiredToken) {
                call.respond(HttpStatusCode.Unauthorized)
            } else {
                call.respondText(metrics.renderPrometheus(), ContentType.Text.Plain)
            }
        }
        authRoutes(authService, accountRecoveryService, rateLimitService, config)
        chatRoutes(chatService)
        realtimeRoutes(realtimeTicketService, realtimeHub, chatService, callService, rateLimitService)
        callRoutes(callService, turnCredentialService)
        deviceRoutes(deviceService)
    }
}
