package com.tiooooo.bincang

import com.tiooooo.bincang.config.DatabaseConfig
import com.tiooooo.bincang.config.JwtConfig
import com.tiooooo.bincang.config.ServerConfig
import com.tiooooo.bincang.config.TurnConfig
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class ChatIntegrationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun directChatIsAuthorizedPersistentAndRetrySafe() = testApplication {
        application { module(chatTestConfig("chat-flow")) }
        val ayu = register("ayu@example.com", "Ayu")
        val bayu = register("bayu@example.com", "Bayu")
        val cici = register("cici@example.com", "Cici")

        val search = client.get("/v1/users?query=Bayu") { bearerAuth(ayu.accessToken) }
        assertEquals(HttpStatusCode.OK, search.status)
        val searchItems = json.parseToJsonElement(search.bodyAsText()).jsonObject
            .getValue("items").jsonArray
        assertEquals(bayu.userId, searchItems.single().jsonObject.getValue("id").jsonPrimitive.content)

        val direct = client.post("/v1/conversations/direct") {
            bearerAuth(ayu.accessToken)
            contentType(ContentType.Application.Json)
            setBody("""{"userId":"${bayu.userId}"}""")
        }
        assertEquals(HttpStatusCode.OK, direct.status)
        val conversationId = json.parseToJsonElement(direct.bodyAsText()).jsonObject
            .getValue("id").jsonPrimitive.content

        val messageBody = """{"clientMessageId":"ayu-1","body":"Halo Bayu"}"""
        val firstSend = client.post("/v1/conversations/$conversationId/messages") {
            bearerAuth(ayu.accessToken)
            contentType(ContentType.Application.Json)
            setBody(messageBody)
        }
        assertEquals(HttpStatusCode.Created, firstSend.status)
        val firstMessageId = json.parseToJsonElement(firstSend.bodyAsText()).jsonObject
            .getValue("id").jsonPrimitive.content

        val retrySend = client.post("/v1/conversations/$conversationId/messages") {
            bearerAuth(ayu.accessToken)
            contentType(ContentType.Application.Json)
            setBody(messageBody)
        }
        assertEquals(HttpStatusCode.Created, retrySend.status)
        assertEquals(
            firstMessageId,
            json.parseToJsonElement(retrySend.bodyAsText()).jsonObject.getValue("id").jsonPrimitive.content,
        )

        val unauthorized = client.get("/v1/conversations/$conversationId/messages") {
            bearerAuth(cici.accessToken)
        }
        assertEquals(HttpStatusCode.NotFound, unauthorized.status)

        val received = client.get("/v1/conversations/$conversationId/messages") {
            bearerAuth(bayu.accessToken)
        }
        assertEquals(HttpStatusCode.OK, received.status)
        val items = json.parseToJsonElement(received.bodyAsText()).jsonObject.getValue("items").jsonArray
        assertEquals(1, items.size)
        assertEquals("Halo Bayu", items.single().jsonObject.getValue("body").jsonPrimitive.content)

        val markRead = client.post("/v1/conversations/$conversationId/read") {
            bearerAuth(bayu.accessToken)
            contentType(ContentType.Application.Json)
            setBody("""{"messageId":"$firstMessageId"}""")
        }
        assertEquals(HttpStatusCode.NoContent, markRead.status)

        val senderView = client.get("/v1/conversations/$conversationId/messages") {
            bearerAuth(ayu.accessToken)
        }
        val senderMessage = json.parseToJsonElement(senderView.bodyAsText()).jsonObject
            .getValue("items").jsonArray.single().jsonObject
        assertEquals("READ", senderMessage.getValue("deliveryState").jsonPrimitive.content)

        val conversations = client.get("/v1/conversations") { bearerAuth(ayu.accessToken) }
        val conversationItems = json.parseToJsonElement(conversations.bodyAsText()).jsonArray
        assertEquals(1, conversationItems.size)
        assertEquals("Bayu", conversationItems.single().jsonObject
            .getValue("participant").jsonObject.getValue("displayName").jsonPrimitive.content)
    }

    private suspend fun ApplicationTestBuilder.register(email: String, displayName: String): TestUser {
        val response = client.post("/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                """{"email":"$email","password":"correct horse battery","displayName":"$displayName","platform":"WEB"}""",
            )
        }
        assertEquals(HttpStatusCode.Created, response.status)
        val session: JsonObject = json.parseToJsonElement(response.bodyAsText()).jsonObject
        return TestUser(
            userId = session.getValue("user").jsonObject.getValue("id").jsonPrimitive.content,
            accessToken = session.getValue("accessToken").jsonPrimitive.content,
        )
    }
}

private data class TestUser(val userId: String, val accessToken: String)

private fun chatTestConfig(databaseName: String) = ServerConfig(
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
