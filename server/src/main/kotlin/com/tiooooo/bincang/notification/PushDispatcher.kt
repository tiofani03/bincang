package com.tiooooo.bincang.notification

import com.tiooooo.bincang.config.PushConfig
import com.tiooooo.bincang.database.DatabaseFactory
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.Connection
import java.time.Duration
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import com.tiooooo.bincang.observability.AppMetrics

class PushDispatcher(
    private val database: DatabaseFactory,
    private val config: PushConfig,
    private val sender: PushSender = WebhookPushSender(config),
    private val metrics: AppMetrics = AppMetrics.NOOP,
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    fun start(scope: CoroutineScope): Job = scope.launch(Dispatchers.IO) {
        while (isActive) {
            runCatching { dispatchBatch() }
                .onFailure { logger.error("Push outbox dispatch failed", it) }
            delay(config.pollIntervalMillis)
        }
    }

    internal suspend fun dispatchBatch(limit: Int = 25) {
        val deliveries = withContext(Dispatchers.IO) { claim(limit) }
        deliveries.forEach { delivery ->
            runCatching { sender.send(delivery.message) }
                .onSuccess {
                    if (markSent(delivery.message.id)) metrics.pushDelivered()
                }
                .onFailure { error ->
                    metrics.pushDeliveryFailed()
                    logger.warn("Push delivery failed for outbox item {}: {}", delivery.message.id, error.message)
                    markFailed(delivery.message.id, delivery.attemptCount)
                }
        }
    }

    private fun claim(limit: Int): List<ClaimedPush> = database.query { connection ->
        transaction(connection) {
            val items = connection.prepareStatement(
                """
                SELECT o.id, o.type, o.payload_json, o.attempt_count, d.push_token
                FROM notification_outbox o
                JOIN devices d ON d.id = o.device_id
                WHERE o.status IN ('PENDING', 'PROCESSING')
                  AND o.available_at <= CURRENT_TIMESTAMP
                  AND d.push_token IS NOT NULL
                ORDER BY o.created_at
                LIMIT ?
                FOR UPDATE OF o SKIP LOCKED
                """.trimIndent(),
            ).use { statement ->
                statement.setInt(1, limit)
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) add(
                            ClaimedPush(
                                message = PushMessage(
                                    id = result.getString("id"),
                                    token = result.getString("push_token"),
                                    type = result.getString("type"),
                                    data = Json.parseToJsonElement(result.getString("payload_json")) as JsonObject,
                                ),
                                attemptCount = result.getInt("attempt_count"),
                            ),
                        )
                    }
                }
            }
            if (items.isNotEmpty()) {
                connection.prepareStatement(
                    "UPDATE notification_outbox SET status = 'PROCESSING', available_at = ? WHERE id = ?",
                ).use { update ->
                    val leaseUntil = OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(5)
                    items.forEach { item ->
                        update.setObject(1, leaseUntil)
                        update.setString(2, item.message.id)
                        update.addBatch()
                    }
                    update.executeBatch()
                }
            }
            items
        }
    }

    private fun markSent(id: String): Boolean = database.query { connection ->
        connection.prepareStatement(
            "UPDATE notification_outbox SET status = 'SENT', payload_json = '{}', processed_at = CURRENT_TIMESTAMP WHERE id = ? AND status = 'PROCESSING'",
        ).use { it.setString(1, id); it.executeUpdate() == 1 }
    }

    private fun markFailed(id: String, previousAttempts: Int) = database.query { connection ->
        val attempt = previousAttempts + 1
        val permanentlyFailed = attempt >= MAX_ATTEMPTS
        val retryAt = OffsetDateTime.now(ZoneOffset.UTC).plusSeconds((1L shl attempt.coerceAtMost(10)).coerceAtMost(900))
        connection.prepareStatement(
            "UPDATE notification_outbox SET status = ?, attempt_count = ?, available_at = ?, processed_at = ? WHERE id = ? AND status = 'PROCESSING'",
        ).use {
            it.setString(1, if (permanentlyFailed) "FAILED" else "PENDING")
            it.setInt(2, attempt)
            it.setObject(3, retryAt)
            it.setObject(4, if (permanentlyFailed) OffsetDateTime.now(ZoneOffset.UTC) else null)
            it.setString(5, id)
            it.executeUpdate()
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

    private data class ClaimedPush(val message: PushMessage, val attemptCount: Int)

    private companion object {
        const val MAX_ATTEMPTS = 8
    }
}

fun interface PushSender {
    fun send(message: PushMessage)
}

data class PushMessage(val id: String, val token: String, val type: String, val data: JsonObject)

class WebhookPushSender(
    private val config: PushConfig,
    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
) : PushSender {
    private val endpoint = URI.create(config.webhookUrl)

    init {
        require(endpoint.scheme == "https" || endpoint.host in setOf("localhost", "127.0.0.1", "::1")) {
            "Push webhook must use HTTPS outside localhost"
        }
    }

    override fun send(message: PushMessage) {
        val body = buildJsonObject {
            put("deliveryId", message.id)
            put("token", message.token)
            put("type", message.type)
            put("data", message.data)
        }.toString()
        val request = HttpRequest.newBuilder(endpoint)
            .timeout(Duration.ofSeconds(15))
            .header("Content-Type", "application/json")
            .apply { config.bearerToken?.let { header("Authorization", "Bearer $it") } }
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = client.send(request, HttpResponse.BodyHandlers.discarding())
        check(response.statusCode() in 200..299) { "Push gateway returned HTTP ${response.statusCode()}" }
    }
}
