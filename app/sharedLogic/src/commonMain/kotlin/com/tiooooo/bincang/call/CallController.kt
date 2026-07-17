package com.tiooooo.bincang.call

import com.tiooooo.bincang.api.CallResponse
import com.tiooooo.bincang.api.RealtimeEvent
import com.tiooooo.bincang.realtime.RealtimeController
import com.tiooooo.bincang.session.SessionController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class CallState(
    val call: CallResponse? = null,
    val status: String = "IDLE",
    val incoming: Boolean = false,
    val muted: Boolean = false,
    val speakerEnabled: Boolean = false,
    val cameraEnabled: Boolean = true,
    val mediaSupported: Boolean = false,
    val error: String? = null,
)

class CallController(
    private val sessionController: SessionController,
    private val realtimeController: RealtimeController,
    private val engine: CallEngine = createPlatformCallEngine(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AutoCloseable {
    private val mutableState = MutableStateFlow(CallState(mediaSupported = engine.supported))
    private val pendingCandidates = mutableListOf<IceCandidate>()
    val state: StateFlow<CallState> = mutableState.asStateFlow()
    val media: StateFlow<CallMediaState> = engine.media

    suspend fun start(conversationId: String, mode: String) = runAction {
        val call = sessionController.authenticated { token -> sessionController.api.createCall(token, conversationId, mode) }
        mutableState.value = CallState(call = call, status = "OUTGOING_RINGING", mediaSupported = engine.supported)
    }

    suspend fun resynchronize() = runAction {
        val active = sessionController.authenticated { token -> sessionController.api.activeCall(token) }
        if (active == null) {
            if (mutableState.value.call != null && mutableState.value.status != "ENDED") {
                engine.close()
                pendingCandidates.clear()
                mutableState.value = CallState(status = "ENDED", mediaSupported = engine.supported)
            }
            return@runAction
        }
        val currentUserId = requireNotNull(sessionController.state.value.session).user.id
        val status = when (active.state) {
            "RINGING" -> if (active.calleeId == currentUserId) "INCOMING_RINGING" else "OUTGOING_RINGING"
            "CONNECTING" -> "CONNECTING"
            "ACTIVE" -> "ACTIVE"
            else -> "ENDED"
        }
        mutableState.value = mutableState.value.copy(
            call = active,
            status = status,
            incoming = active.calleeId == currentUserId,
            mediaSupported = engine.supported,
        )
        if (engine.supported && active.callerId == currentUserId && active.state in setOf("CONNECTING", "ACTIVE")) {
            prepareAndOffer(active)
        }
    }

    suspend fun accept() = runAction {
        val current = requireNotNull(mutableState.value.call)
        val call = sessionController.authenticated { token -> sessionController.api.acceptCall(token, current.id) }
        mutableState.value = mutableState.value.copy(call = call, status = "CONNECTING", incoming = true)
    }

    suspend fun reject() = terminate(reject = true)
    suspend fun end() = terminate(reject = false)

    suspend fun handle(event: RealtimeEvent) {
        when (event.type) {
            "call.ringing" -> {
                val call = event.payload["call"]?.let { json.decodeFromJsonElement<CallResponse>(it) } ?: return
                mutableState.value = CallState(call = call, status = "INCOMING_RINGING", incoming = true, mediaSupported = engine.supported)
            }
            "call.accepted" -> {
                val call = event.payload["call"]?.let { json.decodeFromJsonElement<CallResponse>(it) } ?: return
                mutableState.value = mutableState.value.copy(call = call, status = "CONNECTING")
                if (engine.supported) prepareAndOffer(call)
            }
            "call.offer" -> if (engine.supported) receiveOffer(event)
            "call.answer" -> if (engine.supported) receiveAnswer(event)
            "call.ice_candidate" -> if (engine.supported) receiveCandidate(event)
            "call.ended" -> {
                engine.close()
                pendingCandidates.clear()
                mutableState.value = CallState(status = "ENDED", mediaSupported = engine.supported)
            }
        }
    }

    fun toggleMute() {
        val muted = !mutableState.value.muted
        engine.setMuted(muted)
        mutableState.value = mutableState.value.copy(muted = muted)
    }

    fun toggleSpeaker() {
        val enabled = !mutableState.value.speakerEnabled
        engine.setSpeakerEnabled(enabled)
        mutableState.value = mutableState.value.copy(speakerEnabled = enabled)
    }

    fun toggleCamera() {
        val enabled = !mutableState.value.cameraEnabled
        engine.setCameraEnabled(enabled)
        mutableState.value = mutableState.value.copy(cameraEnabled = enabled)
    }

    fun switchCamera() = engine.switchCamera()
    fun reportMediaPermissionDenied() {
        engine.close()
        pendingCandidates.clear()
        mutableState.value = mutableState.value.copy(
            status = "ENDED",
            error = "Izin mikrofon atau kamera tidak diberikan.",
            mediaSupported = engine.supported,
        )
    }
    fun dismissEnded() { if (mutableState.value.call == null) mutableState.value = CallState(mediaSupported = engine.supported) }
    override fun close() = engine.close()

    private suspend fun prepareAndOffer(call: CallResponse) = runMediaAction(call) {
        prepareEngine(call)
        val offer = engine.createOffer()
        sendDescription("call.offer", call.id, offer)
    }

    private suspend fun receiveOffer(event: RealtimeEvent) {
        val call = requireNotNull(mutableState.value.call)
        runMediaAction(call) {
            prepareEngine(call)
            val offer = event.description() ?: return@runMediaAction
            val answer = engine.applyOfferAndCreateAnswer(offer)
            flushCandidates()
            sendDescription("call.answer", call.id, answer)
            mutableState.value = mutableState.value.copy(status = "ACTIVE")
        }
    }

    private suspend fun receiveAnswer(event: RealtimeEvent) {
        val call = requireNotNull(mutableState.value.call)
        runMediaAction(call) {
            val answer = event.description() ?: return@runMediaAction
            engine.applyAnswer(answer)
            flushCandidates()
            mutableState.value = mutableState.value.copy(status = "ACTIVE")
        }
    }

    private suspend fun receiveCandidate(event: RealtimeEvent) {
        val value = event.payload["candidate"]?.jsonObject ?: return
        val candidate = IceCandidate(
            candidate = value["candidate"]?.jsonPrimitive?.contentOrNull ?: return,
            sdpMid = value["sdpMid"]?.jsonPrimitive?.contentOrNull,
            sdpMLineIndex = value["sdpMLineIndex"]?.jsonPrimitive?.intOrNull,
        )
        runCatching { engine.addIceCandidate(candidate) }.onFailure { pendingCandidates += candidate }
    }

    private suspend fun prepareEngine(call: CallResponse) {
        val credentials = sessionController.authenticated { token -> sessionController.api.turnCredentials(token) }
        mutableState.value = mutableState.value.copy(speakerEnabled = call.mode == "VIDEO")
        engine.prepare(call.mode, credentials.iceServers) { candidate ->
            realtimeController.send("call.ice_candidate", buildJsonObject {
                put("callId", call.id)
                put("candidate", buildJsonObject {
                    put("candidate", candidate.candidate)
                    candidate.sdpMid?.let { put("sdpMid", it) }
                    candidate.sdpMLineIndex?.let { put("sdpMLineIndex", it) }
                })
            })
        }
    }

    private suspend fun flushCandidates() {
        pendingCandidates.toList().forEach { engine.addIceCandidate(it) }
        pendingCandidates.clear()
    }

    private fun sendDescription(type: String, callId: String, description: SessionDescription) {
        realtimeController.send(type, buildJsonObject {
            put("callId", callId)
            put("description", buildJsonObject { put("type", description.type); put("sdp", description.sdp) })
        })
    }

    private suspend fun terminate(reject: Boolean) = runAction {
        val call = requireNotNull(mutableState.value.call)
        sessionController.authenticated { token ->
            if (reject) sessionController.api.rejectCall(token, call.id)
            else sessionController.api.endCall(token, call.id, "HANGUP")
        }
        engine.close()
        mutableState.value = CallState(status = "ENDED", mediaSupported = engine.supported)
    }

    private suspend fun runAction(action: suspend () -> Unit) {
        runCatching { action() }.onFailure { error ->
            mutableState.value = mutableState.value.copy(error = error.message ?: "Operasi panggilan gagal")
        }
    }

    private suspend fun runMediaAction(call: CallResponse, action: suspend () -> Unit) {
        runCatching { action() }.onFailure {
            engine.close()
            pendingCandidates.clear()
            runCatching {
                sessionController.authenticated { token ->
                    sessionController.api.endCall(token, call.id, "MEDIA_FAILURE")
                }
            }
            mutableState.value = CallState(
                status = "ENDED",
                error = "Media panggilan tidak dapat dimulai. Periksa izin mikrofon dan kamera.",
                mediaSupported = engine.supported,
            )
        }
    }
}

private fun RealtimeEvent.description(): SessionDescription? {
    val value = payload["description"]?.jsonObject ?: return null
    return SessionDescription(
        type = value["type"]?.jsonPrimitive?.contentOrNull ?: return null,
        sdp = value["sdp"]?.jsonPrimitive?.contentOrNull ?: return null,
    )
}
