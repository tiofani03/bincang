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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CallIntegrationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun callLifecycleEnforcesActorsAndIssuesTemporaryTurnCredentials() = testApplication {
        application { module(callTestConfig("call-flow")) }
        val ayu = registerCallUser("ayu@example.com", "Ayu")
        val bayu = registerCallUser("bayu@example.com", "Bayu")
        val conversation = client.post("/v1/conversations/direct") {
            bearerAuth(ayu.accessToken)
            contentType(ContentType.Application.Json)
            setBody("""{"userId":"${bayu.userId}"}""")
        }
        val conversationId = json.parseToJsonElement(conversation.bodyAsText()).jsonObject
            .getValue("id").jsonPrimitive.content

        val created = client.post("/v1/calls") {
            bearerAuth(ayu.accessToken)
            contentType(ContentType.Application.Json)
            setBody("""{"conversationId":"$conversationId","mode":"AUDIO"}""")
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val callId = json.parseToJsonElement(created.bodyAsText()).jsonObject.getValue("id").jsonPrimitive.content

        val active = client.get("/v1/calls/active") { bearerAuth(bayu.accessToken) }
        assertEquals(callId, json.parseToJsonElement(active.bodyAsText()).jsonObject.getValue("call").jsonObject.getValue("id").jsonPrimitive.content)

        val callerCannotAccept = client.post("/v1/calls/$callId/accept") { bearerAuth(ayu.accessToken) }
        assertEquals(HttpStatusCode.Conflict, callerCannotAccept.status)

        val accepted = client.post("/v1/calls/$callId/accept") { bearerAuth(bayu.accessToken) }
        assertEquals(HttpStatusCode.OK, accepted.status)
        assertEquals(
            "CONNECTING",
            json.parseToJsonElement(accepted.bodyAsText()).jsonObject.getValue("state").jsonPrimitive.content,
        )

        val ended = client.post("/v1/calls/$callId/end") {
            bearerAuth(ayu.accessToken)
            contentType(ContentType.Application.Json)
            setBody("""{"reason":"HANGUP"}""")
        }
        val endedCall = json.parseToJsonElement(ended.bodyAsText()).jsonObject
        assertEquals("ENDED", endedCall.getValue("state").jsonPrimitive.content)
        assertEquals("HANGUP", endedCall.getValue("endReason").jsonPrimitive.content)

        val replayEnd = client.post("/v1/calls/$callId/end") {
            bearerAuth(bayu.accessToken)
            contentType(ContentType.Application.Json)
            setBody("{}")
        }
        assertEquals(HttpStatusCode.Conflict, replayEnd.status)

        val idle = client.get("/v1/calls/active") { bearerAuth(ayu.accessToken) }
        assertTrue("call" !in json.parseToJsonElement(idle.bodyAsText()).jsonObject)

        val turn = client.get("/v1/turn-credentials") { bearerAuth(ayu.accessToken) }
        assertEquals(HttpStatusCode.OK, turn.status)
        val turnBody = json.parseToJsonElement(turn.bodyAsText()).jsonObject
        val iceServer = turnBody.getValue("iceServers").jsonArray.single().jsonObject
        assertTrue(iceServer.getValue("username").jsonPrimitive.content.endsWith(":${ayu.userId}"))
        assertTrue(iceServer.getValue("credential").jsonPrimitive.content.isNotBlank())
        assertEquals(3, iceServer.getValue("urls").jsonArray.size)
    }

    @Test
    fun concurrentCallCreationPreservesSingleActiveCallPerParticipant() = testApplication {
        application { module(callTestConfig("call-concurrency")) }
        val ayu = registerCallUser("ayu-concurrent@example.com", "Ayu")
        val bayu = registerCallUser("bayu-concurrent@example.com", "Bayu")
        val conversation = client.post("/v1/conversations/direct") {
            bearerAuth(ayu.accessToken)
            contentType(ContentType.Application.Json)
            setBody("""{"userId":"${bayu.userId}"}""")
        }
        val conversationId = json.parseToJsonElement(conversation.bodyAsText()).jsonObject.getValue("id").jsonPrimitive.content

        val statuses = coroutineScope {
            listOf(ayu, bayu).map { user -> async {
                client.post("/v1/calls") {
                    bearerAuth(user.accessToken)
                    contentType(ContentType.Application.Json)
                    setBody("""{"conversationId":"$conversationId","mode":"AUDIO"}""")
                }.status
            } }.awaitAll()
        }

        assertEquals(listOf(HttpStatusCode.Created, HttpStatusCode.Conflict), statuses.sortedBy { it.value })
    }

    private suspend fun ApplicationTestBuilder.registerCallUser(email: String, name: String): CallTestUser {
        val response = client.post("/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                """{"email":"$email","password":"correct horse battery","displayName":"$name","platform":"WEB"}""",
            )
        }
        val session: JsonObject = json.parseToJsonElement(response.bodyAsText()).jsonObject
        return CallTestUser(
            userId = session.getValue("user").jsonObject.getValue("id").jsonPrimitive.content,
            accessToken = session.getValue("accessToken").jsonPrimitive.content,
        )
    }
}

private data class CallTestUser(val userId: String, val accessToken: String)

private fun callTestConfig(databaseName: String) = ServerConfig(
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
    turn = TurnConfig("localhost", 3478, "test", "test-turn-secret", 600),
    passwordHashCost = 4,
    allowedOrigins = setOf("http://localhost:8080"),
)
