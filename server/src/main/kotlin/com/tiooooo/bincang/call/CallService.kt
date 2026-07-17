package com.tiooooo.bincang.call

import com.tiooooo.bincang.database.DatabaseFactory
import com.tiooooo.bincang.http.ApiException
import com.tiooooo.bincang.realtime.RealtimeHub
import com.tiooooo.bincang.notification.NotificationOutboxService
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.sql.Connection
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID
import com.tiooooo.bincang.observability.AppMetrics

class CallService(
    private val database: DatabaseFactory,
    private val realtimeHub: RealtimeHub,
    private val notificationOutboxService: NotificationOutboxService? = null,
    private val metrics: AppMetrics = AppMetrics.NOOP,
) {
    suspend fun create(userId: String, request: CreateCallRequest): CallResponse {
        val mode = request.mode.trim().uppercase()
        if (mode !in setOf("AUDIO", "VIDEO")) {
            throw ApiException(
                HttpStatusCode.BadRequest,
                "validation_error",
                "The request contains invalid fields",
                mapOf("mode" to "Call mode must be AUDIO or VIDEO"),
            )
        }
        val call = withContext(Dispatchers.IO) {
            database.query { connection ->
                transaction(connection) {
                    val calleeId = conversationPeer(connection, request.conversationId, userId)
                    lockParticipants(connection, userId, calleeId)
                    if (hasActiveCall(connection, userId) || hasActiveCall(connection, calleeId)) {
                        throw ApiException(HttpStatusCode.Conflict, "user_busy", "A call participant is already busy")
                    }
                    val callId = UUID.randomUUID().toString()
                    connection.prepareStatement(
                        """
                        INSERT INTO calls(id, conversation_id, caller_id, callee_id, mode, state)
                        VALUES (?, ?, ?, ?, ?, 'RINGING')
                        """.trimIndent(),
                    ).use { statement ->
                        statement.setString(1, callId)
                        statement.setString(2, request.conversationId)
                        statement.setString(3, userId)
                        statement.setString(4, calleeId)
                        statement.setString(5, mode)
                        statement.executeUpdate()
                    }
                    requireNotNull(findCall(connection, callId))
                }
            }
        }
        metrics.callCreated()
        publishCall(listOf(call.calleeId), "call.ringing", call)
        notificationOutboxService?.enqueue(
            listOf(call.calleeId),
            "call.ringing",
            buildJsonObject {
                put("callId", call.id)
                put("conversationId", call.conversationId)
                put("callerId", call.callerId)
                put("mode", call.mode)
            },
        )
        return call
    }

    suspend fun active(userId: String): CallResponse? = withContext(Dispatchers.IO) {
        database.query { connection ->
            connection.prepareStatement(
                """
                SELECT id, conversation_id, caller_id, callee_id, mode, state,
                       created_at, answered_at, ended_at, end_reason
                FROM calls
                WHERE (caller_id = ? OR callee_id = ?) AND state IN ('RINGING', 'CONNECTING', 'ACTIVE')
                ORDER BY created_at DESC
                LIMIT 1
                """.trimIndent(),
            ).use { statement ->
                statement.setString(1, userId)
                statement.setString(2, userId)
                statement.executeQuery().use(::readCall)
            }
        }
    }

    suspend fun accept(userId: String, callId: String): CallResponse {
        val call = transition(
            userId = userId,
            callId = callId,
            actorColumn = "callee_id",
            expectedState = "RINGING",
            newState = "CONNECTING",
            extraSql = ", answered_at = CURRENT_TIMESTAMP",
        )
        publishCall(listOf(call.callerId, call.calleeId), "call.accepted", call)
        return call
    }

    suspend fun reject(userId: String, callId: String): CallResponse {
        val call = transition(
            userId = userId,
            callId = callId,
            actorColumn = "callee_id",
            expectedState = "RINGING",
            newState = "ENDED",
            extraSql = ", ended_at = CURRENT_TIMESTAMP, end_reason = 'REJECTED'",
        )
        publishCall(listOf(call.callerId, call.calleeId), "call.ended", call)
        return call
    }

    suspend fun end(userId: String, callId: String, request: EndCallRequest): CallResponse {
        val reason = request.reason?.trim()?.uppercase()?.takeIf { it in END_REASONS } ?: "HANGUP"
        val call = withContext(Dispatchers.IO) {
            database.query { connection ->
                val updated = connection.prepareStatement(
                    """
                    UPDATE calls SET state = 'ENDED', ended_at = CURRENT_TIMESTAMP, end_reason = ?
                    WHERE id = ? AND (caller_id = ? OR callee_id = ?) AND state <> 'ENDED'
                    """.trimIndent(),
                ).use { statement ->
                    statement.setString(1, reason)
                    statement.setString(2, callId)
                    statement.setString(3, userId)
                    statement.setString(4, userId)
                    statement.executeUpdate()
                }
                if (updated == 0) invalidCallState(connection, callId, userId)
                requireNotNull(findCall(connection, callId))
            }
        }
        publishCall(listOf(call.callerId, call.calleeId), "call.ended", call)
        return call
    }

    suspend fun forwardSignalling(userId: String, type: String, payload: JsonObject) {
        if (type !in SIGNALLING_EVENTS) return
        val callId = payload["callId"]?.jsonPrimitive?.content
            ?: throw ApiException(HttpStatusCode.BadRequest, "invalid_event", "Signalling payload requires callId")
        val call = withContext(Dispatchers.IO) {
            database.query { connection ->
                val stored = findCall(connection, callId)
                    ?: throw ApiException(HttpStatusCode.NotFound, "call_not_found", "The call does not exist")
                if (userId != stored.callerId && userId != stored.calleeId) {
                    throw ApiException(HttpStatusCode.NotFound, "call_not_found", "The call does not exist")
                }
                if (stored.state !in setOf("CONNECTING", "ACTIVE")) {
                    throw ApiException(HttpStatusCode.Conflict, "invalid_call_state", "The call cannot accept signalling now")
                }
                if (type == "call.offer" && userId != stored.callerId) {
                    throw ApiException(HttpStatusCode.Forbidden, "invalid_signalling_actor", "Only the caller may send an offer")
                }
                if (type == "call.answer" && userId != stored.calleeId) {
                    throw ApiException(HttpStatusCode.Forbidden, "invalid_signalling_actor", "Only the callee may send an answer")
                }
                if (type == "call.answer" && stored.state == "CONNECTING") {
                    connection.prepareStatement("UPDATE calls SET state = 'ACTIVE' WHERE id = ? AND state = 'CONNECTING'")
                        .use { statement ->
                            statement.setString(1, callId)
                            statement.executeUpdate()
                        }
                    requireNotNull(findCall(connection, callId))
                } else {
                    stored
                }
            }
        }
        val recipient = if (userId == call.callerId) call.calleeId else call.callerId
        realtimeHub.publish(
            listOf(recipient),
            type,
            buildJsonObject {
                payload.forEach { (key, value) -> put(key, value) }
                put("fromUserId", userId)
            },
        )
    }

    private suspend fun transition(
        userId: String,
        callId: String,
        actorColumn: String,
        expectedState: String,
        newState: String,
        extraSql: String,
    ): CallResponse = withContext(Dispatchers.IO) {
        database.query { connection ->
            val updated = connection.prepareStatement(
                "UPDATE calls SET state = ?$extraSql WHERE id = ? AND $actorColumn = ? AND state = ?",
            ).use { statement ->
                statement.setString(1, newState)
                statement.setString(2, callId)
                statement.setString(3, userId)
                statement.setString(4, expectedState)
                statement.executeUpdate()
            }
            if (updated == 0) invalidCallState(connection, callId, userId)
            requireNotNull(findCall(connection, callId))
        }
    }

    private fun conversationPeer(connection: Connection, conversationId: String, userId: String): String {
        val members = connection.prepareStatement(
            "SELECT cm.user_id FROM conversation_members cm JOIN users u ON u.id = cm.user_id WHERE cm.conversation_id = ? AND u.deleted_at IS NULL ORDER BY cm.user_id",
        ).use { statement ->
            statement.setString(1, conversationId)
            statement.executeQuery().use { result ->
                buildList { while (result.next()) add(result.getString("user_id")) }
            }
        }
        if (userId !in members || members.size != 2) {
            throw ApiException(HttpStatusCode.NotFound, "conversation_not_found", "The conversation does not exist")
        }
        return members.single { it != userId }
    }

    private fun lockParticipants(connection: Connection, firstUserId: String, secondUserId: String) {
        connection.prepareStatement(
            "SELECT id FROM users WHERE id IN (?, ?) ORDER BY id FOR UPDATE",
        ).use { statement ->
            statement.setString(1, firstUserId)
            statement.setString(2, secondUserId)
            statement.executeQuery().use { result -> while (result.next()) { /* rows remain locked until commit */ } }
        }
    }

    private fun hasActiveCall(connection: Connection, userId: String): Boolean =
        connection.prepareStatement(
            "SELECT 1 FROM calls WHERE (caller_id = ? OR callee_id = ?) AND state IN ('RINGING', 'CONNECTING', 'ACTIVE')",
        ).use { statement ->
            statement.setString(1, userId)
            statement.setString(2, userId)
            statement.executeQuery().use(ResultSet::next)
        }

    private fun invalidCallState(connection: Connection, callId: String, userId: String): Nothing {
        val call = findCall(connection, callId)
        if (call == null || (userId != call.callerId && userId != call.calleeId)) {
            throw ApiException(HttpStatusCode.NotFound, "call_not_found", "The call does not exist")
        }
        throw ApiException(HttpStatusCode.Conflict, "invalid_call_state", "The requested call transition is not allowed")
    }

    private fun findCall(connection: Connection, callId: String): CallResponse? =
        connection.prepareStatement(
            """
            SELECT id, conversation_id, caller_id, callee_id, mode, state,
                   created_at, answered_at, ended_at, end_reason
            FROM calls WHERE id = ?
            """.trimIndent(),
        ).use { statement ->
            statement.setString(1, callId)
            statement.executeQuery().use(::readCall)
        }

    private fun readCall(result: ResultSet): CallResponse? =
        if (!result.next()) null else CallResponse(
            id = result.getString("id"),
            conversationId = result.getString("conversation_id"),
            callerId = result.getString("caller_id"),
            calleeId = result.getString("callee_id"),
            mode = result.getString("mode"),
            state = result.getString("state"),
            createdAt = result.getObject("created_at", OffsetDateTime::class.java).toInstant().toString(),
            answeredAt = result.getObject("answered_at", OffsetDateTime::class.java)?.toInstant()?.toString(),
            endedAt = result.getObject("ended_at", OffsetDateTime::class.java)?.toInstant()?.toString(),
            endReason = result.getString("end_reason"),
        )

    private fun <T> transaction(connection: Connection, block: () -> T): T {
        val autoCommit = connection.autoCommit
        connection.autoCommit = false
        return try {
            block().also { connection.commit() }
        } catch (error: Throwable) {
            connection.rollback()
            throw error
        } finally {
            connection.autoCommit = autoCommit
        }
    }

    private suspend fun publishCall(userIds: List<String>, type: String, call: CallResponse) {
        realtimeHub.publish(
            userIds,
            type,
            buildJsonObject { put("call", Json.encodeToJsonElement(CallResponse.serializer(), call)) },
        )
    }

    private companion object {
        val SIGNALLING_EVENTS = setOf("call.offer", "call.answer", "call.ice_candidate")
        val END_REASONS = setOf("HANGUP", "CANCELLED", "FAILED", "TIMEOUT", "NETWORK_LOST")
    }
}
