package com.tiooooo.bincang.chat

import kotlinx.serialization.Serializable

@Serializable
data class UserSummary(
    val id: String,
    val displayName: String,
    val avatarUrl: String? = null,
)

@Serializable
data class CreateDirectConversationRequest(
    val userId: String,
)

@Serializable
data class ConversationResponse(
    val id: String,
    val participant: UserSummary,
    val lastMessage: MessageResponse? = null,
    val lastMessageAt: String? = null,
)

@Serializable
data class SendMessageRequest(
    val clientMessageId: String,
    val body: String,
)

@Serializable
data class MarkReadRequest(
    val messageId: String,
)

@Serializable
data class MessageResponse(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val clientMessageId: String,
    val body: String,
    val kind: String,
    val sentAt: String,
    val deliveryState: String = "SENT",
)

@Serializable
data class MessagePageResponse(
    val items: List<MessageResponse>,
    val nextCursor: String? = null,
)

@Serializable
data class UserSearchResponse(
    val items: List<UserSummary>,
)
