package com.tiooooo.bincang.email

import com.tiooooo.bincang.config.DatabaseConfig
import com.tiooooo.bincang.config.EmailConfig
import com.tiooooo.bincang.database.DatabaseFactory
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class EmailDispatcherTest {
    @Test
    fun sendsPendingEmailAndScrubsTokenPayload() = runTest {
        val database = testDatabase("email-dispatch-success")
        val messages = mutableListOf<EmailMessage>()
        seed(database, "EMAIL_VERIFY", "secret token")

        EmailDispatcher(database, config(), EmailSender(messages::add)).dispatchBatch()

        assertEquals(1, messages.size)
        assertContains(messages.single().body, "?verifyToken=secret+token")
        assertEquals("SENT" to "{}", outboxState(database))
        database.close()
    }

    @Test
    fun returnsFailedDeliveryToPendingWithBackoff() = runTest {
        val database = testDatabase("email-dispatch-retry")
        seed(database, "PASSWORD_RESET", "reset-token")

        EmailDispatcher(database, config(), EmailSender { error("SMTP unavailable") }).dispatchBatch()

        assertEquals("PENDING" to "1", outboxState(database, "attempt_count"))
        database.close()
    }

    @Test
    fun accountCancellationWinsOverAnInFlightDelivery() = runTest {
        val database = testDatabase("email-dispatch-cancel-race")
        seed(database, "EMAIL_VERIFY", "secret-token")

        EmailDispatcher(database, config(), EmailSender {
            database.query { connection ->
                connection.createStatement().use { statement ->
                    statement.executeUpdate(
                        "UPDATE email_outbox SET status = 'CANCELLED', payload_json = '{}', processed_at = CURRENT_TIMESTAMP",
                    )
                }
            }
        }).dispatchBatch()

        assertEquals("CANCELLED" to "{}", outboxState(database))
        database.close()
    }

    private fun seed(database: DatabaseFactory, template: String, token: String) {
        database.query { connection ->
            val userId = UUID.randomUUID().toString()
            connection.prepareStatement("INSERT INTO users(id, email, password_hash, display_name) VALUES (?, ?, 'hash', 'Email Test')").use {
                it.setString(1, userId)
                it.setString(2, "$userId@example.com")
                it.executeUpdate()
            }
            connection.prepareStatement("INSERT INTO email_outbox(id, user_id, recipient, template, payload_json) VALUES (?, ?, 'recipient@example.com', ?, ?)").use {
                it.setString(1, UUID.randomUUID().toString())
                it.setString(2, userId)
                it.setString(3, template)
                it.setString(4, "{\"token\":\"$token\"}")
                it.executeUpdate()
            }
        }
    }

    private fun outboxState(database: DatabaseFactory, valueColumn: String = "payload_json"): Pair<String, String> =
        database.query { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT status, $valueColumn FROM email_outbox").use { result ->
                    check(result.next())
                    result.getString("status") to result.getString(valueColumn)
                }
            }
        }

    private fun testDatabase(name: String) = DatabaseFactory(
        DatabaseConfig("jdbc:h2:mem:$name;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "", 2),
    )

    private fun config() = EmailConfig(smtpHost = "unused", webBaseUrl = "http://localhost:8080")
}
