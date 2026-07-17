package com.tiooooo.bincang.api

import kotlinx.serialization.json.JsonObject

interface BincangApi : AutoCloseable {
    suspend fun register(request: RegisterRequest): SessionResponse
    suspend fun login(request: LoginRequest): SessionResponse
    suspend fun refresh(refreshToken: String): SessionResponse
    suspend fun logout(accessToken: String, refreshToken: String)
    suspend fun verifyEmail(token: String)
    suspend fun forgotPassword(email: String)
    suspend fun resetPassword(token: String, password: String)
    suspend fun resendVerification(accessToken: String)
    suspend fun currentUser(accessToken: String): UserResponse
    suspend fun deleteAccount(accessToken: String, password: String)
    suspend fun listDevices(accessToken: String): List<DeviceResponse>
    suspend fun updateCurrentDevice(accessToken: String, pushToken: String?): DeviceResponse
    suspend fun deleteDevice(accessToken: String, deviceId: String)
    suspend fun searchUsers(accessToken: String, query: String? = null): UserSearchResponse
    suspend fun listConversations(accessToken: String): List<ConversationResponse>
    suspend fun createDirectConversation(accessToken: String, userId: String): ConversationResponse
    suspend fun listMessages(
        accessToken: String,
        conversationId: String,
        cursor: String? = null,
        limit: Int = 50,
    ): MessagePageResponse
    suspend fun sendMessage(
        accessToken: String,
        conversationId: String,
        clientMessageId: String,
        body: String,
    ): MessageResponse
    suspend fun markRead(accessToken: String, conversationId: String, messageId: String)
    suspend fun createRealtimeTicket(accessToken: String): RealtimeTicketResponse
    suspend fun connectRealtime(
        ticket: String,
        onEvent: suspend (RealtimeEvent) -> Unit,
        outgoingEvents: suspend (suspend (String, JsonObject) -> Unit) -> Unit = {},
    )
    suspend fun createCall(accessToken: String, conversationId: String, mode: String): CallResponse
    suspend fun activeCall(accessToken: String): CallResponse?
    suspend fun acceptCall(accessToken: String, callId: String): CallResponse
    suspend fun rejectCall(accessToken: String, callId: String): CallResponse
    suspend fun endCall(accessToken: String, callId: String, reason: String? = null): CallResponse
    suspend fun turnCredentials(accessToken: String): TurnCredentialsResponse
}
