package com.tiooooo.bincang.chat

import com.tiooooo.bincang.api.BincangApiException
import com.tiooooo.bincang.api.ConversationResponse
import com.tiooooo.bincang.api.MessageResponse
import com.tiooooo.bincang.api.RealtimeEvent
import com.tiooooo.bincang.api.UserSummary
import com.tiooooo.bincang.session.SessionController
import com.tiooooo.bincang.session.SessionStorage
import com.tiooooo.bincang.session.platformSecureStorage
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

data class ChatState(
    val loading: Boolean = false,
    val sending: Boolean = false,
    val conversations: List<ConversationResponse> = emptyList(),
    val selectedConversation: ConversationResponse? = null,
    val messages: List<MessageResponse> = emptyList(),
    val nextCursor: String? = null,
    val peerTyping: Boolean = false,
    val searchResults: List<UserSummary> = emptyList(),
    val error: String? = null,
)

class ChatController(
    private val sessionController: SessionController,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val pendingStorage: SessionStorage = platformSecureStorage("pending_messages"),
) {
    private val mutableState = MutableStateFlow(ChatState())
    private val inFlightMessageIds = mutableSetOf<String>()
    private val currentUserId = requireNotNull(sessionController.state.value.session).user.id
    private val pendingMessages = linkedMapOf<String, MessageResponse>()
    val state: StateFlow<ChatState> = mutableState.asStateFlow()

    init {
        restorePendingMessages()
    }

    suspend fun loadConversations() = load {
        val conversations = sessionController.authenticated { token ->
            sessionController.api.listConversations(token)
        }
        val selected = mutableState.value.selectedConversation?.let { current ->
            conversations.firstOrNull { it.id == current.id }
        }
        mutableState.value = mutableState.value.copy(
            loading = false,
            conversations = conversations,
            selectedConversation = selected,
        )
    }

    suspend fun selectConversation(conversation: ConversationResponse) = load {
        val page = sessionController.authenticated { token ->
            sessionController.api.listMessages(token, conversation.id)
        }
        val localPending = pendingMessages.values.filter { it.conversationId == conversation.id }
        val serverMessages = page.items.reversed()
        mutableState.value = mutableState.value.copy(
            loading = false,
            selectedConversation = conversation,
            messages = serverMessages + localPending.filter { pending ->
                serverMessages.none { it.clientMessageId == pending.clientMessageId }
            },
            nextCursor = page.nextCursor,
            searchResults = emptyList(),
        )
        page.items.firstOrNull()?.let { lastMessage ->
            runCatching {
                sessionController.authenticated { token ->
                    sessionController.api.markRead(token, conversation.id, lastMessage.id)
                }
            }
        }
    }

    suspend fun loadOlderMessages() = load {
        val current = mutableState.value
        val conversation = current.selectedConversation ?: return@load
        val cursor = current.nextCursor ?: return@load
        val page = sessionController.authenticated { token ->
            sessionController.api.listMessages(token, conversation.id, cursor)
        }
        mutableState.value = mutableState.value.copy(
            loading = false,
            messages = page.items.reversed() + mutableState.value.messages,
            nextCursor = page.nextCursor,
        )
    }

    suspend fun searchUsers(query: String) = load {
        val results = if (query.isBlank()) {
            emptyList()
        } else {
            sessionController.authenticated { token ->
                sessionController.api.searchUsers(token, query).items
            }
        }
        mutableState.value = mutableState.value.copy(loading = false, searchResults = results)
    }

    suspend fun startConversation(userId: String) = load {
        val conversation = sessionController.authenticated { token ->
            sessionController.api.createDirectConversation(token, userId)
        }
        val conversations = listOf(conversation) + mutableState.value.conversations.filterNot { it.id == conversation.id }
        mutableState.value = mutableState.value.copy(
            loading = false,
            conversations = conversations,
            searchResults = emptyList(),
        )
        selectConversation(conversation)
    }

    suspend fun sendMessage(body: String): Boolean {
        val conversation = mutableState.value.selectedConversation ?: return false
        if (body.isBlank()) return false
        if (pendingMessages.size >= MAX_PENDING_MESSAGES) {
            mutableState.value = mutableState.value.copy(
                error = "Outbox penuh. Coba kirim ulang pesan yang gagal terlebih dahulu.",
            )
            return false
        }
        val clientMessageId = newClientMessageId()
        val optimistic = MessageResponse(
            id = "pending-$clientMessageId",
            conversationId = conversation.id,
            senderId = currentUserId,
            clientMessageId = clientMessageId,
            body = body.trim(),
            kind = "TEXT",
            sentAt = "",
            deliveryState = "SENDING",
        )
        mutableState.value = mutableState.value.copy(
            error = null,
            messages = mutableState.value.messages + optimistic,
        )
        pendingMessages[clientMessageId] = optimistic
        persistPendingMessages()
        return deliver(optimistic)
    }

    suspend fun retryMessage(clientMessageId: String): Boolean {
        val message = pendingMessages[clientMessageId]?.takeIf { it.deliveryState == "FAILED" } ?: return false
        return deliver(message)
    }

    suspend fun retryFailedMessages() {
        pendingMessages.values
            .filter { it.deliveryState == "FAILED" }
            .map { it.clientMessageId }
            .forEach { retryMessage(it) }
    }

    suspend fun resynchronize() {
        val selectedId = mutableState.value.selectedConversation?.id
        loadConversations()
        val selected = selectedId?.let { id -> mutableState.value.conversations.firstOrNull { it.id == id } }
        if (selected != null) selectConversation(selected)
    }

    private suspend fun deliver(pending: MessageResponse): Boolean {
        val clientMessageId = pending.clientMessageId
        if (!inFlightMessageIds.add(clientMessageId)) return false
        val sendingMessage = pending.copy(deliveryState = "SENDING")
        pendingMessages[clientMessageId] = sendingMessage
        persistPendingMessages()
        mutableState.value = mutableState.value.copy(
            sending = true,
            error = null,
            messages = mutableState.value.messages.map {
                if (it.clientMessageId == clientMessageId) it.copy(deliveryState = "SENDING") else it
            },
        )
        return runCatching {
            sessionController.authenticated { token ->
                sessionController.api.sendMessage(token, pending.conversationId, clientMessageId, pending.body)
            }
        }.fold(
            onSuccess = { message ->
                inFlightMessageIds.remove(clientMessageId)
                pendingMessages.remove(clientMessageId)
                persistPendingMessages()
                mutableState.value = mutableState.value.copy(
                    sending = inFlightMessageIds.isNotEmpty(),
                    messages = mutableState.value.messages.map { if (it.clientMessageId == clientMessageId) message else it },
                    conversations = mutableState.value.conversations.map {
                        if (it.id == pending.conversationId) it.copy(lastMessage = message, lastMessageAt = message.sentAt) else it
                    },
                )
                true
            },
            onFailure = { error ->
                inFlightMessageIds.remove(clientMessageId)
                val failedMessage = pending.copy(deliveryState = "FAILED")
                pendingMessages[clientMessageId] = failedMessage
                persistPendingMessages()
                mutableState.value = mutableState.value.copy(
                    sending = inFlightMessageIds.isNotEmpty(),
                    messages = mutableState.value.messages.map {
                        if (it.clientMessageId == clientMessageId) it.copy(deliveryState = "FAILED") else it
                    },
                    error = error.userMessage(),
                )
                false
            },
        )
    }

    fun clearError() {
        mutableState.value = mutableState.value.copy(error = null)
    }

    fun clearSelection() {
        mutableState.value = mutableState.value.copy(selectedConversation = null, messages = emptyList(), nextCursor = null)
    }

    fun handleRealtime(event: RealtimeEvent) {
        when (event.type) {
            "message.created" -> {
                val message = event.payload["message"]?.let { json.decodeFromJsonElement<MessageResponse>(it) } ?: return
                if (pendingMessages.remove(message.clientMessageId) != null) persistPendingMessages()
                val current = mutableState.value
                val visibleMessages = if (current.selectedConversation?.id == message.conversationId) {
                    val existing = current.messages.indexOfFirst {
                        it.id == message.id || it.clientMessageId == message.clientMessageId
                    }
                    if (existing >= 0) current.messages.mapIndexed { index, item -> if (index == existing) message else item }
                    else current.messages + message
                } else {
                    current.messages
                }
                mutableState.value = current.copy(
                    messages = visibleMessages,
                    conversations = current.conversations.map { conversation ->
                        if (conversation.id == message.conversationId) conversation.copy(lastMessage = message, lastMessageAt = message.sentAt) else conversation
                    },
                )
            }
            "message.read" -> {
                val messageId = event.payload["messageId"]?.jsonPrimitive?.contentOrNull ?: return
                mutableState.value = mutableState.value.copy(messages = mutableState.value.messages.map {
                    if (it.id == messageId) it.copy(deliveryState = "READ") else it
                })
            }
            "chat.typing" -> {
                val conversationId = event.payload["conversationId"]?.jsonPrimitive?.contentOrNull ?: return
                val typing = event.payload["typing"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: return
                if (mutableState.value.selectedConversation?.id == conversationId) {
                    mutableState.value = mutableState.value.copy(peerTyping = typing)
                }
            }
        }
    }

    private suspend fun load(block: suspend () -> Unit) {
        mutableState.value = mutableState.value.copy(loading = true, error = null)
        runCatching { block() }.onFailure { error ->
            mutableState.value = mutableState.value.copy(loading = false, error = error.userMessage())
        }
    }

    private fun restorePendingMessages() {
        val restored = pendingStorage.read()?.let { encoded ->
            runCatching { json.decodeFromString<PendingMessageOutbox>(encoded) }.getOrNull()
        }
        if (restored == null) {
            pendingStorage.clear()
            return
        }
        if (restored.userId != currentUserId) {
            pendingStorage.clear()
            return
        }
        restored.messages.takeLast(MAX_PENDING_MESSAGES).forEach { message ->
            pendingMessages[message.clientMessageId] = message.copy(deliveryState = "FAILED")
        }
    }

    private fun persistPendingMessages() {
        if (pendingMessages.isEmpty()) {
            pendingStorage.clear()
        } else {
            pendingStorage.write(
                json.encodeToString(PendingMessageOutbox(currentUserId, pendingMessages.values.toList())),
            )
        }
    }

    private companion object {
        const val MAX_PENDING_MESSAGES = 20
    }
}

@Serializable
private data class PendingMessageOutbox(
    val userId: String,
    val messages: List<MessageResponse>,
)

private fun Throwable.userMessage(): String =
    (this as? BincangApiException)?.message ?: "Tidak dapat terhubung ke server."

private fun newClientMessageId(): String = buildString {
    repeat(16) { append(Random.nextInt(256).toString(16).padStart(2, '0')) }
}
