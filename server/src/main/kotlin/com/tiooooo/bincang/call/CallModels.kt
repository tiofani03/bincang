package com.tiooooo.bincang.call

import kotlinx.serialization.Serializable

@Serializable
data class CreateCallRequest(
    val conversationId: String,
    val mode: String,
)

@Serializable
data class EndCallRequest(
    val reason: String? = null,
)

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
