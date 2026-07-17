package com.tiooooo.bincang

import com.tiooooo.bincang.api.BincangApi
import com.tiooooo.bincang.api.BincangApiException
import com.tiooooo.bincang.api.CallResponse
import com.tiooooo.bincang.api.ConversationResponse
import com.tiooooo.bincang.api.DeviceResponse
import com.tiooooo.bincang.api.IceServerResponse
import com.tiooooo.bincang.api.LoginRequest
import com.tiooooo.bincang.api.realtimeCommand
import com.tiooooo.bincang.api.MessagePageResponse
import com.tiooooo.bincang.api.MessageResponse
import com.tiooooo.bincang.api.RealtimeEvent
import com.tiooooo.bincang.api.RealtimeTicketResponse
import com.tiooooo.bincang.api.RegisterRequest
import com.tiooooo.bincang.api.SessionResponse
import com.tiooooo.bincang.api.TurnCredentialsResponse
import com.tiooooo.bincang.api.UserResponse
import com.tiooooo.bincang.api.UserSearchResponse
import com.tiooooo.bincang.api.UserSummary
import com.tiooooo.bincang.call.CallController
import com.tiooooo.bincang.call.CallEngine
import com.tiooooo.bincang.call.CallMediaState
import com.tiooooo.bincang.call.IceCandidate
import com.tiooooo.bincang.call.SessionDescription
import com.tiooooo.bincang.chat.ChatController
import com.tiooooo.bincang.realtime.RealtimeController
import com.tiooooo.bincang.session.SessionController
import com.tiooooo.bincang.session.SessionStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put

class SharedLogicCommonTest {
    @Test
    fun realtimeCommandContainsOnlyClientContractFields() {
        val command = realtimeCommand("call.offer", buildJsonObject { put("callId", "call-1") })

        assertEquals(setOf("type", "payload"), command.keys)
        assertEquals(JsonPrimitive("call.offer"), command["type"])
    }

    @Test
    fun loginPersistsTheSession() = runTest {
        val storage = FakeStorage()
        val api = FakeApi()
        val controller = SessionController(api, storage)

        assertTrue(controller.login("ana@example.com", "password123"))

        assertEquals("access-1", controller.state.value.session?.accessToken)
        assertNotNull(storage.value)
        assertFalse(controller.state.value.submitting)
    }

    @Test
    fun restoreRotatesAnExpiredAccessToken() = runTest {
        val storage = FakeStorage()
        val first = SessionController(FakeApi(), storage)
        first.login("ana@example.com", "password123")
        val api = FakeApi().apply { rejectCurrentToken = true }
        val restored = SessionController(api, storage)

        restored.restore()

        assertEquals("access-2", restored.state.value.session?.accessToken)
        assertEquals(1, api.refreshCount)
        assertFalse(restored.state.value.restoring)
    }

    @Test
    fun chatLoadsConversationAndAppendsAcknowledgedMessage() = runTest {
        val api = FakeApi()
        val session = SessionController(api, FakeStorage())
        session.login("ana@example.com", "password123")
        val controller = ChatController(session, pendingStorage = FakeStorage())

        controller.loadConversations()
        controller.selectConversation(api.conversation)
        val sent = controller.sendMessage("Halo")

        assertTrue(sent)
        assertEquals(api.conversation.id, controller.state.value.selectedConversation?.id)
        assertEquals(listOf("Pesan lama", "Halo"), controller.state.value.messages.map { it.body })
        assertEquals(1, api.markReadCount)
    }

    @Test
    fun failedMessageRetriesWithTheSameIdempotencyKey() = runTest {
        val api = FakeApi().apply { failNextSend = true }
        val session = SessionController(api, FakeStorage())
        session.login("ana@example.com", "password123")
        val pendingStorage = FakeStorage()
        val controller = ChatController(session, pendingStorage = pendingStorage)
        controller.loadConversations()
        controller.selectConversation(api.conversation)

        assertFalse(controller.sendMessage("Coba lagi"))
        val failed = controller.state.value.messages.last()
        assertEquals("FAILED", failed.deliveryState)

        val restored = ChatController(session, pendingStorage = pendingStorage)
        restored.loadConversations()
        restored.selectConversation(api.conversation)
        assertEquals("FAILED", restored.state.value.messages.last().deliveryState)
        assertTrue(restored.retryMessage(failed.clientMessageId))
        assertEquals(listOf(failed.clientMessageId, failed.clientMessageId), api.sentClientMessageIds)
        assertEquals("SENT", restored.state.value.messages.last().deliveryState)
        assertNull(pendingStorage.value)
    }

