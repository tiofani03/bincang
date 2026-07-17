package com.tiooooo.bincang

import com.tiooooo.bincang.auth.AuthService
import com.tiooooo.bincang.auth.PasswordHasher
import com.tiooooo.bincang.auth.TokenService
import com.tiooooo.bincang.auth.AccountRecoveryService
import com.tiooooo.bincang.auth.configureAuthentication
import com.tiooooo.bincang.chat.ChatService
import com.tiooooo.bincang.call.CallService
import com.tiooooo.bincang.call.CallTimeoutDispatcher
import com.tiooooo.bincang.call.TurnCredentialService
import com.tiooooo.bincang.config.ServerConfig
import com.tiooooo.bincang.database.DatabaseFactory
import com.tiooooo.bincang.http.configureHttp
import com.tiooooo.bincang.http.configureRouting
import com.tiooooo.bincang.device.DeviceService
import com.tiooooo.bincang.email.EmailDispatcher
import com.tiooooo.bincang.notification.NotificationOutboxService
import com.tiooooo.bincang.notification.PushDispatcher
import com.tiooooo.bincang.http.RateLimitService
import com.tiooooo.bincang.realtime.RealtimeHub
import com.tiooooo.bincang.realtime.RealtimeTicketService
import com.tiooooo.bincang.realtime.RedisRealtimeInfrastructure
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import com.tiooooo.bincang.observability.AppMetrics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

fun main() {
    val config = ServerConfig.fromEnvironment()
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
        module(config)
    }.start(wait = true)
}

fun Application.module(config: ServerConfig = ServerConfig.fromEnvironment()) {
    val database = DatabaseFactory(config.database)
    val tokenService = TokenService(config.jwt)
    val passwordHasher = PasswordHasher(config.passwordHashCost)
    val accountRecoveryService = AccountRecoveryService(database, tokenService, passwordHasher)
    val authService = AuthService(database, tokenService, passwordHasher, accountRecoveryService)
    val metrics = AppMetrics()
    val realtimeHub = RealtimeHub(metrics = metrics)
    val redis = config.redisUrl?.let(::RedisRealtimeInfrastructure)
    redis?.let(realtimeHub::attach)
    val realtimeTicketService = RealtimeTicketService(distribution = redis)
    val notificationOutboxService = NotificationOutboxService(database, metrics)
    val chatService = ChatService(database, realtimeHub, notificationOutboxService, metrics)
    val callService = CallService(database, realtimeHub, notificationOutboxService, metrics)
    val turnCredentialService = TurnCredentialService(config.turn)
    val deviceService = DeviceService(database)
    val rateLimitService = RateLimitService(redis)
    val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    config.email?.let { EmailDispatcher(database, it, metrics = metrics).start(backgroundScope) }
    config.push?.let { PushDispatcher(database, it, metrics = metrics).start(backgroundScope) }
    CallTimeoutDispatcher(database, realtimeHub, config.callTimeout, metrics).start(backgroundScope)
    monitor.subscribe(ApplicationStopped) {
        backgroundScope.cancel()
        redis?.close()
        database.close()
    }

    configureHttp(config)
    configureAuthentication(tokenService)
    configureRouting(
        database,
        authService,
        accountRecoveryService,
        chatService,
        realtimeTicketService,
        realtimeHub,
        callService,
        turnCredentialService,
        redis,
        deviceService,
        rateLimitService,
        config,
        metrics,
    )
}
