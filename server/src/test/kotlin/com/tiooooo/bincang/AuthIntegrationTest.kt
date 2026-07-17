package com.tiooooo.bincang

import com.tiooooo.bincang.config.DatabaseConfig
import com.tiooooo.bincang.config.JwtConfig
import com.tiooooo.bincang.config.ServerConfig
import com.tiooooo.bincang.config.TurnConfig
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import com.tiooooo.bincang.database.DatabaseFactory

class AuthIntegrationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun registerAuthenticateRotateAndRevokeSession() = testApplication {
        application { module(authTestConfig("auth-flow")) }

        val registration = client.post("/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                """{"email":"Ayu@Example.com","password":"correct horse battery","displayName":"Ayu","platform":"ANDROID"}""",
            )
        }
        assertEquals(HttpStatusCode.Created, registration.status)
        val firstSession = json.parseToJsonElement(registration.bodyAsText()).jsonObject
        val firstAccessToken = firstSession.getValue("accessToken").jsonPrimitive.content
        val firstRefreshToken = firstSession.getValue("refreshToken").jsonPrimitive.content

        val me = client.get("/v1/me") { bearerAuth(firstAccessToken) }
        assertEquals(HttpStatusCode.OK, me.status)
        val user = json.parseToJsonElement(me.bodyAsText()).jsonObject
        assertEquals("ayu@example.com", user.getValue("email").jsonPrimitive.content)

        val refresh = client.post("/v1/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$firstRefreshToken"}""")
        }
        assertEquals(HttpStatusCode.OK, refresh.status)
        val secondSession = json.parseToJsonElement(refresh.bodyAsText()).jsonObject
        val secondAccessToken = secondSession.getValue("accessToken").jsonPrimitive.content
        val secondRefreshToken = secondSession.getValue("refreshToken").jsonPrimitive.content
        assertNotEquals(firstAccessToken, secondAccessToken)
        assertNotEquals(firstRefreshToken, secondRefreshToken)

        val replay = client.post("/v1/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$firstRefreshToken"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, replay.status)

        val compromisedFamily = client.post("/v1/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$secondRefreshToken"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, compromisedFamily.status)

        val logout = client.post("/v1/auth/logout") {
            bearerAuth(secondAccessToken)
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$secondRefreshToken"}""")
        }
        assertEquals(HttpStatusCode.NoContent, logout.status)

        val revoked = client.post("/v1/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$secondRefreshToken"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, revoked.status)
    }

    @Test
    fun webSessionRotatesRefreshTokenThroughHttpOnlyCookie() = testApplication {
        application { module(authTestConfig("auth-web-cookie")) }
        val webClient = createClient { install(HttpCookies) }

        val registration = webClient.post("/v1/auth/register") {
            header(HttpHeaders.Origin, "http://localhost:8080")
            contentType(ContentType.Application.Json)
            setBody(
                """{"email":"web@example.com","password":"correct horse battery","displayName":"Web User","platform":"WEB"}""",
            )
        }
        assertEquals(HttpStatusCode.Created, registration.status)
        val firstSession = json.parseToJsonElement(registration.bodyAsText()).jsonObject
        assertEquals("", firstSession.getValue("refreshToken").jsonPrimitive.content)
        val setCookie = registration.headers[HttpHeaders.SetCookie].orEmpty()
        kotlin.test.assertContains(setCookie, "HttpOnly")
        kotlin.test.assertContains(setCookie, "SameSite=Lax")

        assertEquals(HttpStatusCode.Forbidden, webClient.post("/v1/auth/refresh") {
            header(HttpHeaders.Origin, "https://attacker.example")
            contentType(ContentType.Application.Json)
            setBody("{}")
        }.status)

        val refresh = webClient.post("/v1/auth/refresh") {
            header(HttpHeaders.Origin, "http://localhost:8080")
            contentType(ContentType.Application.Json)
            setBody("{}")
        }
        assertEquals(HttpStatusCode.OK, refresh.status)
        val secondSession = json.parseToJsonElement(refresh.bodyAsText()).jsonObject
        val accessToken = secondSession.getValue("accessToken").jsonPrimitive.content
        assertEquals("", secondSession.getValue("refreshToken").jsonPrimitive.content)

        val logout = webClient.post("/v1/auth/logout") {
            header(HttpHeaders.Origin, "http://localhost:8080")
            bearerAuth(accessToken)
            contentType(ContentType.Application.Json)
            setBody("{}")
        }
        assertEquals(HttpStatusCode.NoContent, logout.status)
        assertEquals(
            HttpStatusCode.Unauthorized,
            webClient.post("/v1/auth/refresh") {
                header(HttpHeaders.Origin, "http://localhost:8080")
                contentType(ContentType.Application.Json)
                setBody("{}")
            }.status,
        )
    }

    @Test
    fun verifyEmailAndResetPasswordThroughSingleUseOutboxTokens() = testApplication {
        val config = authTestConfig("auth-account-recovery")
        application { module(config) }
        val registration = client.post("/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"recovery@example.com","password":"original-password","displayName":"Recovery","platform":"ANDROID"}""")
        }
        val session = json.parseToJsonElement(registration.bodyAsText()).jsonObject
        val accessToken = session.getValue("accessToken").jsonPrimitive.content
        val refreshToken = session.getValue("refreshToken").jsonPrimitive.content

        val verificationToken = latestEmailToken(config, "EMAIL_VERIFY")
        assertEquals(HttpStatusCode.OK, client.post("/v1/auth/verify-email") {
            contentType(ContentType.Application.Json); setBody("""{"token":"$verificationToken"}""")
        }.status)
        val me = client.get("/v1/me") { bearerAuth(accessToken) }
        assertTrue(json.parseToJsonElement(me.bodyAsText()).jsonObject.getValue("emailVerified").jsonPrimitive.content.toBoolean())
        assertEquals(HttpStatusCode.BadRequest, client.post("/v1/auth/verify-email") {
            contentType(ContentType.Application.Json); setBody("""{"token":"$verificationToken"}""")
        }.status)

        assertEquals(HttpStatusCode.Accepted, client.post("/v1/auth/forgot-password") {
            contentType(ContentType.Application.Json); setBody("""{"email":"recovery@example.com"}""")
        }.status)
        val resetToken = latestEmailToken(config, "PASSWORD_RESET")
        assertEquals(HttpStatusCode.OK, client.post("/v1/auth/reset-password") {
            contentType(ContentType.Application.Json); setBody("""{"token":"$resetToken","password":"replacement-password"}""")
        }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/v1/auth/refresh") {
            contentType(ContentType.Application.Json); setBody("""{"refreshToken":"$refreshToken"}""")
        }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json); setBody("""{"email":"recovery@example.com","password":"original-password","platform":"ANDROID"}""")
        }.status)
        assertEquals(HttpStatusCode.OK, client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json); setBody("""{"email":"recovery@example.com","password":"replacement-password","platform":"ANDROID"}""")
        }.status)
    }

    @Test
    fun accountDeletionAnonymizesIdentityAndRevokesAccess() = testApplication {
        application { module(authTestConfig("auth-delete-account")) }
        val registration = client.post("/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"delete@example.com","password":"delete-password","displayName":"Delete Me","platform":"ANDROID"}""")
        }
        val session = json.parseToJsonElement(registration.bodyAsText()).jsonObject
        val accessToken = session.getValue("accessToken").jsonPrimitive.content

        assertEquals(HttpStatusCode.Unauthorized, client.delete("/v1/me") {
            bearerAuth(accessToken); contentType(ContentType.Application.Json); setBody("""{"password":"wrong-password"}""")
        }.status)
        assertEquals(HttpStatusCode.NoContent, client.delete("/v1/me") {
            bearerAuth(accessToken); contentType(ContentType.Application.Json); setBody("""{"password":"delete-password"}""")
        }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/me") { bearerAuth(accessToken) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"delete@example.com","password":"delete-password","platform":"ANDROID"}""")
        }.status)
    }

    @Test
    fun duplicateEmailAndInvalidPasswordUseStableErrors() = testApplication {
        application { module(authTestConfig("auth-errors")) }

        val body = """{"email":"ayu@example.com","password":"correct horse battery","displayName":"Ayu","platform":"WEB"}"""
        assertEquals(
            HttpStatusCode.Created,
            client.post("/v1/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }.status,
        )
        assertEquals(
            HttpStatusCode.Conflict,
            client.post("/v1/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }.status,
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.post("/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"ayu@example.com","password":"definitely-wrong","platform":"WEB"}""")
            }.status,
        )
    }

    @Test
    fun loginAttemptsAreRateLimited() = testApplication {
        application { module(authTestConfig("auth-rate-limit")) }
        val body = """{"email":"missing@example.com","password":"definitely-wrong","platform":"WEB"}"""

        repeat(10) {
            assertEquals(HttpStatusCode.Unauthorized, client.post("/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }.status)
        }
        assertEquals(HttpStatusCode.TooManyRequests, client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(body)
        }.status)
    }
}

private fun latestEmailToken(config: ServerConfig, template: String): String = DatabaseFactory(config.database).use { database ->
    val payload = database.query { connection ->
        connection.prepareStatement("SELECT payload_json FROM email_outbox WHERE template = ? ORDER BY created_at DESC LIMIT 1").use { statement ->
            statement.setString(1, template)
            statement.executeQuery().use { result -> check(result.next()); result.getString(1) }
        }
    }
    Json.parseToJsonElement(payload).jsonObject.getValue("token").jsonPrimitive.content
}

private fun authTestConfig(databaseName: String) = ServerConfig(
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
