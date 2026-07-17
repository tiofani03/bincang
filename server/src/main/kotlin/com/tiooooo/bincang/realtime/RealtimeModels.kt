package com.tiooooo.bincang.realtime

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class RealtimeTicketResponse(
    val ticket: String,
    val expiresInSeconds: Long,
)

@Serializable
data class RealtimeEvent(
    val eventId: String,
    val type: String,
    val timestamp: String,
    val payload: JsonObject,
)
