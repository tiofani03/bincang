package com.tiooooo.bincang.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class RegisterRequest(
    val email: String,
    val password: String,
    val displayName: String,
    val platform: String,
)

@Serializable
data class LoginRequest(
    val email: String,
    val password: String,
    val platform: String,
)

@Serializable
data class RefreshSessionRequest(val refreshToken: String)

@Serializable
data class LogoutRequest(val refreshToken: String)
@Serializable data class VerifyEmailRequest(val token: String)
@Serializable data class ForgotPasswordRequest(val email: String)
@Serializable data class ResetPasswordRequest(val token: String, val password: String)
@Serializable data class DeleteAccountRequest(val password: String)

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

@Serializable
data class UpdateDeviceRequest(val pushToken: String? = null)

@Serializable
data class DeviceResponse(
    val id: String,
    val platform: String,
    val pushEnabled: Boolean,
    val lastActiveAt: String,
    val createdAt: String,
    val current: Boolean,
)

@Serializable
data class UserSummary(
    val id: String,
    val displayName: String,
    val avatarUrl: String? = null,
)

@Serializable
data class UserSearchResponse(val items: List<UserSummary>)

@Serializable
data class CreateDirectConversationRequest(val userId: String)

@Serializable
data class ConversationResponse(
    val id: String,
    val participant: UserSummary,
    val lastMessage: MessageResponse? = null,
    val lastMessageAt: String? = null,
)

@Serializable
data class SendMessageRequest(val clientMessageId: String, val body: String)

@Serializable
data class MarkReadRequest(val messageId: String)

@Serializable
data class MessageResponse(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val clientMessageId: String,
    val body: String,
    val kind: String,
    val sentAt: String,
    val deliveryState: String,
)

@Serializable
data class MessagePageResponse(
    val items: List<MessageResponse>,
    val nextCursor: String? = null,
)

@Serializable
data class RealtimeTicketResponse(val ticket: String, val expiresInSeconds: Long)

@Serializable
data class RealtimeEvent(
    val eventId: String,
    val type: String,
    val timestamp: String,
    val payload: JsonObject,
)

@Serializable
data class CreateCallRequest(val conversationId: String, val mode: String)

@Serializable
data class EndCallRequest(val reason: String? = null)

@Serializable
data class CallResponse(
    val id: String,
    val conversationId: String,
    val callerId: String,
    val calleeId: String,
    val mode: String,
    val state: String,
    val createdAt: String,
    val answeredAt: String? = null,
    val endedAt: String? = null,
    val endReason: String? = null,
)

@Serializable
data class ActiveCallResponse(val call: CallResponse? = null)

@Serializable
data class IceServerResponse(
    val urls: List<String>,
    val username: String,
    val credential: String,
)

@Serializable
data class TurnCredentialsResponse(
    val iceServers: List<IceServerResponse>,
    val expiresAt: String,
)

@Serializable
data class ApiErrorEnvelope(val error: ApiErrorBody)

@Serializable
data class ApiErrorBody(
    val code: String,
    val message: String,
    val details: Map<String, String> = emptyMap(),
)

class BincangApiException(
    val statusCode: Int,
    val code: String,
    override val message: String,
    val details: Map<String, String> = emptyMap(),
) : RuntimeException(message)
