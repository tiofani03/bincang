package com.tiooooo.bincang.realtime

import com.tiooooo.bincang.api.RealtimeEvent
import com.tiooooo.bincang.session.SessionController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class RealtimeState(
    val connected: Boolean = false,
    val reconnectAttempt: Int = 0,
    val error: String? = null,
    val errorCode: String? = null,
)

class RealtimeController(private val sessionController: SessionController) {
    private data class OutgoingEvent(val type: String, val payload: JsonObject)

    private val mutableState = MutableStateFlow(RealtimeState())
    private val outgoing = Channel<OutgoingEvent>(Channel.BUFFERED)
    private var connectionJob: Job? = null

    val state: StateFlow<RealtimeState> = mutableState.asStateFlow()

    fun start(scope: CoroutineScope, onEvent: suspend (RealtimeEvent) -> Unit) {
        if (connectionJob?.isActive == true) return
        connectionJob = scope.launch {
            var attempt = 0
            while (isActive) {
                try {
                    val ticket = sessionController.authenticated { token ->
                        sessionController.api.createRealtimeTicket(token)
                    }
                    mutableState.value = RealtimeState(connected = true)
                    sessionController.api.connectRealtime(ticket.ticket, { event ->
                        if (!handleServerEvent(event)) onEvent(event)
                    }) { send ->
                        for (event in outgoing) send(event.type, event.payload)
                    }
                    attempt = 0
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    attempt += 1
                    mutableState.value = RealtimeState(
                        connected = false,
                        reconnectAttempt = attempt,
                        error = "Koneksi realtime terputus. Mencoba kembali…",
                        errorCode = "connection_lost",
                    )
                    delay(reconnectDelay(attempt))
                }
            }
        }
    }

    fun send(type: String, payload: JsonObject): Boolean = outgoing.trySend(OutgoingEvent(type, payload)).isSuccess

    internal fun handleServerEvent(event: RealtimeEvent): Boolean {
        if (event.type != "system.error") return false
        val code = (event.payload["code"] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.contentOrNull
            ?: "unknown_error"
        mutableState.value = mutableState.value.copy(error = realtimeErrorMessage(code), errorCode = code)
        return true
    }

    fun clearError() {
        mutableState.value = mutableState.value.copy(error = null, errorCode = null)
    }

    fun stop() {
        connectionJob?.cancel()
        connectionJob = null
        mutableState.value = RealtimeState()
    }
}

internal fun realtimeErrorMessage(code: String): String = when (code) {
    "rate_limited" -> "Aktivitas terlalu cepat. Tunggu sebentar lalu coba lagi."
    "invalid_event" -> "Aksi realtime tidak dapat diproses. Coba lagi atau muat ulang aplikasi."
    "conversation_not_found" -> "Percakapan tidak lagi tersedia. Muat ulang daftar percakapan."
    "call_not_found" -> "Panggilan tidak lagi tersedia."
    "invalid_call_state" -> "Status panggilan sudah berubah. Sinkronkan ulang panggilan."
    "invalid_signalling_actor" -> "Aksi panggilan tidak diizinkan."
    "internal_error" -> "Layanan realtime mengalami gangguan. Coba lagi."
    else -> "Aksi realtime gagal. Silakan coba lagi."
}

private fun reconnectDelay(attempt: Int): Long = when (attempt.coerceAtMost(5)) {
    1 -> 1_000
    2 -> 2_000
    3 -> 4_000
    4 -> 8_000
    else -> 15_000
}
