package com.tiooooo.bincang.call

import com.tiooooo.bincang.api.IceServerResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class SessionDescription(val type: String, val sdp: String)
data class IceCandidate(val candidate: String, val sdpMid: String? = null, val sdpMLineIndex: Int? = null)
interface CallVideoTrack
data class CallMediaState(
    val localVideoTrack: CallVideoTrack? = null,
    val remoteVideoTrack: CallVideoTrack? = null,
)

interface CallEngine : AutoCloseable {
    val supported: Boolean
    val media: StateFlow<CallMediaState>
    suspend fun prepare(mode: String, iceServers: List<IceServerResponse>, onIceCandidate: (IceCandidate) -> Unit)
    suspend fun createOffer(): SessionDescription
    suspend fun applyOfferAndCreateAnswer(offer: SessionDescription): SessionDescription
    suspend fun applyAnswer(answer: SessionDescription)
    suspend fun addIceCandidate(candidate: IceCandidate)
    fun setMuted(muted: Boolean)
    fun setSpeakerEnabled(enabled: Boolean)
    fun setCameraEnabled(enabled: Boolean)
    fun switchCamera()
}

expect fun createPlatformCallEngine(): CallEngine

class UnsupportedCallEngine : CallEngine {
    override val supported = false
    override val media: StateFlow<CallMediaState> = MutableStateFlow(CallMediaState())
    override suspend fun prepare(mode: String, iceServers: List<IceServerResponse>, onIceCandidate: (IceCandidate) -> Unit) = unavailable()
    override suspend fun createOffer(): SessionDescription = unavailable()
    override suspend fun applyOfferAndCreateAnswer(offer: SessionDescription): SessionDescription = unavailable()
    override suspend fun applyAnswer(answer: SessionDescription) = unavailable()
    override suspend fun addIceCandidate(candidate: IceCandidate) = unavailable()
    override fun setMuted(muted: Boolean) = Unit
    override fun setSpeakerEnabled(enabled: Boolean) = Unit
    override fun setCameraEnabled(enabled: Boolean) = Unit
    override fun switchCamera() = Unit
    override fun close() = Unit

    private fun unavailable(): Nothing = error("Media panggilan belum tersedia pada target ini")
}

internal interface CallAudioSession : AutoCloseable {
    fun start(mode: String)
    fun setSpeakerEnabled(enabled: Boolean)
}