    @Test
    fun logoutClearsProtectedClientData() = runTest {
        var clientDataCleared = false
        val controller = SessionController(
            api = FakeApi(),
            storage = FakeStorage(),
            clearClientData = { clientDataCleared = true },
        )
        controller.login("ana@example.com", "password123")

        controller.logout()

        assertTrue(clientDataCleared)
        assertNull(controller.state.value.session)
    }

    @Test
    fun realtimeSystemErrorUsesSafeActionableCopyAndCanBeDismissed() {
        val controller = RealtimeController(SessionController(FakeApi(), FakeStorage()))
        val consumed = controller.handleServerEvent(
            RealtimeEvent(
                eventId = "event-1",
                type = "system.error",
                timestamp = "2026-07-17T00:00:00Z",
                payload = buildJsonObject {
                    put("code", "invalid_call_state")
                    put("message", "server text must not be shown directly")
                },
            ),
        )

        assertTrue(consumed)
        assertEquals("invalid_call_state", controller.state.value.errorCode)
        assertEquals("Status panggilan sudah berubah. Sinkronkan ulang panggilan.", controller.state.value.error)

        controller.clearError()
        assertNull(controller.state.value.error)
        assertNull(controller.state.value.errorCode)
    }

    @Test
    fun mediaStartupFailureEndsTheServerCall() = runTest {
        val api = FakeApi()
        val session = SessionController(api, FakeStorage())
        session.login("ana@example.com", "password123")
        val engine = FailingCallEngine()
        val controller = CallController(session, RealtimeController(session), engine)

        controller.start(api.conversation.id, "AUDIO")
        controller.handle(
            RealtimeEvent(
                eventId = "event-call-accepted",
                type = "call.accepted",
                timestamp = "2026-07-17T00:00:00Z",
                payload = buildJsonObject { put("call", api.callJson) },
            ),
        )

        assertEquals("ENDED", controller.state.value.status)
        assertEquals("MEDIA_FAILURE", api.lastEndReason)
        assertTrue(engine.closed)
        assertEquals("Media panggilan tidak dapat dimulai. Periksa izin mikrofon dan kamera.", controller.state.value.error)
    }
}

private class FakeStorage : SessionStorage {
    var value: String? = null
    override fun read(): String? = value
    override fun write(value: String) { this.value = value }
    override fun clear() { value = null }
}

private class FakeApi : BincangApi {
    private val user = UserResponse("user-1", "ana@example.com", "Ana", null, "2026-07-16T00:00:00Z")
    private val participant = UserSummary("user-2", "Budi")
    private val oldMessage = message("message-1", "Pesan lama")
    val conversation = ConversationResponse("conversation-1", participant, oldMessage, oldMessage.sentAt)
    var rejectCurrentToken = false
    var refreshCount = 0
    var markReadCount = 0
    var failNextSend = false
    var lastEndReason: String? = null
    val sentClientMessageIds = mutableListOf<String>()
    private val call = CallResponse(
        id = "call-1",
        conversationId = conversation.id,
        callerId = user.id,
        calleeId = participant.id,
        mode = "AUDIO",
        state = "CONNECTING",
        createdAt = "2026-07-17T00:00:00Z",
    )
    val callJson = kotlinx.serialization.json.Json.encodeToJsonElement(CallResponse.serializer(), call)

