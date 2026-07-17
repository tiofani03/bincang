package com.tiooooo.bincang.device

import com.tiooooo.bincang.database.DatabaseFactory
import com.tiooooo.bincang.http.ApiException
import io.ktor.http.HttpStatusCode
import java.time.OffsetDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DeviceService(private val database: DatabaseFactory) {
    suspend fun list(userId: String, currentDeviceId: String): List<DeviceResponse> = withContext(Dispatchers.IO) {
        database.query { connection ->
            connection.prepareStatement(
                "SELECT id, platform, push_token, last_active_at, created_at FROM devices WHERE user_id = ? ORDER BY last_active_at DESC",
            ).use { statement ->
                statement.setString(1, userId)
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) {
                            add(
                                DeviceResponse(
                                    id = result.getString("id"),
                                    platform = result.getString("platform"),
                                    pushEnabled = result.getString("push_token") != null,
                                    lastActiveAt = result.getObject("last_active_at", OffsetDateTime::class.java).toInstant().toString(),
                                    createdAt = result.getObject("created_at", OffsetDateTime::class.java).toInstant().toString(),
                                    current = result.getString("id") == currentDeviceId,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    suspend fun update(userId: String, deviceId: String, request: UpdateDeviceRequest): DeviceResponse = withContext(Dispatchers.IO) {
        request.pushToken?.let {
            if (it.length !in 16..4096) throw ApiException(HttpStatusCode.BadRequest, "invalid_push_token", "Push token length is invalid")
        }
        database.query { connection ->
            connection.prepareStatement(
                "UPDATE devices SET push_token = ?, last_active_at = CURRENT_TIMESTAMP WHERE id = ? AND user_id = ?",
            ).use { statement ->
                statement.setString(1, request.pushToken)
                statement.setString(2, deviceId)
                statement.setString(3, userId)
                if (statement.executeUpdate() != 1) throw ApiException(HttpStatusCode.NotFound, "device_not_found", "The device does not exist")
            }
        }
        list(userId, deviceId).first { it.id == deviceId }
    }

    suspend fun delete(userId: String, deviceId: String) = withContext(Dispatchers.IO) {
        database.query { connection ->
            connection.autoCommit = false
            try {
                connection.prepareStatement("UPDATE refresh_tokens SET revoked_at = CURRENT_TIMESTAMP WHERE user_id = ? AND device_id = ? AND revoked_at IS NULL")
                    .use { statement -> statement.setString(1, userId); statement.setString(2, deviceId); statement.executeUpdate() }
                val deleted = connection.prepareStatement("DELETE FROM devices WHERE id = ? AND user_id = ?").use { statement ->
                    statement.setString(1, deviceId)
                    statement.setString(2, userId)
                    statement.executeUpdate()
                }
                if (deleted != 1) throw ApiException(HttpStatusCode.NotFound, "device_not_found", "The device does not exist")
                connection.commit()
            } catch (error: Throwable) {
                connection.rollback()
                throw error
            } finally {
                connection.autoCommit = true
            }
        }
    }
}
