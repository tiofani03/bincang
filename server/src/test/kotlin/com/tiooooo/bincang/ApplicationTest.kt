package com.tiooooo.bincang

import com.tiooooo.bincang.config.DatabaseConfig
import com.tiooooo.bincang.config.JwtConfig
import com.tiooooo.bincang.config.ServerConfig
import com.tiooooo.bincang.config.TurnConfig
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class ApplicationTest {
    private fun testConfig(databaseName: String) = ServerConfig(
        port = 0,
        database = DatabaseConfig(
            url = "jdbc:h2:mem:$databaseName;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
            user = "sa",
            password = "",
            maximumPoolSize = 2,
        ),
        jwt = JwtConfig(
            issuer = "test-issuer",
            audience = "test-clients",
            secret = "test-secret-that-is-long-enough-for-hmac",
        ),
        turn = TurnConfig("localhost", 3478, "test", "test-turn-secret"),
        passwordHashCost = 4,
        allowedOrigins = setOf("http://localhost:8080"),
    )

    @Test
    fun rootDescribesRunningApi() = testApplication {
        application { module(testConfig("root-test")) }

        val response = client.get("/")

        assertEquals(HttpStatusCode.OK, response.status)
        assertContains(response.bodyAsText(), "Bincang API")
        assertContains(response.bodyAsText(), "running")
    }

    @Test
    fun readinessIncludesDatabaseCheck() = testApplication {
        application { module(testConfig("ready-test")) }

        val response = client.get("/health/ready")

        assertEquals(HttpStatusCode.OK, response.status)
        assertContains(response.bodyAsText(), "database")
        assertContains(response.bodyAsText(), "ok")
    }

    @Test
    fun servesVersionedOpenApiContract() = testApplication {
        application { module(testConfig("contract-test")) }

        val openApiResponse = client.get("/openapi/v1.yaml")
        val realtimeResponse = client.get("/schema/realtime-v1.json")

        assertEquals(HttpStatusCode.OK, openApiResponse.status)
        assertContains(openApiResponse.bodyAsText(), "openapi: 3.1.0")
        assertContains(openApiResponse.bodyAsText(), "/conversations/{conversationId}/messages:")
        assertEquals(HttpStatusCode.OK, realtimeResponse.status)
        assertContains(requireNotNull(realtimeResponse.headers["Content-Type"]), "application/schema+json")
        assertContains(realtimeResponse.bodyAsText(), "Bincang realtime WebSocket frame v1")
    }

    @Test
    fun metricsExposeOnlyAggregateOperationalValues() = testApplication {
        application { module(testConfig("metrics-test")) }

        val response = client.get("/metrics")

        assertEquals(HttpStatusCode.OK, response.status)
        assertContains(response.bodyAsText(), "bincang_realtime_active_sockets")
        assertContains(response.bodyAsText(), "bincang_messages_created_total")
    }
}
