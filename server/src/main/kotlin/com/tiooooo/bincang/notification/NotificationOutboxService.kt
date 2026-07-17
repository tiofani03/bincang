package com.tiooooo.bincang.notification

import com.tiooooo.bincang.database.DatabaseFactory
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import com.tiooooo.bincang.observability.AppMetrics

class NotificationOutboxService(
    private val database: DatabaseFactory,
    private val metrics: AppMetrics = AppMetrics.NOOP,
) {
    suspend fun enqueue(userIds: Collection<String>, type: String, payload: JsonObject) = withContext(Dispatchers.IO) {
        val recipients = userIds.distinct()
        if (recipients.isEmpty()) return@withContext
        database.query { connection ->
            val placeholders = recipients.joinToString(",") { "?" }
            connection.prepareStatement(
                "SELECT id, user_id FROM devices WHERE user_id IN ($placeholders) AND push_token IS NOT NULL",
            ).use { statement ->
                recipients.forEachIndexed { index, userId -> statement.setString(index + 1, userId) }
                statement.executeQuery().use { result ->
                    connection.prepareStatement(
                        "INSERT INTO notification_outbox (id, user_id, device_id, type, payload_json) VALUES (?, ?, ?, ?, ?)",
                    ).use { insert ->
                        while (result.next()) {
                            insert.setString(1, UUID.randomUUID().toString())
                            insert.setString(2, result.getString("user_id"))
                            insert.setString(3, result.getString("id"))
                            insert.setString(4, type)
                            insert.setString(5, payload.toString())
                            insert.addBatch()
                        }
                        val inserted = insert.executeBatch().size
                        metrics.notificationOutboxItems(inserted.toLong())
                    }
                }
            }
        }
    }
}
