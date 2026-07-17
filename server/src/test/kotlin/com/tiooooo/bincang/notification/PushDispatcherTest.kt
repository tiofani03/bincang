package com.tiooooo.bincang.notification

import com.tiooooo.bincang.config.DatabaseConfig
import com.tiooooo.bincang.config.PushConfig
import com.tiooooo.bincang.database.DatabaseFactory
import java.util.UUID
import java.net.InetSocketAddress
import com.sun.net.httpserver.HttpServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class PushDispatcherTest {
    @Test
    fun sendsPendingPushAndScrubsPayload() = runTest {
        val database = testDatabase("push-dispatch-success")
        val messages = mutableListOf<PushMessage>()
        seed(database)

        PushDispatcher(database, config(), PushSender(messages::add)).dispatchBatch()

        assertEquals(1, messages.size)
        assertEquals("device-push-token-12345", messages.single().token)
        assertEquals("MESSAGE", messages.single().type)
        assertEquals("SENT" to "{}", outboxState(database))
        database.close()
    }

    @Test
    fun returnsFailedPushToPendingWithBackoff() = runTest {
        val database = testDatabase("push-dispatch-retry")
        seed(database)

        PushDispatcher(database, config(), PushSender { error("gateway unavailable") }).dispatchBatch()

        assertEquals("PENDING" to "1", outboxState(database, "attempt_count"))
        database.close()
    }

    @Test
    fun webhookSenderUsesAuthenticatedIdempotentContract() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var requestBody = ""
        var authorization: String? = null
        server.createContext("/push") { exchange ->
            requestBody = exchange.requestBody.bufferedReader().use { it.readText() }
            authorization = exchange.requestHeaders.getFirst("Authorization")
            exchange.sendResponseHeaders(202, -1)
            exchange.close()
        }
        server.start()
        try {
            WebhookPushSender(
                PushConfig("http://127.0.0.1:${server.address.port}/push", "gateway-secret"),
            ).send(PushMessage("delivery-1", "device-token", "MESSAGE", buildJsonObject { put("messageId", "message-1") }))
        } finally {
            server.stop(0)
        }

        assertEquals("Bearer gateway-secret", authorization)
        assertTrue(requestBody.contains("\"deliveryId\":\"delivery-1\""))
        assertTrue(requestBody.contains("\"token\":\"device-token\""))
        assertTrue(requestBody.contains("\"messageId\":\"message-1\""))
    }

    @Test
    fun webhookRejectsPlainHttpOutsideLocalhost() {
        assertFailsWith<IllegalArgumentException> {
            WebhookPushSender(PushConfig("http://push.example.com/deliver"))
        }
    }

    private fun seed(database: DatabaseFactory) {
        database.query { connection ->
            val userId = UUID.randomUUID().toString()
            val deviceId = UUID.randomUUID().toString()
            connection.prepareStatement("INSERT INTO users(id, email, password_hash, display_name) VALUES (?, ?, 'hash', 'Push Test')").use {
                it.setString(1, userId); it.setString(2, "$userId@example.com"); it.executeUpdate()
            }
            connection.prepareStatement("INSERT INTO devices(id, user_id, platform, push_token) VALUES (?, ?, 'ANDROID', 'device-push-token-12345')").use {
                it.setString(1, deviceId); it.setString(2, userId); it.executeUpdate()
            }
            connection.prepareStatement("INSERT INTO notification_outbox(id, user_id, device_id, type, payload_json) VALUES (?, ?, ?, 'MESSAGE', '{\"conversationId\":\"conversation-1\"}')").use {
                it.setString(1, UUID.randomUUID().toString()); it.setString(2, userId); it.setString(3, deviceId); it.executeUpdate()
            }
        }
    }

    private fun outboxState(database: DatabaseFactory, valueColumn: String = "payload_json"): Pair<String, String> =
        database.query { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT status, $valueColumn FROM notification_outbox").use { result ->
                    check(result.next())
                    result.getString("status") to result.getString(valueColumn)
                }
            }
        }

    private fun testDatabase(name: String) = DatabaseFactory(
        DatabaseConfig("jdbc:h2:mem:$name;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "", 2),
    )

    private fun config() = PushConfig(webhookUrl = "http://localhost:9999/push")
}
