package com.tiooooo.bincang.realtime

import com.tiooooo.bincang.auth.ACCESS_TOKEN_AUTH
import com.tiooooo.bincang.auth.authenticatedUserId
import com.tiooooo.bincang.chat.ChatService
import com.tiooooo.bincang.call.CallService
import com.tiooooo.bincang.http.ApiException
import com.tiooooo.bincang.http.RateLimitService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.application.log
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

fun Route.realtimeRoutes(
    ticketService: RealtimeTicketService,
    hub: RealtimeHub,
    chatService: ChatService,
    callService: CallService,
    rateLimitService: RateLimitService,
) {
    authenticate(ACCESS_TOKEN_AUTH) {
        post("/v1/realtime/ticket") {
            call.respond(ticketService.create(call.authenticatedUserId()))
        }
    }

    webSocket("/v1/realtime") {
        val ticket = call.request.queryParameters["ticket"]
        val userId = ticket?.let { ticketService.consume(it) }
        if (userId == null) {
            close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "A valid realtime ticket is required"))
            return@webSocket
        }

        val handle = hub.connect(userId) { encoded -> send(Frame.Text(encoded)) }
        hub.publish(
            listOf(userId),
            "presence.changed",
            buildJsonObject {
                put("userId", userId)
                put("online", true)
            },
        )
        try {
            for (frame in incoming) {
                if (frame !is Frame.Text) continue
                try {
                    rateLimitService.requireAllowed("realtime-event", userId, 240, 60)
                    handleInboundEvent(userId, frame.readText(), chatService, callService, hub)
                } catch (error: ApiException) {
                    hub.publishSystemError(userId, error.code, error.message, error.details)
                } catch (error: Throwable) {
                    call.application.log.warn("Unexpected realtime command failure", error)
                    hub.publishSystemError(userId, "internal_error", "The server could not process the realtime command")
                }
            }
        } finally {
            hub.disconnect(handle)
        }
    }
}

private suspend fun handleInboundEvent(
    userId: String,
    text: String,
    chatService: ChatService,
    callService: CallService,
    hub: RealtimeHub,
) {
    val event = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
        ?: invalidEvent("frame", "Frame must be a JSON object")
    event.requireOnly("type", "payload")
    val type = event.requireString("type")
    val payload = event.requireObject("payload")
    when (type) {
        "chat.typing" -> {
            payload.requireOnly("conversationId", "typing")
            val conversationId = payload.requireUuid("conversationId")
            val typing = payload.requireBoolean("typing")
            val members = chatService.conversationMemberIds(userId, conversationId)
            hub.publish(
                members.filterNot { it == userId },
                "chat.typing",
                buildJsonObject {
                    put("conversationId", conversationId)
                    put("userId", userId)
                    put("typing", typing)
                },
            )
        }
        "call.offer", "call.answer" -> {
            payload.requireOnly("callId", "description")
            payload.requireUuid("callId")
            val description = payload.requireObject("description")
            description.requireOnly("type", "sdp")
            val descriptionType = description.requireString("type")
            val expectedType = if (type == "call.offer") "offer" else "answer"
            if (descriptionType != expectedType) invalidEvent("description.type", "Expected $expectedType")
            description.requireString("sdp", maxLength = 60_000)
            callService.forwardSignalling(userId, type, payload)
        }
        "call.ice_candidate" -> {
            payload.requireOnly("callId", "candidate")
            payload.requireUuid("callId")
            val candidate = payload.requireObject("candidate")
            candidate.requireOnly("candidate", "sdpMid", "sdpMLineIndex", "usernameFragment")
            candidate.requireString("candidate", maxLength = 16_384, allowBlank = true)
            candidate.optionalString("sdpMid", 256)
            candidate.optionalNonNegativeInt("sdpMLineIndex")
            candidate.optionalString("usernameFragment", 256)
            callService.forwardSignalling(userId, type, payload)
        }
        else -> invalidEvent("type", "Unsupported realtime command")
    }
}

private suspend fun RealtimeHub.publishSystemError(
    userId: String,
    code: String,
    message: String,
    details: Map<String, String> = emptyMap(),
) = publish(
    listOf(userId),
    "system.error",
    buildJsonObject {
        put("code", code)
        put("message", message)
        if (details.isNotEmpty()) {
            put("details", buildJsonObject { details.forEach { (field, detail) -> put(field, detail) } })
        }
    },
)

private fun JsonObject.requireOnly(vararg allowed: String) {
    val unexpected = keys - allowed.toSet()
    if (unexpected.isNotEmpty()) invalidEvent(unexpected.first(), "Unexpected field")
}

private fun JsonObject.requireObject(name: String): JsonObject = this[name] as? JsonObject
    ?: invalidEvent(name, "Field must be an object")

private fun JsonObject.requireString(name: String, maxLength: Int = 256, allowBlank: Boolean = false): String {
    val primitive = this[name] as? JsonPrimitive
    val value = primitive?.takeIf(JsonPrimitive::isString)?.contentOrNull
    if (value == null || (!allowBlank && value.isBlank()) || value.length > maxLength) {
        val blankRule = if (allowBlank) "a string" else "a non-blank string"
        invalidEvent(name, "Field must be $blankRule of at most $maxLength characters")
    }
    return value
}

private fun JsonObject.requireUuid(name: String): String = requireString(name, 36).also { value ->
    if (value.length != 36 || runCatching { UUID.fromString(value) }.isFailure) invalidEvent(name, "Field must be a UUID")
}

private fun JsonObject.requireBoolean(name: String): Boolean {
    val primitive = this[name] as? JsonPrimitive
    return primitive?.takeUnless(JsonPrimitive::isString)?.booleanOrNull
        ?: invalidEvent(name, "Field must be a boolean")
}

private fun JsonObject.optionalString(name: String, maxLength: Int) {
    val value = this[name] ?: return
    if (value === JsonNull) return
    val primitive = value as? JsonPrimitive
    val content = primitive?.takeIf(JsonPrimitive::isString)?.contentOrNull
    if (content == null || content.length > maxLength) invalidEvent(name, "Field must be null or a string of at most $maxLength characters")
}

private fun JsonObject.optionalNonNegativeInt(name: String) {
    val value = this[name] ?: return
    if (value === JsonNull) return
    val number = (value as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString)?.intOrNull
    if (number == null || number < 0) invalidEvent(name, "Field must be null or a non-negative integer")
}

private fun invalidEvent(field: String, message: String): Nothing = throw ApiException(
    HttpStatusCode.BadRequest,
    "invalid_event",
    "The realtime command is invalid",
    mapOf(field to message),
)
