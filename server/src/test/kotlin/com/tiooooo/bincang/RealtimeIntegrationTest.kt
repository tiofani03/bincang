package com.tiooooo.bincang

import com.tiooooo.bincang.config.DatabaseConfig
import com.tiooooo.bincang.config.JwtConfig
import com.tiooooo.bincang.config.ServerConfig
import com.tiooooo.bincang.config.TurnConfig
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class RealtimeIntegrationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun ticketedSocketReceivesCommittedMessage() = testApplication {
        application { module(realtimeTestConfig("realtime-flow")) }
        val ayu = registerRealtimeUser("ayu@example.com", "Ayu")
        val bayu = registerRealtimeUser("bayu@example.com", "Bayu")
        val direct = client.post("/v1/conversations/direct") {
            bearerAuth(ayu.accessToken)
            contentType(ContentType.Application.Json)
            setBody("""{"userId":"${bayu.userId}"}""")
        }
        val conversationId = json.parseToJsonElement(direct.bodyAsText()).jsonObject
            .getValue("id").jsonPrimitive.content

        val ticketResponse = client.post("/v1/realtime/ticket") { bearerAuth(bayu.accessToken) }
        assertEquals(HttpStatusCode.OK, ticketResponse.status)
        val ticket = json.parseToJsonElement(ticketResponse.bodyAsText()).jsonObject
            .getValue("ticket").jsonPrimitive.content
        val websocketClient = createClient { install(WebSockets) }

        websocketClient.webSocket("/v1/realtime?ticket=$ticket") {
            val presence = withTimeout(2_000) { incoming.receive() as Frame.Text }
            assertEquals(
                "presence.changed",
                json.parseToJsonElement(presence.readText()).jsonObject.getValue("type").jsonPrimitive.content,
            )

            val send = client.post("/v1/conversations/$conversationId/messages") {
                bearerAuth(ayu.accessToken)
                contentType(ContentType.Application.Json)
                setBody("""{"clientMessageId":"realtime-1","body":"Pesan realtime"}""")
            }
            assertEquals(HttpStatusCode.Created, send.status)

            val event = withTimeout(2_000) { incoming.receive() as Frame.Text }
            val eventJson = json.parseToJsonElement(event.readText()).jsonObject
            assertEquals("message.created", eventJson.getValue("type").jsonPrimitive.content)
            assertEquals(
                "Pesan realtime",
                eventJson.getValue("payload").jsonObject
                    .getValue("message").jsonObject.getValue("body").jsonPrimitive.content,
            )
        }
    }

    @Test
    fun invalidCommandsReturnStructuredErrorsWithoutClosingTheSocket() = testApplication {
        application { module(realtimeTestConfig("realtime-errors")) }
        val ayu = registerRealtimeUser("ayu-errors@example.com", "Ayu")
        val bayu = registerRealtimeUser("bayu-errors@example.com", "Bayu")
        val direct = client.post("/v1/conversations/direct") {
            bearerAuth(ayu.accessToken)
            contentType(ContentType.Application.Json)
            setBody("""{"userId":"${bayu.userId}"}""")
        }
        val conversationId = json.parseToJsonElement(direct.bodyAsText()).jsonObject
            .getValue("id").jsonPrimitive.content
        val ticketResponse = client.post("/v1/realtime/ticket") { bearerAuth(bayu.accessToken) }
        val ticket = json.parseToJsonElement(ticketResponse.bodyAsText()).jsonObject
            .getValue("ticket").jsonPrimitive.content
        val websocketClient = createClient { install(WebSockets) }

        websocketClient.webSocket("/v1/realtime?ticket=$ticket") {
            withTimeout(2_000) { incoming.receive() }

            send(Frame.Text("not-json"))
            assertSystemError(withTimeout(2_000) { (incoming.receive() as Frame.Text).readText() }, "invalid_event")

            send(Frame.Text("""{"type":"unknown.command","payload":{}}"""))
            assertSystemError(withTimeout(2_000) { (incoming.receive() as Frame.Text).readText() }, "invalid_event")

            send(Frame.Text("""{"type":"chat.typing","payload":{"conversationId":"$conversationId","typing":"true"}}"""))
            assertSystemError(withTimeout(2_000) { (incoming.receive() as Frame.Text).readText() }, "invalid_event")

            send(
                Frame.Text(
                    """{"type":"call.offer","payload":{"callId":"11111111-1111-1111-1111-111111111111","description":{"type":"answer","sdp":"v=0"}}}""",
                ),
            )
            assertSystemError(withTimeout(2_000) { (incoming.receive() as Frame.Text).readText() }, "invalid_event")

            send(
                Frame.Text(
                    """{"type":"call.ice_candidate","payload":{"callId":"11111111-1111-1111-1111-111111111111","candidate":{"candidate":"","sdpMid":null,"sdpMLineIndex":null,"usernameFragment":null}}}""",
                ),
            )
            assertSystemError(withTimeout(2_000) { (incoming.receive() as Frame.Text).readText() }, "call_not_found")

            val sendMessage = client.post("/v1/conversations/$conversationId/messages") {
                bearerAuth(ayu.accessToken)
                contentType(ContentType.Application.Json)
                setBody("""{"clientMessageId":"after-errors","body":"Socket tetap hidup"}""")
            }
            assertEquals(HttpStatusCode.Created, sendMessage.status)
            val event = json.parseToJsonElement(
                withTimeout(2_000) { (incoming.receive() as Frame.Text).readText() },
            ).jsonObject
            assertEquals("message.created", event.getValue("type").jsonPrimitive.content)
        }
    }

    private fun assertSystemError(encoded: String, expectedCode: String) {
        val event = json.parseToJsonElement(encoded).jsonObject
        assertEquals("system.error", event.getValue("type").jsonPrimitive.content)
        assertEquals(expectedCode, event.getValue("payload").jsonObject.getValue("code").jsonPrimitive.content)
    }

    private suspend fun ApplicationTestBuilder.registerRealtimeUser(email: String, name: String): RealtimeTestUser {
        val response = client.post("/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                """{"email":"$email","password":"correct horse battery","displayName":"$name","platform":"WEB"}""",
            )
        }
        val session = json.parseToJsonElement(response.bodyAsText()).jsonObject
        return RealtimeTestUser(
            userId = session.getValue("user").jsonObject.getValue("id").jsonPrimitive.content,
            accessToken = session.getValue("accessToken").jsonPrimitive.content,
        )
    }
}

private data class RealtimeTestUser(val userId: String, val accessToken: String)

private fun realtimeTestConfig(databaseName: String) = ServerConfig(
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
        accessTokenTtlSeconds = 60,
        refreshTokenTtlSeconds = 600,
    ),
    turn = TurnConfig("localhost", 3478, "test", "test-turn-secret"),
    passwordHashCost = 4,
    allowedOrigins = setOf("http://localhost:8080"),
)
