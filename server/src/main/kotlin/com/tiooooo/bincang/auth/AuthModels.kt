package com.tiooooo.bincang.auth

import kotlinx.serialization.Serializable

@Serializable
data class RegisterRequest(
    val email: String,
    val password: String,
    val displayName: String,
    val platform: String = "UNKNOWN",
)

@Serializable
data class LoginRequest(
    val email: String,
    val password: String,
    val platform: String = "UNKNOWN",
)

@Serializable
data class RefreshSessionRequest(
    val refreshToken: String? = null,
)

@Serializable
data class LogoutRequest(
    val refreshToken: String? = null,
)

@Serializable data class VerifyEmailRequest(val token: String)
@Serializable data class ForgotPasswordRequest(val email: String)
@Serializable data class ResetPasswordRequest(val token: String, val password: String)
@Serializable data class DeleteAccountRequest(val password: String)

@Serializable
data class AcceptedResponse(val accepted: Boolean = true)

@Serializable
data class UserResponse(
    val id: String,
    val email: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val createdAt: String,
    val emailVerified: Boolean = false,
)

@Serializable
data class SessionResponse(
    val user: UserResponse,
    val deviceId: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long,
)

internal data class StoredUser(
    val id: String,
    val email: String,
    val passwordHash: String,
    val displayName: String,
    val avatarUrl: String?,
    val createdAt: String,
    val emailVerified: Boolean,
) {
    fun toResponse() = UserResponse(id, email, displayName, avatarUrl, createdAt, emailVerified)
}
