package com.tiooooo.bincang.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import com.tiooooo.bincang.config.JwtConfig
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.Date
import java.util.UUID

class TokenService(private val config: JwtConfig) {
    private val algorithm = Algorithm.HMAC256(config.secret)
    private val random = SecureRandom()

    val verifier: JWTVerifier = JWT.require(algorithm)
        .withIssuer(config.issuer)
        .withAudience(config.audience)
        .withClaim("type", "access")
        .build()

    val accessTokenTtlSeconds: Long = config.accessTokenTtlSeconds

    fun createAccessToken(userId: String, deviceId: String, now: Instant = Instant.now()): String =
        JWT.create()
            .withJWTId(UUID.randomUUID().toString())
            .withIssuer(config.issuer)
            .withAudience(config.audience)
            .withSubject(userId)
            .withClaim("deviceId", deviceId)
            .withClaim("type", "access")
            .withIssuedAt(Date.from(now))
            .withExpiresAt(Date.from(now.plusSeconds(config.accessTokenTtlSeconds)))
            .sign(algorithm)

    fun createRefreshToken(now: Instant = Instant.now()): NewRefreshToken {
        val token = createOpaqueToken(config.refreshTokenTtlSeconds, now)
        return NewRefreshToken(token.id, token.raw, token.hash, token.expiresAt)
    }

    fun createOpaqueToken(ttlSeconds: Long, now: Instant = Instant.now()): NewOpaqueToken {
        val bytes = ByteArray(48).also(random::nextBytes)
        val raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        return NewOpaqueToken(
            id = UUID.randomUUID().toString(),
            raw = raw,
            hash = hashRefreshToken(raw),
            expiresAt = now.plusSeconds(ttlSeconds),
        )
    }

    fun hashRefreshToken(token: String): String = MessageDigest.getInstance("SHA-256")
        .digest(token.toByteArray(Charsets.UTF_8))
        .joinToString(separator = "") { byte -> "%02x".format(byte) }
}

data class NewRefreshToken(
    val id: String,
    val raw: String,
    val hash: String,
    val expiresAt: Instant,
)

data class NewOpaqueToken(
    val id: String,
    val raw: String,
    val hash: String,
    val expiresAt: Instant,
)