    override suspend fun register(request: RegisterRequest): SessionResponse = session(1)
    override suspend fun login(request: LoginRequest): SessionResponse = session(1)
    override suspend fun refresh(refreshToken: String): SessionResponse { refreshCount += 1; return session(2) }
    override suspend fun logout(accessToken: String, refreshToken: String) = Unit
    override suspend fun verifyEmail(token: String) = Unit
    override suspend fun forgotPassword(email: String) = Unit
    override suspend fun resetPassword(token: String, password: String) = Unit
    override suspend fun resendVerification(accessToken: String) = Unit
    override suspend fun currentUser(accessToken: String): UserResponse {
        if (rejectCurrentToken) throw BincangApiException(401, "invalid_token", "Expired")
        return user
    }
    override suspend fun deleteAccount(accessToken: String, password: String) = Unit
    override suspend fun listDevices(accessToken: String): List<DeviceResponse> = emptyList()
    override suspend fun updateCurrentDevice(accessToken: String, pushToken: String?): DeviceResponse = error("unused")
    override suspend fun deleteDevice(accessToken: String, deviceId: String) = Unit
    override suspend fun searchUsers(accessToken: String, query: String?): UserSearchResponse = UserSearchResponse(listOf(participant))
    override suspend fun listConversations(accessToken: String): List<ConversationResponse> = listOf(conversation)
    override suspend fun createDirectConversation(accessToken: String, userId: String): ConversationResponse = conversation
    override suspend fun listMessages(accessToken: String, conversationId: String, cursor: String?, limit: Int): MessagePageResponse = MessagePageResponse(listOf(oldMessage))
    override suspend fun sendMessage(accessToken: String, conversationId: String, clientMessageId: String, body: String): MessageResponse {
        sentClientMessageIds += clientMessageId
        if (failNextSend) {
            failNextSend = false
            error("temporary network failure")
        }
        return message("message-2", body, clientMessageId)
    }
    override suspend fun markRead(accessToken: String, conversationId: String, messageId: String) { markReadCount += 1 }
    override suspend fun createRealtimeTicket(accessToken: String): RealtimeTicketResponse = error("unused")
    override suspend fun connectRealtime(ticket: String, onEvent: suspend (RealtimeEvent) -> Unit, outgoingEvents: suspend (suspend (String, JsonObject) -> Unit) -> Unit) = error("unused")
    override suspend fun createCall(accessToken: String, conversationId: String, mode: String): CallResponse = call.copy(mode = mode, state = "RINGING")
    override suspend fun activeCall(accessToken: String): CallResponse? = null
    override suspend fun acceptCall(accessToken: String, callId: String): CallResponse = error("unused")
    override suspend fun rejectCall(accessToken: String, callId: String): CallResponse = error("unused")
    override suspend fun endCall(accessToken: String, callId: String, reason: String?): CallResponse {
        lastEndReason = reason
        return call.copy(state = "ENDED", endReason = reason)
    }
    override suspend fun turnCredentials(accessToken: String): TurnCredentialsResponse = TurnCredentialsResponse(
        iceServers = listOf(IceServerResponse(listOf("stun:localhost:3478"), "", "")),
        expiresAt = "2026-07-17T00:10:00Z",
    )
    override fun close() = Unit

    private fun session(number: Int) = SessionResponse(user, "device-1", "access-$number", "refresh-$number", 900)
    private fun message(id: String, body: String, clientMessageId: String = id) = MessageResponse(
        id, conversationId = "conversation-1", senderId = user.id, clientMessageId, body, "TEXT", "2026-07-16T00:00:00Z", "SENT",
    )
}

private class FailingCallEngine : CallEngine {
    override val supported: Boolean = true
    override val media: StateFlow<CallMediaState> = MutableStateFlow(CallMediaState())
    var closed: Boolean = false

    override suspend fun prepare(
        mode: String,
        iceServers: List<IceServerResponse>,
        onIceCandidate: (IceCandidate) -> Unit,
    ) {
        error("microphone permission denied")
    }

    override suspend fun createOffer(): SessionDescription = error("unused")
    override suspend fun applyOfferAndCreateAnswer(offer: SessionDescription): SessionDescription = error("unused")
    override suspend fun applyAnswer(answer: SessionDescription) = Unit
    override suspend fun addIceCandidate(candidate: IceCandidate) = Unit
    override fun setMuted(muted: Boolean) = Unit
    override fun setSpeakerEnabled(enabled: Boolean) = Unit
    override fun setCameraEnabled(enabled: Boolean) = Unit
    override fun switchCamera() = Unit
    override fun close() { closed = true }
}
