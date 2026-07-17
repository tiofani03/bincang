package com.tiooooo.bincang.api

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

class BincangApiClient(
    baseUrl: String = defaultApiBaseUrl(),
    private val client: HttpClient = createPlatformHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : BincangApi {
    private val apiBaseUrl = baseUrl.trimEnd('/')
    private val websocketBaseUrl = apiBaseUrl
        .replaceFirst("https://", "wss://")
        .replaceFirst("http://", "ws://")

    override suspend fun register(request: RegisterRequest): SessionResponse =
        client.post("$apiBaseUrl/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }.decode()

    override suspend fun login(request: LoginRequest): SessionResponse =
        client.post("$apiBaseUrl/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }.decode()

    override suspend fun refresh(refreshToken: String): SessionResponse =
        client.post("$apiBaseUrl/v1/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody(RefreshSessionRequest(refreshToken))
        }.decode()

    override suspend fun logout(accessToken: String, refreshToken: String) {
        client.post("$apiBaseUrl/v1/auth/logout") {
            bearerAuth(accessToken)
            contentType(ContentType.Application.Json)
            setBody(LogoutRequest(refreshToken))
        }.ensureSuccess()
    }

    override suspend fun verifyEmail(token: String) {
        client.post("$apiBaseUrl/v1/auth/verify-email") {
            contentType(ContentType.Application.Json); setBody(VerifyEmailRequest(token))
        }.ensureSuccess()
    }

    override suspend fun forgotPassword(email: String) {
        client.post("$apiBaseUrl/v1/auth/forgot-password") {
            contentType(ContentType.Application.Json); setBody(ForgotPasswordRequest(email))
        }.ensureSuccess()
    }

    override suspend fun resetPassword(token: String, password: String) {
        client.post("$apiBaseUrl/v1/auth/reset-password") {
            contentType(ContentType.Application.Json); setBody(ResetPasswordRequest(token, password))
        }.ensureSuccess()
    }

    override suspend fun resendVerification(accessToken: String) {
        client.post("$apiBaseUrl/v1/auth/resend-verification") { bearerAuth(accessToken) }.ensureSuccess()
    }

    override suspend fun currentUser(accessToken: String): UserResponse =
        client.get("$apiBaseUrl/v1/me") { bearerAuth(accessToken) }.decode()

    override suspend fun deleteAccount(accessToken: String, password: String) {
        client.delete("$apiBaseUrl/v1/me") {
            bearerAuth(accessToken)
            contentType(ContentType.Application.Json)
            setBody(DeleteAccountRequest(password))
        }.ensureSuccess()
    }

    override suspend fun listDevices(accessToken: String): List<DeviceResponse> =
        client.get("$apiBaseUrl/v1/devices") { bearerAuth(accessToken) }.decode()

    override suspend fun updateCurrentDevice(accessToken: String, pushToken: String?): DeviceResponse =
        client.put("$apiBaseUrl/v1/devices/current") {
            bearerAuth(accessToken)
            contentType(ContentType.Application.Json)
            setBody(UpdateDeviceRequest(pushToken))
        }.decode()

    override suspend fun deleteDevice(accessToken: String, deviceId: String) {
        client.delete("$apiBaseUrl/v1/devices/$deviceId") { bearerAuth(accessToken) }.ensureSuccess()
    }

    override suspend fun searchUsers(accessToken: String, query: String?): UserSearchResponse =
        client.get("$apiBaseUrl/v1/users") {
            bearerAuth(accessToken)
            query?.takeIf(String::isNotBlank)?.let { parameter("query", it) }
        }.decode()

    override suspend fun listConversations(accessToken: String): List<ConversationResponse> =
        client.get("$apiBaseUrl/v1/conversations") { bearerAuth(accessToken) }.decode()

    override suspend fun createDirectConversation(accessToken: String, userId: String): ConversationResponse =
        client.post("$apiBaseUrl/v1/conversations/direct") {
            bearerAuth(accessToken)
            contentType(ContentType.Application.Json)
            setBody(CreateDirectConversationRequest(userId))
        }.decode()

    override suspend fun listMessages(
        accessToken: String,
        conversationId: String,
        cursor: String?,
        limit: Int,
    ): MessagePageResponse = client.get("$apiBaseUrl/v1/conversations/$conversationId/messages") {
        bearerAuth(accessToken)
        cursor?.let { parameter("cursor", it) }
        parameter("limit", limit)
    }.decode()

    override suspend fun sendMessage(
        accessToken: String,
        conversationId: String,
        clientMessageId: String,
        body: String,
    ): MessageResponse = client.post("$apiBaseUrl/v1/conversations/$conversationId/messages") {
        bearerAuth(accessToken)
        contentType(ContentType.Application.Json)
        setBody(SendMessageRequest(clientMessageId, body))
    }.decode()

    override suspend fun markRead(accessToken: String, conversationId: String, messageId: String) {
        client.post("$apiBaseUrl/v1/conversations/$conversationId/read") {
            bearerAuth(accessToken)
            contentType(ContentType.Application.Json)
            setBody(MarkReadRequest(messageId))
        }.ensureSuccess()
    }

    override suspend fun createRealtimeTicket(accessToken: String): RealtimeTicketResponse =
        client.post("$apiBaseUrl/v1/realtime/ticket") { bearerAuth(accessToken) }.decode()

    override suspend fun connectRealtime(
        ticket: String,
        onEvent: suspend (RealtimeEvent) -> Unit,
        outgoingEvents: suspend (suspend (String, JsonObject) -> Unit) -> Unit,
    ) {
        client.webSocket("$websocketBaseUrl/v1/realtime?ticket=$ticket") {
            coroutineScope {
                launch {
                    outgoingEvents { type, payload ->
                        send(json.encodeToString(realtimeCommand(type, payload)))
                    }
                }
                for (frame in incoming) {
                    if (frame is Frame.Text) {
                        onEvent(json.decodeFromString(frame.readText()))
                    }
                }
            }
        }
    }

    override suspend fun createCall(accessToken: String, conversationId: String, mode: String): CallResponse =
        client.post("$apiBaseUrl/v1/calls") {
            bearerAuth(accessToken)
            contentType(ContentType.Application.Json)
            setBody(CreateCallRequest(conversationId, mode))
        }.decode()

    override suspend fun activeCall(accessToken: String): CallResponse? =
        client.get("$apiBaseUrl/v1/calls/active") { bearerAuth(accessToken) }
            .decode<ActiveCallResponse>()
            .call

    override suspend fun acceptCall(accessToken: String, callId: String): CallResponse =
        client.post("$apiBaseUrl/v1/calls/$callId/accept") { bearerAuth(accessToken) }.decode()

    override suspend fun rejectCall(accessToken: String, callId: String): CallResponse =
        client.post("$apiBaseUrl/v1/calls/$callId/reject") { bearerAuth(accessToken) }.decode()

    override suspend fun endCall(accessToken: String, callId: String, reason: String?): CallResponse =
        client.post("$apiBaseUrl/v1/calls/$callId/end") {
            bearerAuth(accessToken)
            contentType(ContentType.Application.Json)
            setBody(EndCallRequest(reason))
        }.decode()

    override suspend fun turnCredentials(accessToken: String): TurnCredentialsResponse =
        client.get("$apiBaseUrl/v1/turn-credentials") { bearerAuth(accessToken) }.decode()

    override fun close() {
        client.close()
    }

    private suspend inline fun <reified T> HttpResponse.decode(): T {
        ensureSuccess()
        return body()
    }

    private suspend fun HttpResponse.ensureSuccess() {
        if (status.isSuccess()) return
        val envelope = runCatching { body<ApiErrorEnvelope>() }.getOrNull()
        throw BincangApiException(
            statusCode = status.value,
            code = envelope?.error?.code ?: "http_${status.value}",
            message = envelope?.error?.message ?: "Request failed with ${status.value}",
            details = envelope?.error?.details.orEmpty(),
        )
    }
}

internal fun realtimeCommand(type: String, payload: JsonObject): JsonObject = buildJsonObject {
    put("type", type)
    put("payload", payload)
}
