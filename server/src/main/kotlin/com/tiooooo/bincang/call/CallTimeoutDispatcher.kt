package com.tiooooo.bincang.call

import com.tiooooo.bincang.config.CallTimeoutConfig
import com.tiooooo.bincang.database.DatabaseFactory
import com.tiooooo.bincang.observability.AppMetrics
import com.tiooooo.bincang.realtime.RealtimeHub
import java.sql.Connection
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory

class CallTimeoutDispatcher(
    private val database: DatabaseFactory,
    private val realtimeHub: RealtimeHub,
    private val config: CallTimeoutConfig,
    private val metrics: AppMetrics = AppMetrics.NOOP,
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    fun start(scope: CoroutineScope): Job = scope.launch(Dispatchers.IO) {
        while (isActive) {
            runCatching { dispatchBatch() }
                .onFailure { logger.error("Call timeout dispatch failed", it) }
            delay(config.pollIntervalMillis)
        }
    }

    internal suspend fun dispatchBatch(limit: Int = 50) {
        val expired = withContext(Dispatchers.IO) { claimExpired(limit) }
        expired.forEach { call ->
            metrics.callTimedOut()
            realtimeHub.publish(
                listOf(call.callerId, call.calleeId),
                "call.ended",
                buildJsonObject { put("call", Json.encodeToJsonElement(CallResponse.serializer(), call)) },
            )
        }
    }

    private fun claimExpired(limit: Int): List<CallResponse> = database.query { connection ->
        transaction(connection) {
            val now = OffsetDateTime.now(ZoneOffset.UTC)
            val ringingCutoff = now.minusSeconds(config.ringingTimeoutSeconds)
            val connectingCutoff = now.minusSeconds(config.connectingTimeoutSeconds)
            val candidates = connection.prepareStatement(
                """
                SELECT id, conversation_id, caller_id, callee_id, mode, state,
                       created_at, answered_at, ended_at, end_reason
                FROM calls
                WHERE (state = 'RINGING' AND created_at <= ?)
                   OR (state = 'CONNECTING' AND answered_at <= ?)
                ORDER BY created_at
                LIMIT ?
                FOR UPDATE SKIP LOCKED
                """.trimIndent(),
            ).use { statement ->
                statement.setObject(1, ringingCutoff)
                statement.setObject(2, connectingCutoff)
                statement.setInt(3, limit)
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) {
                            add(
                                CallResponse(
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
                                ),
                            )
                        }
                    }
                }
            }

            candidates.mapNotNull { call ->
                val updated = connection.prepareStatement(
                    "UPDATE calls SET state = 'ENDED', ended_at = ?, end_reason = 'TIMEOUT' WHERE id = ? AND state = ?",
                ).use { statement ->
                    statement.setObject(1, now)
                    statement.setString(2, call.id)
                    statement.setString(3, call.state)
                    statement.executeUpdate()
                }
                call.takeIf { updated == 1 }?.copy(
                    state = "ENDED",
                    endedAt = now.toInstant().toString(),
                    endReason = "TIMEOUT",
                )
            }
        }
    }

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
}
