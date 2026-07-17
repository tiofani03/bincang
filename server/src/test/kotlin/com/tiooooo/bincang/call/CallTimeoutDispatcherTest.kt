package com.tiooooo.bincang.call

import com.tiooooo.bincang.config.CallTimeoutConfig
import com.tiooooo.bincang.config.DatabaseConfig
import com.tiooooo.bincang.database.DatabaseFactory
import com.tiooooo.bincang.realtime.RealtimeHub
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class CallTimeoutDispatcherTest {
    @Test
    fun endsOnlyStaleCallsAndPublishesTerminalEvent() = runTest {
        val database = DatabaseFactory(
            DatabaseConfig("jdbc:h2:mem:call-timeout;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "", 2),
        )
        val hub = RealtimeHub()
        val events = mutableListOf<String>()
        val users = seedUsersAndConversation(database)
        val staleCall = seedCall(database, users, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(2))
        val staleConnectingCall = seedCall(
            database,
            users,
            OffsetDateTime.now(ZoneOffset.UTC),
            state = "CONNECTING",
            answeredAt = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(2),
        )
        val freshCall = seedCall(database, users, OffsetDateTime.now(ZoneOffset.UTC))
        val handles = users.take(2).map { userId -> hub.connect(userId) { events += it } }

        CallTimeoutDispatcher(
            database,
            hub,
            CallTimeoutConfig(ringingTimeoutSeconds = 45, connectingTimeoutSeconds = 90),
        ).dispatchBatch()

        assertEquals("ENDED" to "TIMEOUT", callState(database, staleCall))
        assertEquals("ENDED" to "TIMEOUT", callState(database, staleConnectingCall))
        assertEquals("RINGING" to null, callState(database, freshCall))
        assertEquals(4, events.size)
        assertTrue(events.all { it.contains("\"type\":\"call.ended\"") })
        assertTrue(events.count { it.contains(staleCall) } == 2)
        assertTrue(events.count { it.contains(staleConnectingCall) } == 2)
        handles.forEach(hub::disconnect)
        database.close()
    }

    private fun seedUsersAndConversation(database: DatabaseFactory): List<String> = database.query { connection ->
        val users = listOf(UUID.randomUUID().toString(), UUID.randomUUID().toString())
        users.forEachIndexed { index, userId ->
            connection.prepareStatement(
                "INSERT INTO users(id, email, password_hash, display_name) VALUES (?, ?, 'hash', ?)",
            ).use {
                it.setString(1, userId)
                it.setString(2, "timeout-$index@example.com")
                it.setString(3, "Timeout $index")
                it.executeUpdate()
            }
        }
        val conversationId = UUID.randomUUID().toString()
        connection.prepareStatement("INSERT INTO conversations(id, type, direct_key) VALUES (?, 'DIRECT', ?)").use {
            it.setString(1, conversationId)
            it.setString(2, users.sorted().joinToString(":"))
            it.executeUpdate()
        }
        users.forEach { userId ->
            connection.prepareStatement("INSERT INTO conversation_members(conversation_id, user_id) VALUES (?, ?)").use {
                it.setString(1, conversationId)
                it.setString(2, userId)
                it.executeUpdate()
            }
        }
        users + conversationId
    }

    private fun seedCall(
        database: DatabaseFactory,
        values: List<String>,
        createdAt: OffsetDateTime,
        state: String = "RINGING",
        answeredAt: OffsetDateTime? = null,
    ): String =
        database.query { connection ->
            val callId = UUID.randomUUID().toString()
            connection.prepareStatement(
                "INSERT INTO calls(id, conversation_id, caller_id, callee_id, mode, state, created_at, answered_at) VALUES (?, ?, ?, ?, 'AUDIO', ?, ?, ?)",
            ).use {
                it.setString(1, callId)
                it.setString(2, values[2])
                it.setString(3, values[0])
                it.setString(4, values[1])
                it.setString(5, state)
                it.setObject(6, createdAt)
                it.setObject(7, answeredAt)
                it.executeUpdate()
            }
            callId
        }

    private fun callState(database: DatabaseFactory, callId: String): Pair<String, String?> = database.query { connection ->
        connection.prepareStatement("SELECT state, end_reason FROM calls WHERE id = ?").use {
            it.setString(1, callId)
            it.executeQuery().use { result ->
                check(result.next())
                result.getString("state") to result.getString("end_reason")
            }
        }
    }
}
