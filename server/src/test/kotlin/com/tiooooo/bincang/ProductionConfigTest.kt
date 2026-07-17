package com.tiooooo.bincang

import com.tiooooo.bincang.call.TurnCredentialService
import com.tiooooo.bincang.config.ServerConfig
import com.tiooooo.bincang.config.TurnConfig
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ProductionConfigTest {
    @Test
    fun productionProfileRejectsDevelopmentDefaults() {
        assertFailsWith<IllegalArgumentException> {
            ServerConfig.fromEnvironment(mapOf("APP_ENV" to "production"))
        }
    }

    @Test
    fun productionProfileAcceptsExplicitSecureBoundaries() {
        val config = ServerConfig.fromEnvironment(
            mapOf(
                "APP_ENV" to "production",
                "DATABASE_PASSWORD" to "production-database-password",
                "JWT_SECRET" to "jwt-secret-with-at-least-32-characters",
                "TURN_SHARED_SECRET" to "turn-secret-with-at-least-32-characters",
                "TURN_HOST" to "turn.example.com",
                "TURN_TLS_PORT" to "5349",
                "WEB_COOKIE_SECURE" to "true",
                "ALLOWED_ORIGINS" to "https://chat.example.com",
                "METRICS_BEARER_TOKEN" to "metrics-token-with-at-least-32-characters",
                "SMTP_HOST" to "smtp.example.com",
                "SMTP_START_TLS" to "true",
                "WEB_APP_URL" to "https://chat.example.com",
                "PUSH_WEBHOOK_URL" to "https://push.example.com/deliver",
                "PUSH_WEBHOOK_BEARER_TOKEN" to "push-token-with-24-characters",
            ),
        )

        assertTrue(config.webCookieSecure)
        assertTrue(config.turn.tlsPort == 5349)
    }

    @Test
    fun turnCredentialsIncludeTlsFallbackWhenConfigured() {
        val response = TurnCredentialService(
            TurnConfig("turn.example.com", 3478, "example.com", "shared-secret", tlsPort = 5349),
        ).create("user-id")

        assertTrue(response.iceServers.single().urls.contains("turns:turn.example.com:5349?transport=tcp"))
    }
}
