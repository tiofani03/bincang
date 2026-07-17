package com.tiooooo.bincang.auth

import com.tiooooo.bincang.database.DatabaseFactory
import com.tiooooo.bincang.http.ApiException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

class AuthService(
    private val database: DatabaseFactory,
    private val tokenService: TokenService,
    private val passwordHasher: PasswordHasher = PasswordHasher(),
    private val accountRecoveryService: AccountRecoveryService? = null,
) {
    private val dummyHash = passwordHasher.hash("not-a-real-user-password")

    suspend fun register(request: RegisterRequest): SessionResponse = withContext(Dispatchers.IO) {
        val email = normalizeEmail(request.email)
        validatePassword(request.password)
        val displayName = request.displayName.trim().also(::validateDisplayName)
        val platform = validatePlatform(request.platform)
        val passwordHash = passwordHasher.hash(request.password)
        val userId = UUID.randomUUID().toString()
        val deviceId = UUID.randomUUID().toString()
        val refreshToken = tokenService.createRefreshToken()

        try {
            database.query { connection ->
                transaction(connection) {
                    connection.prepareStatement(
                        """
                        INSERT INTO users(id, email, password_hash, display_name)
                        VALUES (?, ?, ?, ?)
                        """.trimIndent(),
                    ).use { statement ->
                        statement.setString(1, userId)
                        statement.setString(2, email)
                        statement.setString(3, passwordHash)
                        statement.setString(4, displayName)
                        statement.executeUpdate()
                    }
                    insertDevice(connection, deviceId, userId, platform)
                    insertRefreshToken(connection, refreshToken, userId, deviceId)
                    accountRecoveryService?.issueEmailVerification(connection, userId, email)
                }
            }
        } catch (error: SQLException) {
            if (error.sqlState == "23505") {
                throw ApiException(HttpStatusCode.Conflict, "email_exists", "An account already uses this email")
            }
            throw error
        }

        createSession(requireUser(userId), deviceId, refreshToken)
    }

    suspend fun login(request: LoginRequest): SessionResponse = withContext(Dispatchers.IO) {
        val email = normalizeEmail(request.email)
        val platform = validatePlatform(request.platform)
        val user = findUserByEmail(email)
        val passwordIsValid = passwordHasher.verify(request.password, user?.passwordHash ?: dummyHash)
        if (user == null || !passwordIsValid) unauthorizedCredentials()

        val deviceId = UUID.randomUUID().toString()
        val refreshToken = tokenService.createRefreshToken()
        database.query { connection ->
            transaction(connection) {
                insertDevice(connection, deviceId, user.id, platform)
                insertRefreshToken(connection, refreshToken, user.id, deviceId)
            }
        }
        createSession(user, deviceId, refreshToken)
    }

    suspend fun refresh(request: RefreshSessionRequest): SessionResponse = withContext(Dispatchers.IO) {
        val refreshToken = request.refreshToken ?: invalidRefreshToken()
        if (refreshToken.length !in 32..512) invalidRefreshToken()
        val tokenHash = tokenService.hashRefreshToken(refreshToken)
        var rotated: RotatedSession? = null
        var rejected = false
        database.query { connection ->
            transaction(connection) {
                val stored = connection.prepareStatement(
                    """
                    SELECT id, user_id, device_id, expires_at, revoked_at, replaced_by_token_id
                    FROM refresh_tokens
                    WHERE token_hash = ?
                    FOR UPDATE
                    """.trimIndent(),
                ).use { statement ->
                    statement.setString(1, tokenHash)
                    statement.executeQuery().use { result ->
                        if (!result.next()) null else StoredRefreshToken(
                            id = result.getString("id"),
                            userId = result.getString("user_id"),
                            deviceId = result.getString("device_id") ?: invalidRefreshToken(),
                            expiresAt = result.getObject("expires_at", OffsetDateTime::class.java).toInstant(),
                            revokedAt = result.getObject("revoked_at", OffsetDateTime::class.java)?.toInstant(),
                            replacedByTokenId = result.getString("replaced_by_token_id"),
                        )
                    }
                } ?: invalidRefreshToken()

                if (stored.revokedAt != null || !stored.expiresAt.isAfter(Instant.now())) {
                    if (stored.revokedAt != null && stored.replacedByTokenId != null) {
                        connection.prepareStatement(
                            "UPDATE refresh_tokens SET revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP) WHERE user_id = ?",
                        ).use { statement ->
                            statement.setString(1, stored.userId)
                            statement.executeUpdate()
                        }
                    }
                    rejected = true
                } else {
                    val user = findUserById(connection, stored.userId)
                    if (user == null) {
                        rejected = true
                    } else {
                        val replacement = tokenService.createRefreshToken()
                        insertRefreshToken(connection, replacement, stored.userId, stored.deviceId)
                        connection.prepareStatement(
                            "UPDATE refresh_tokens SET revoked_at = CURRENT_TIMESTAMP, replaced_by_token_id = ? WHERE id = ?",
                        ).use { statement ->
                            statement.setString(1, replacement.id)
                            statement.setString(2, stored.id)
                            statement.executeUpdate()
                        }
                        connection.prepareStatement(
                            "UPDATE devices SET last_active_at = CURRENT_TIMESTAMP WHERE id = ? AND user_id = ?",
                        ).use { statement ->
                            statement.setString(1, stored.deviceId)
                            statement.setString(2, stored.userId)
                            statement.executeUpdate()
                        }
                        rotated = RotatedSession(user, stored.deviceId, replacement)
                    }
                }
            }
        }
        if (rejected) invalidRefreshToken()
        val session = rotated ?: invalidRefreshToken()
        createSession(session.user, session.deviceId, session.refreshToken)
    }

    suspend fun logout(userId: String, request: LogoutRequest) = withContext(Dispatchers.IO) {
        val refreshToken = request.refreshToken ?: return@withContext
        if (refreshToken.length !in 32..512) return@withContext
        val tokenHash = tokenService.hashRefreshToken(refreshToken)
        database.query { connection ->
            connection.prepareStatement(
                """
                UPDATE refresh_tokens
                SET revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP)
                WHERE token_hash = ? AND user_id = ?
                """.trimIndent(),
            ).use { statement ->
                statement.setString(1, tokenHash)
                statement.setString(2, userId)
                statement.executeUpdate()
            }
        }
    }

    suspend fun currentUser(userId: String): UserResponse = withContext(Dispatchers.IO) {
        requireUser(userId).toResponse()
    }

    suspend fun deleteAccount(userId: String, request: DeleteAccountRequest) = withContext(Dispatchers.IO) {
        val user = requireUser(userId)
        if (!passwordHasher.verify(request.password, user.passwordHash)) unauthorizedCredentials()
        val replacementHash = passwordHasher.hash(UUID.randomUUID().toString())
        database.query { connection -> transaction(connection) {
            connection.prepareStatement("UPDATE refresh_tokens SET revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP) WHERE user_id = ?").use { it.setString(1, userId); it.executeUpdate() }
            connection.prepareStatement("UPDATE account_tokens SET used_at = COALESCE(used_at, CURRENT_TIMESTAMP) WHERE user_id = ?").use { it.setString(1, userId); it.executeUpdate() }
            connection.prepareStatement("UPDATE email_outbox SET recipient = ?, payload_json = '{}', status = CASE WHEN status IN ('PENDING', 'PROCESSING') THEN 'CANCELLED' ELSE status END, processed_at = CASE WHEN status IN ('PENDING', 'PROCESSING') THEN CURRENT_TIMESTAMP ELSE processed_at END WHERE user_id = ?").use {
                it.setString(1, "deleted+$userId@deleted.invalid"); it.setString(2, userId); it.executeUpdate()
            }
            connection.prepareStatement("DELETE FROM devices WHERE user_id = ?").use { it.setString(1, userId); it.executeUpdate() }
            connection.prepareStatement(
                "UPDATE users SET email = ?, password_hash = ?, display_name = 'Deleted User', avatar_url = NULL, deleted_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
            ).use {
                it.setString(1, "deleted+$userId@deleted.invalid"); it.setString(2, replacementHash); it.setString(3, userId); it.executeUpdate()
            }
        } }
    }

    private fun createSession(user: StoredUser, deviceId: String, refreshToken: NewRefreshToken) = SessionResponse(
        user = user.toResponse(),
        deviceId = deviceId,
        accessToken = tokenService.createAccessToken(user.id, deviceId),
        refreshToken = refreshToken.raw,
        expiresInSeconds = tokenService.accessTokenTtlSeconds,
    )

    private fun requireUser(userId: String): StoredUser = findUserById(userId)
        ?: throw ApiException(HttpStatusCode.Unauthorized, "invalid_session", "The authenticated user no longer exists")

    private fun findUserByEmail(email: String): StoredUser? = database.query { connection ->
        connection.prepareStatement(
            "SELECT id, email, password_hash, display_name, avatar_url, created_at, email_verified_at FROM users WHERE email = ? AND deleted_at IS NULL",
        ).use { statement ->
            statement.setString(1, email)
            statement.executeQuery().use(::readUser)
        }
    }

    private fun findUserById(userId: String): StoredUser? = database.query { connection ->
        findUserById(connection, userId)
    }

    private fun findUserById(connection: Connection, userId: String): StoredUser? =
        connection.prepareStatement(
            "SELECT id, email, password_hash, display_name, avatar_url, created_at, email_verified_at FROM users WHERE id = ? AND deleted_at IS NULL",
        ).use { statement ->
            statement.setString(1, userId)
            statement.executeQuery().use(::readUser)
        }

    private fun readUser(result: ResultSet): StoredUser? {
        if (!result.next()) return null
        return StoredUser(
            id = result.getString("id"),
            email = result.getString("email"),
            passwordHash = result.getString("password_hash"),
            displayName = result.getString("display_name"),
            avatarUrl = result.getString("avatar_url"),
            createdAt = result.getObject("created_at", OffsetDateTime::class.java).toInstant().toString(),
            emailVerified = result.getObject("email_verified_at") != null,
        )
    }

    private fun insertDevice(connection: Connection, deviceId: String, userId: String, platform: String) {
        connection.prepareStatement(
            "INSERT INTO devices(id, user_id, platform) VALUES (?, ?, ?)",
        ).use { statement ->
            statement.setString(1, deviceId)
            statement.setString(2, userId)
            statement.setString(3, platform)
            statement.executeUpdate()
        }
    }

    private fun insertRefreshToken(
        connection: Connection,
        token: NewRefreshToken,
        userId: String,
        deviceId: String,
    ) {
        connection.prepareStatement(
            """
            INSERT INTO refresh_tokens(id, user_id, device_id, token_hash, expires_at)
            VALUES (?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { statement ->
            statement.setString(1, token.id)
            statement.setString(2, userId)
            statement.setString(3, deviceId)
            statement.setString(4, token.hash)
            statement.setObject(5, OffsetDateTime.ofInstant(token.expiresAt, ZoneOffset.UTC))
            statement.executeUpdate()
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

    private fun normalizeEmail(value: String): String {
        val email = value.trim().lowercase()
        if (email.length !in 3..320 || !EMAIL_PATTERN.matches(email)) {
            throw ApiException(
                HttpStatusCode.BadRequest,
                "validation_error",
                "The request contains invalid fields",
                mapOf("email" to "Enter a valid email address"),
            )
        }
        return email
    }

    private fun validatePassword(password: String) {
        if (password.length !in 10..128) {
            throw ApiException(
                HttpStatusCode.BadRequest,
                "validation_error",
                "The request contains invalid fields",
                mapOf("password" to "Password must contain 10 to 128 characters"),
            )
        }
    }

    private fun validateDisplayName(displayName: String) {
        if (displayName.length !in 2..120) {
            throw ApiException(
                HttpStatusCode.BadRequest,
                "validation_error",
                "The request contains invalid fields",
                mapOf("displayName" to "Display name must contain 2 to 120 characters"),
            )
        }
    }

    private fun validatePlatform(value: String): String {
        val platform = value.trim().uppercase()
        if (platform !in SUPPORTED_PLATFORMS) {
            throw ApiException(
                HttpStatusCode.BadRequest,
                "validation_error",
                "The request contains invalid fields",
                mapOf("platform" to "Platform must be ANDROID, IOS, DESKTOP, WEB, or UNKNOWN"),
            )
        }
        return platform
    }

    private fun unauthorizedCredentials(): Nothing = throw ApiException(
        HttpStatusCode.Unauthorized,
        "invalid_credentials",
        "The email or password is incorrect",
    )

    private fun invalidRefreshToken(): Nothing = throw ApiException(
        HttpStatusCode.Unauthorized,
        "invalid_refresh_token",
        "The refresh token is invalid or expired",
    )

    private data class StoredRefreshToken(
        val id: String,
        val userId: String,
        val deviceId: String,
        val expiresAt: Instant,
        val revokedAt: Instant?,
        val replacedByTokenId: String?,
    )

    private data class RotatedSession(
        val user: StoredUser,
        val deviceId: String,
        val refreshToken: NewRefreshToken,
    )

    private companion object {
        val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
        val SUPPORTED_PLATFORMS = setOf("ANDROID", "IOS", "DESKTOP", "WEB", "UNKNOWN")
    }
}
