package com.tiooooo.bincang.auth

import com.tiooooo.bincang.database.DatabaseFactory
import com.tiooooo.bincang.http.ApiException
import io.ktor.http.HttpStatusCode
import java.sql.Connection
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class AccountRecoveryService(
    private val database: DatabaseFactory,
    private val tokenService: TokenService,
    private val passwordHasher: PasswordHasher,
) {
    suspend fun issueEmailVerification(userId: String, email: String) = issue(userId, email, "EMAIL_VERIFY", 24 * 60 * 60)

    fun issueEmailVerification(connection: Connection, userId: String, email: String) =
        issue(connection, userId, email, "EMAIL_VERIFY", 24 * 60 * 60)

    suspend fun resendEmailVerification(userId: String) = withContext(Dispatchers.IO) {
        val user = database.query { connection ->
            connection.prepareStatement("SELECT email, email_verified_at FROM users WHERE id = ? AND deleted_at IS NULL").use { statement ->
                statement.setString(1, userId)
                statement.executeQuery().use { result ->
                    if (!result.next() || result.getObject("email_verified_at") != null) null else result.getString("email")
                }
            }
        } ?: return@withContext
        issueEmailVerification(userId, user)
    }

    suspend fun verifyEmail(token: String) = consume(token, "EMAIL_VERIFY") { connection, userId ->
        connection.prepareStatement("UPDATE users SET email_verified_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP WHERE id = ?").use {
            it.setString(1, userId); it.executeUpdate()
        }
    }

    suspend fun requestPasswordReset(emailValue: String) = withContext(Dispatchers.IO) {
        val email = emailValue.trim().lowercase()
        val userId = database.query { connection ->
            connection.prepareStatement("SELECT id FROM users WHERE email = ? AND deleted_at IS NULL").use { statement ->
                statement.setString(1, email)
                statement.executeQuery().use { result -> if (result.next()) result.getString("id") else null }
            }
        } ?: return@withContext
        issue(userId, email, "PASSWORD_RESET", 30 * 60)
    }

    suspend fun resetPassword(request: ResetPasswordRequest) {
        validatePassword(request.password)
        val passwordHash = withContext(Dispatchers.Default) { passwordHasher.hash(request.password) }
        consume(request.token, "PASSWORD_RESET") { connection, userId ->
            connection.prepareStatement("UPDATE users SET password_hash = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?").use {
                it.setString(1, passwordHash); it.setString(2, userId); it.executeUpdate()
            }
            connection.prepareStatement("UPDATE refresh_tokens SET revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP) WHERE user_id = ?").use {
                it.setString(1, userId); it.executeUpdate()
            }
        }
    }

    private suspend fun issue(userId: String, email: String, type: String, ttlSeconds: Long) = withContext(Dispatchers.IO) {
        database.query { connection -> transaction(connection) {
            issue(connection, userId, email, type, ttlSeconds)
        } }
    }

    private fun issue(connection: Connection, userId: String, email: String, type: String, ttlSeconds: Long) {
        val token = tokenService.createOpaqueToken(ttlSeconds)
        connection.prepareStatement("UPDATE account_tokens SET used_at = CURRENT_TIMESTAMP WHERE user_id = ? AND type = ? AND used_at IS NULL").use {
            it.setString(1, userId); it.setString(2, type); it.executeUpdate()
        }
        connection.prepareStatement("INSERT INTO account_tokens(id, user_id, type, token_hash, expires_at) VALUES (?, ?, ?, ?, ?)").use {
            it.setString(1, token.id); it.setString(2, userId); it.setString(3, type); it.setString(4, token.hash)
            it.setObject(5, OffsetDateTime.ofInstant(token.expiresAt, ZoneOffset.UTC)); it.executeUpdate()
        }
        connection.prepareStatement("INSERT INTO email_outbox(id, user_id, recipient, template, payload_json) VALUES (?, ?, ?, ?, ?)").use {
            it.setString(1, UUID.randomUUID().toString()); it.setString(2, userId); it.setString(3, email); it.setString(4, type)
            it.setString(5, buildJsonObject { put("token", token.raw) }.toString()); it.executeUpdate()
        }
    }

    private suspend fun consume(rawToken: String, type: String, action: (Connection, String) -> Unit) = withContext(Dispatchers.IO) {
        if (rawToken.length !in 32..512) invalidToken()
        database.query { connection -> transaction(connection) {
            val token = connection.prepareStatement("SELECT id, user_id, expires_at, used_at FROM account_tokens WHERE token_hash = ? AND type = ? FOR UPDATE").use { statement ->
                statement.setString(1, tokenService.hashRefreshToken(rawToken)); statement.setString(2, type)
                statement.executeQuery().use { result ->
                    if (!result.next()) null else AccountToken(result.getString("id"), result.getString("user_id"), result.getObject("expires_at", OffsetDateTime::class.java).toInstant(), result.getObject("used_at") != null)
                }
            } ?: invalidToken()
            if (token.used || !token.expiresAt.isAfter(Instant.now())) invalidToken()
            action(connection, token.userId)
            connection.prepareStatement("UPDATE account_tokens SET used_at = CURRENT_TIMESTAMP WHERE id = ?").use { it.setString(1, token.id); it.executeUpdate() }
        } }
    }

    private fun validatePassword(password: String) {
        if (password.length !in 10..128) throw ApiException(HttpStatusCode.BadRequest, "validation_error", "The request contains invalid fields", mapOf("password" to "Password must contain 10 to 128 characters"))
    }
    private fun invalidToken(): Nothing = throw ApiException(HttpStatusCode.BadRequest, "invalid_account_token", "The account token is invalid or expired")
    private fun <T> transaction(connection: Connection, block: () -> T): T {
        val autoCommit = connection.autoCommit; connection.autoCommit = false
        return try { block().also { connection.commit() } } catch (error: Throwable) { connection.rollback(); throw error } finally { connection.autoCommit = autoCommit }
    }
    private data class AccountToken(val id: String, val userId: String, val expiresAt: Instant, val used: Boolean)
}
