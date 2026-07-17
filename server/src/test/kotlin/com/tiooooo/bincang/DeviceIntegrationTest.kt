package com.tiooooo.bincang

import com.tiooooo.bincang.config.DatabaseConfig
import com.tiooooo.bincang.config.JwtConfig
import com.tiooooo.bincang.config.ServerConfig
import com.tiooooo.bincang.config.TurnConfig
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class DeviceIntegrationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun managesOnlyAuthenticatedUsersDeviceAndRevokesItsRefreshToken() = testApplication {
        application { module(deviceTestConfig("device-flow")) }
        val registration = client.post("/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"device@example.com","password":"correct horse battery","displayName":"Device","platform":"ANDROID"}""")
        }
        val session = json.parseToJsonElement(registration.bodyAsText()).jsonObject
        val accessToken = session.getValue("accessToken").jsonPrimitive.content
        val refreshToken = session.getValue("refreshToken").jsonPrimitive.content
        val deviceId = session.getValue("deviceId").jsonPrimitive.content

        val devices = client.get("/v1/devices") { bearerAuth(accessToken) }
        assertEquals(HttpStatusCode.OK, devices.status)
        val device = json.parseToJsonElement(devices.bodyAsText()).jsonArray.single().jsonObject
        assertEquals(deviceId, device.getValue("id").jsonPrimitive.content)
        assertTrue(device.getValue("current").jsonPrimitive.content.toBoolean())

        val updated = client.put("/v1/devices/current") {
            bearerAuth(accessToken)
            contentType(ContentType.Application.Json)
            setBody("""{"pushToken":"test-push-token-long-enough"}""")
        }
        assertEquals(HttpStatusCode.OK, updated.status)
        assertTrue(json.parseToJsonElement(updated.bodyAsText()).jsonObject.getValue("pushEnabled").jsonPrimitive.content.toBoolean())

        assertEquals(HttpStatusCode.NoContent, client.delete("/v1/devices/$deviceId") { bearerAuth(accessToken) }.status)
        val refresh = client.post("/v1/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$refreshToken"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, refresh.status)
    }
}

private fun deviceTestConfig(databaseName: String) = ServerConfig(
    port = 0,
    database = DatabaseConfig("jdbc:h2:mem:$databaseName;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "", 2),
    jwt = JwtConfig("test-issuer", "test-clients", "test-secret-that-is-long-enough-for-hmac", 60, 600),
    turn = TurnConfig("localhost", 3478, "test", "test-turn-secret"),
    passwordHashCost = 4,
    allowedOrigins = setOf("http://localhost:8080"),
)
