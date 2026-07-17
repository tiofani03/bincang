package com.tiooooo.bincang.chat

import com.tiooooo.bincang.database.DatabaseFactory
import com.tiooooo.bincang.http.ApiException
import com.tiooooo.bincang.realtime.RealtimeHub
import com.tiooooo.bincang.notification.NotificationOutboxService
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.tiooooo.bincang.observability.AppMetrics
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.time.OffsetDateTime
import java.util.UUID

class ChatService(
    private val database: DatabaseFactory,
    private val realtimeHub: RealtimeHub,
    private val notificationOutboxService: NotificationOutboxService? = null,
    private val metrics: AppMetrics = AppMetrics.NOOP,
) {
    suspend fun searchUsers(userId: String, query: String?): UserSearchResponse = withContext(Dispatchers.IO) {
        val normalized = query?.trim()?.lowercase().orEmpty()
        val users = database.query { connection ->
            val sql = if (normalized.isEmpty()) {
                """
                SELECT id, display_name, avatar_url
                FROM users
                WHERE id <> ?
                ORDER BY display_name, id
                LIMIT 20
                """.trimIndent()
            } else {
                """
                SELECT id, display_name, avatar_url
                FROM users
                WHERE id <> ? AND (LOWER(display_name) LIKE ? OR LOWER(email) LIKE ?)
                ORDER BY display_name, id
                LIMIT 20
                """.trimIndent()
            }
            connection.prepareStatement(sql).use { statement ->
                statement.setString(1, userId)
                if (normalized.isNotEmpty()) {
                    statement.setString(2, "%$normalized%")
                    statement.setString(3, "%$normalized%")
                }
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) {
                            add(
                                UserSummary(
                                    id = result.getString("id"),
                                    displayName = result.getString("display_name"),
                                    avatarUrl = result.getString("avatar_url"),
                                ),
                            )
                        }
                    }
                }
            }
        }
        UserSearchResponse(users)
    }

    suspend fun listConversations(userId: String): List<ConversationResponse> = withContext(Dispatchers.IO) {
        database.query { connection ->
            connection.prepareStatement(
                """
                SELECT c.id, c.last_message_at, u.id AS participant_id,
                       u.display_name AS participant_name, u.avatar_url AS participant_avatar
                FROM conversations c
                JOIN conversation_members mine ON mine.conversation_id = c.id AND mine.user_id = ?
                JOIN conversation_members other ON other.conversation_id = c.id AND other.user_id <> ?
                JOIN users u ON u.id = other.user_id
                WHERE c.type = 'DIRECT'
                ORDER BY c.last_message_at DESC NULLS LAST, c.created_at DESC
                """.trimIndent(),
            ).use { statement ->
                statement.setString(1, userId)
                statement.setString(2, userId)
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) {
                            val conversationId = result.getString("id")
                            add(
                                ConversationResponse(
                                    id = conversationId,
                                    participant = UserSummary(
                                        id = result.getString("participant_id"),
                                        displayName = result.getString("participant_name"),
                                        avatarUrl = result.getString("participant_avatar"),
                                    ),
                                    lastMessage = findLastMessage(connection, conversationId, userId),
                                    lastMessageAt = result.getObject("last_message_at", OffsetDateTime::class.java)
                                        ?.toInstant()?.toString(),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    suspend fun createDirectConversation(
        userId: String,
        request: CreateDirectConversationRequest,
    ): ConversationResponse = withContext(Dispatchers.IO) {
        if (request.userId == userId) {
            throw ApiException(HttpStatusCode.BadRequest, "invalid_participant", "A direct conversation needs another user")
        }
        val key = listOf(userId, request.userId).sorted().joinToString(":")
        findConversationByKey(key, userId)?.let { return@withContext it }
        val participant = requireUserSummary(request.userId)
        val conversationId = UUID.randomUUID().toString()
        try {
            database.query { connection ->
                transaction(connection) {
                    connection.prepareStatement(
                        "INSERT INTO conversations(id, type, direct_key) VALUES (?, 'DIRECT', ?)",
                    ).use { statement ->
                        statement.setString(1, conversationId)
                        statement.setString(2, key)
                        statement.executeUpdate()
                    }
                    connection.prepareStatement(
                        "INSERT INTO conversation_members(conversation_id, user_id) VALUES (?, ?)",
                    ).use { statement ->
                        listOf(userId, request.userId).forEach { memberId ->
                            statement.setString(1, conversationId)
                            statement.setString(2, memberId)
                            statement.addBatch()
                        }
                        statement.executeBatch()
                    }
                }
            }
        } catch (error: SQLException) {
            if (error.sqlState == "23505") {
                return@withContext findConversationByKey(key, userId)
                    ?: throw error
            }
            if (error.sqlState == "23503") {
                throw ApiException(HttpStatusCode.NotFound, "user_not_found", "The selected user does not exist")
            }
            throw error
        }
        ConversationResponse(conversationId, participant)
    }

    suspend fun listMessages(
        userId: String,
        conversationId: String,
        cursor: String?,
        requestedLimit: Int?,
    ): MessagePageResponse = withContext(Dispatchers.IO) {
        val limit = (requestedLimit ?: 50).coerceIn(1, 100)
        requireMembership(userId, conversationId)
        val cursorTime = cursor?.let { findMessageTime(conversationId, it) }
        val messages = database.query { connection ->
            val sql = buildString {
                append(
                    """
                    SELECT m.id, m.conversation_id, m.sender_id, m.client_message_id,
                           m.body, m.kind, m.sent_at,
                           r.delivered_at, r.read_at
                    FROM messages m
                    LEFT JOIN message_receipts r ON r.message_id = m.id AND r.user_id <> m.sender_id
                    WHERE m.conversation_id = ? AND m.deleted_at IS NULL
                    """.trimIndent(),
                )
                if (cursorTime != null) append(" AND (m.sent_at < ? OR (m.sent_at = ? AND m.id < ?))")
                append(" ORDER BY m.sent_at DESC, m.id DESC LIMIT ?")
            }
            connection.prepareStatement(sql).use { statement ->
                statement.setString(1, conversationId)
                var index = 2
                if (cursorTime != null) {
                    statement.setObject(index++, cursorTime)
                    statement.setObject(index++, cursorTime)
                    statement.setString(index++, cursor)
                }
                statement.setInt(index, limit + 1)
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) add(readMessage(result))
                    }
                }
            }
        }
        val hasMore = messages.size > limit
        val page = messages.take(limit)
        markDelivered(userId, page.filter { it.senderId != userId }.map { it.id })
        MessagePageResponse(
            items = page,
            nextCursor = if (hasMore) page.lastOrNull()?.id else null,
        )
    }

    suspend fun sendMessage(
        userId: String,
        conversationId: String,
        request: SendMessageRequest,
    ): MessageResponse {
        val outcome = withContext(Dispatchers.IO) {
            requireMembership(userId, conversationId)
            val clientMessageId = request.clientMessageId.trim()
            val body = request.body.trim()
            if (clientMessageId.length !in 1..64) {
                throw ApiException(
                    HttpStatusCode.BadRequest,
                    "validation_error",
                    "The request contains invalid fields",
                    mapOf("clientMessageId" to "clientMessageId must contain 1 to 64 characters"),
                )
            }
            if (body.length !in 1..4_000) {
                throw ApiException(
                    HttpStatusCode.BadRequest,
                    "validation_error",
                    "The request contains invalid fields",
                    mapOf("body" to "Message body must contain 1 to 4000 characters"),
                )
            }
            findMessageByClientId(userId, clientMessageId)?.let {
                return@withContext SendOutcome(it, created = false)
            }
            val messageId = UUID.randomUUID().toString()
            try {
                database.query { connection ->
                    transaction(connection) {
                        connection.prepareStatement(
                            """
                            INSERT INTO messages(id, conversation_id, sender_id, client_message_id, body, kind)
                            VALUES (?, ?, ?, ?, ?, 'TEXT')
                            """.trimIndent(),
                        ).use { statement ->
                            statement.setString(1, messageId)
                            statement.setString(2, conversationId)
                            statement.setString(3, userId)
                            statement.setString(4, clientMessageId)
                            statement.setString(5, body)
                            statement.executeUpdate()
                        }
                        connection.prepareStatement(
                            "UPDATE conversations SET last_message_at = CURRENT_TIMESTAMP WHERE id = ?",
                        ).use { statement ->
                            statement.setString(1, conversationId)
                            statement.executeUpdate()
                        }
                    }
                }
            } catch (error: SQLException) {
                if (error.sqlState == "23505") {
                    return@withContext SendOutcome(
                        findMessageByClientId(userId, clientMessageId) ?: throw error,
                        created = false,
                    )
                }
                throw error
            }
            SendOutcome(requireNotNull(findMessageById(messageId)), created = true)
        }
        if (outcome.created) {
            metrics.messageCreated()
            val members = conversationMemberIds(userId, conversationId)
            val payload = buildJsonObject { put("message", Json.encodeToJsonElement(MessageResponse.serializer(), outcome.message)) }
            realtimeHub.publish(
                members,
                "message.created",
                payload,
            )
            notificationOutboxService?.enqueue(
                members.filterNot { it == userId },
                "message.created",
                buildJsonObject {
                    put("conversationId", outcome.message.conversationId)
                    put("messageId", outcome.message.id)
                    put("senderId", outcome.message.senderId)
                },
            )
        }
        return outcome.message
    }

    suspend fun markRead(userId: String, conversationId: String, request: MarkReadRequest) =
        withContext(Dispatchers.IO) {
            requireMembership(userId, conversationId)
            val readTime = findMessageTime(conversationId, request.messageId)
                ?: throw ApiException(HttpStatusCode.NotFound, "message_not_found", "The message does not exist")
            database.query { connection ->
                transaction(connection) {
                    connection.prepareStatement(
                        "UPDATE conversation_members SET last_read_message_id = ? WHERE conversation_id = ? AND user_id = ?",
                    ).use { statement ->
                        statement.setString(1, request.messageId)
                        statement.setString(2, conversationId)
                        statement.setString(3, userId)
                        statement.executeUpdate()
                    }
                    val messageIds = connection.prepareStatement(
                        "SELECT id FROM messages WHERE conversation_id = ? AND sender_id <> ? AND sent_at <= ?",
                    ).use { statement ->
                        statement.setString(1, conversationId)
                        statement.setString(2, userId)
                        statement.setObject(3, readTime)
                        statement.executeQuery().use { result ->
                            buildList { while (result.next()) add(result.getString("id")) }
                        }
                    }
                    messageIds.forEach { upsertReceipt(connection, it, userId, read = true) }
                }
            }
        }.also {
            realtimeHub.publish(
                conversationMemberIds(userId, conversationId).filterNot { it == userId },
                "message.read",
                buildJsonObject {
                    put("conversationId", conversationId)
                    put("userId", userId)
                    put("messageId", request.messageId)
                },
            )
        }

    suspend fun conversationMemberIds(userId: String, conversationId: String): List<String> =
        withContext(Dispatchers.IO) {
            requireMembership(userId, conversationId)
            database.query { connection ->
                connection.prepareStatement(
                    "SELECT user_id FROM conversation_members WHERE conversation_id = ? ORDER BY user_id",
                ).use { statement ->
                    statement.setString(1, conversationId)
                    statement.executeQuery().use { result ->
                        buildList { while (result.next()) add(result.getString("user_id")) }
                    }
                }
            }
        }

    private fun requireMembership(userId: String, conversationId: String) {
        val isMember = database.query { connection ->
            connection.prepareStatement(
                "SELECT 1 FROM conversation_members WHERE conversation_id = ? AND user_id = ?",
            ).use { statement ->
                statement.setString(1, conversationId)
                statement.setString(2, userId)
                statement.executeQuery().use(ResultSet::next)
            }
        }
        if (!isMember) {
            throw ApiException(HttpStatusCode.NotFound, "conversation_not_found", "The conversation does not exist")
        }
    }

    private fun requireUserSummary(userId: String): UserSummary = database.query { connection ->
        connection.prepareStatement("SELECT id, display_name, avatar_url FROM users WHERE id = ?").use { statement ->
            statement.setString(1, userId)
            statement.executeQuery().use { result ->
                if (!result.next()) {
                    throw ApiException(HttpStatusCode.NotFound, "user_not_found", "The selected user does not exist")
                }
                UserSummary(result.getString("id"), result.getString("display_name"), result.getString("avatar_url"))
            }
        }
    }

    private fun findConversationByKey(key: String, userId: String): ConversationResponse? = database.query { connection ->
        connection.prepareStatement(
            """
            SELECT c.id, c.last_message_at, u.id AS participant_id,
                   u.display_name AS participant_name, u.avatar_url AS participant_avatar
            FROM conversations c
            JOIN conversation_members other ON other.conversation_id = c.id AND other.user_id <> ?
            JOIN users u ON u.id = other.user_id
            WHERE c.direct_key = ?
            """.trimIndent(),
        ).use { statement ->
            statement.setString(1, userId)
            statement.setString(2, key)
            statement.executeQuery().use { result ->
                if (!result.next()) null else ConversationResponse(
                    id = result.getString("id"),
                    participant = UserSummary(
                        result.getString("participant_id"),
                        result.getString("participant_name"),
                        result.getString("participant_avatar"),
                    ),
                    lastMessage = findLastMessage(connection, result.getString("id"), userId),
                    lastMessageAt = result.getObject("last_message_at", OffsetDateTime::class.java)
                        ?.toInstant()?.toString(),
                )
            }
        }
    }

    private fun findLastMessage(connection: Connection, conversationId: String, userId: String): MessageResponse? =
        connection.prepareStatement(
            """
            SELECT m.id, m.conversation_id, m.sender_id, m.client_message_id,
                   m.body, m.kind, m.sent_at, r.delivered_at, r.read_at
            FROM messages m
            LEFT JOIN message_receipts r ON r.message_id = m.id AND r.user_id <> m.sender_id
            WHERE m.conversation_id = ? AND m.deleted_at IS NULL
            ORDER BY m.sent_at DESC, m.id DESC
            LIMIT 1
            """.trimIndent(),
        ).use { statement ->
            statement.setString(1, conversationId)
            statement.executeQuery().use { result -> if (result.next()) readMessage(result) else null }
        }

    private fun findMessageByClientId(userId: String, clientMessageId: String): MessageResponse? =
        database.query { connection ->
            connection.prepareStatement(
                """
                SELECT m.id, m.conversation_id, m.sender_id, m.client_message_id,
                       m.body, m.kind, m.sent_at, r.delivered_at, r.read_at
                FROM messages m
                LEFT JOIN message_receipts r ON r.message_id = m.id AND r.user_id <> m.sender_id
                WHERE m.sender_id = ? AND m.client_message_id = ?
                """.trimIndent(),
            ).use { statement ->
                statement.setString(1, userId)
                statement.setString(2, clientMessageId)
                statement.executeQuery().use { result -> if (result.next()) readMessage(result) else null }
            }
        }

    private fun findMessageById(messageId: String): MessageResponse? = database.query { connection ->
        connection.prepareStatement(
            """
            SELECT m.id, m.conversation_id, m.sender_id, m.client_message_id,
                   m.body, m.kind, m.sent_at, r.delivered_at, r.read_at
            FROM messages m
            LEFT JOIN message_receipts r ON r.message_id = m.id AND r.user_id <> m.sender_id
            WHERE m.id = ?
            """.trimIndent(),
        ).use { statement ->
            statement.setString(1, messageId)
            statement.executeQuery().use { result -> if (result.next()) readMessage(result) else null }
        }
    }

    private fun findMessageTime(conversationId: String, messageId: String): OffsetDateTime? = database.query { connection ->
        connection.prepareStatement(
            "SELECT sent_at FROM messages WHERE conversation_id = ? AND id = ?",
        ).use { statement ->
            statement.setString(1, conversationId)
            statement.setString(2, messageId)
            statement.executeQuery().use { result ->
                if (!result.next()) null else result.getObject("sent_at", OffsetDateTime::class.java)
            }
        }
    }

    private fun readMessage(result: ResultSet): MessageResponse {
        val deliveryState = when {
            result.getObject("read_at") != null -> "READ"
            result.getObject("delivered_at") != null -> "DELIVERED"
            else -> "SENT"
        }
        return MessageResponse(
            id = result.getString("id"),
            conversationId = result.getString("conversation_id"),
            senderId = result.getString("sender_id"),
            clientMessageId = result.getString("client_message_id"),
            body = result.getString("body"),
            kind = result.getString("kind"),
            sentAt = result.getObject("sent_at", OffsetDateTime::class.java).toInstant().toString(),
            deliveryState = deliveryState,
        )
    }

    private fun markDelivered(userId: String, messageIds: List<String>) {
        if (messageIds.isEmpty()) return
        database.query { connection ->
            transaction(connection) {
                messageIds.forEach { upsertReceipt(connection, it, userId, read = false) }
            }
        }
    }

    private fun upsertReceipt(connection: Connection, messageId: String, userId: String, read: Boolean) {
        val updateSql = if (read) {
            """
            UPDATE message_receipts
            SET delivered_at = COALESCE(delivered_at, CURRENT_TIMESTAMP), read_at = CURRENT_TIMESTAMP
            WHERE message_id = ? AND user_id = ?
            """.trimIndent()
        } else {
            """
            UPDATE message_receipts SET delivered_at = COALESCE(delivered_at, CURRENT_TIMESTAMP)
            WHERE message_id = ? AND user_id = ?
            """.trimIndent()
        }
        val updated = connection.prepareStatement(updateSql).use { statement ->
            statement.setString(1, messageId)
            statement.setString(2, userId)
            statement.executeUpdate()
        }
        if (updated == 0) {
            val insertSql = if (read) {
                "INSERT INTO message_receipts(message_id, user_id, delivered_at, read_at) VALUES (?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)"
            } else {
                "INSERT INTO message_receipts(message_id, user_id, delivered_at) VALUES (?, ?, CURRENT_TIMESTAMP)"
            }
            connection.prepareStatement(insertSql).use { statement ->
                statement.setString(1, messageId)
                statement.setString(2, userId)
                statement.executeUpdate()
            }
        }
    }

    private fun <T> transaction(connection: Connection, block: () -> T): T {
        val previousAutoCommit = connection.autoCommit
        connection.autoCommit = false
        return try {
            block().also { connection.commit() }
        } catch (error: Throwable) {
            connection.rollback()
            throw error
        } finally {
            connection.autoCommit = previousAutoCommit
        }
    }

    private data class SendOutcome(val message: MessageResponse, val created: Boolean)
}
