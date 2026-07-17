package com.tiooooo.bincang.call

import com.shepeliev.webrtckmp.IceCandidate as NativeIceCandidate
import com.shepeliev.webrtckmp.IceServer
import com.shepeliev.webrtckmp.MediaDevices
import com.shepeliev.webrtckmp.MediaStream
import com.shepeliev.webrtckmp.OfferAnswerOptions
import com.shepeliev.webrtckmp.PeerConnection
import com.shepeliev.webrtckmp.RtcConfiguration
import com.shepeliev.webrtckmp.SessionDescription as NativeSessionDescription
import com.shepeliev.webrtckmp.SessionDescriptionType
import com.shepeliev.webrtckmp.VideoTrack
import com.shepeliev.webrtckmp.audioTracks
import com.shepeliev.webrtckmp.onIceCandidate
import com.shepeliev.webrtckmp.onTrack
import com.shepeliev.webrtckmp.videoTracks
import com.tiooooo.bincang.api.IceServerResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

internal class WebRtcCallEngine(
    private val audioSession: CallAudioSession,
) : CallEngine {
    override val supported: Boolean = true
    private val mutableMedia = MutableStateFlow(CallMediaState())
    override val media: StateFlow<CallMediaState> = mutableMedia.asStateFlow()

    private var peerConnection: PeerConnection? = null
    private var localStream: MediaStream? = null
    private var scope: CoroutineScope? = null
    private var videoEnabled: Boolean = false

    override suspend fun prepare(
        mode: String,
        iceServers: List<IceServerResponse>,
        onIceCandidate: (IceCandidate) -> Unit,
    ) {
        releaseMedia()
        videoEnabled = mode == "VIDEO"
        audioSession.start(mode)

        val stream = runCatching {
            MediaDevices.getUserMedia(audio = true, video = videoEnabled)
        }.getOrElse { error ->
            audioSession.close()
            throw error
        }
        var eventScope: CoroutineScope? = null
        var connection: PeerConnection? = null
        try {
            connection = PeerConnection(
                RtcConfiguration(
                    iceServers = iceServers.map(IceServerResponse::toNative),
                ),
            )
            stream.tracks.forEach(connection::addTrack)

            eventScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            connection.onIceCandidate
                .onEach { candidate ->
                    onIceCandidate(
                        IceCandidate(
                            candidate = candidate.candidate,
                            sdpMid = candidate.sdpMid.ifBlank { null },
                            sdpMLineIndex = candidate.sdpMLineIndex,
                        ),
                    )
                }
                .launchIn(eventScope)
            connection.onTrack
                .onEach { event ->
                    (event.track as? VideoTrack)?.let { track ->
                        mutableMedia.value = mutableMedia.value.copy(
                            remoteVideoTrack = NativeCallVideoTrack(track),
                        )
                    }
                }
                .launchIn(eventScope)

            localStream = stream
            peerConnection = connection
            scope = eventScope
            mutableMedia.value = CallMediaState(
                localVideoTrack = stream.videoTracks.firstOrNull()?.let(::NativeCallVideoTrack),
            )
        } catch (error: Throwable) {
            eventScope?.cancel()
            connection?.close()
            stream.tracks.forEach { it.stop() }
            stream.release()
            audioSession.close()
            videoEnabled = false
            throw error
        }
    }

    override suspend fun createOffer(): SessionDescription {
        val connection = requireConnection()
        val offer = connection.createOffer(mediaOptions())
        connection.setLocalDescription(offer)
        return offer.toShared()
    }

    override suspend fun applyOfferAndCreateAnswer(offer: SessionDescription): SessionDescription {
        val connection = requireConnection()
        connection.setRemoteDescription(offer.toNative())
        val answer = connection.createAnswer(mediaOptions())
        connection.setLocalDescription(answer)
        return answer.toShared()
    }

    override suspend fun applyAnswer(answer: SessionDescription) {
        requireConnection().setRemoteDescription(answer.toNative())
    }

    override suspend fun addIceCandidate(candidate: IceCandidate) {
        val accepted = requireConnection().addIceCandidate(
            NativeIceCandidate(
                sdpMid = candidate.sdpMid.orEmpty(),
                sdpMLineIndex = candidate.sdpMLineIndex ?: 0,
                candidate = candidate.candidate,
            ),
        )
        check(accepted) { "ICE candidate ditolak oleh media engine" }
    }

    override fun setMuted(muted: Boolean) {
        localStream?.audioTracks?.forEach { it.enabled = !muted }
    }

    override fun setSpeakerEnabled(enabled: Boolean) {
        audioSession.setSpeakerEnabled(enabled)
    }

    override fun setCameraEnabled(enabled: Boolean) {
        localStream?.videoTracks?.forEach { it.enabled = enabled }
    }

    override fun switchCamera() {
        val stream = localStream ?: return
        scope?.launch { stream.videoTracks.firstOrNull()?.switchCamera() }
    }

    override fun close() {
        releaseMedia()
    }

    private fun mediaOptions() = OfferAnswerOptions(
        offerToReceiveAudio = true,
        offerToReceiveVideo = videoEnabled,
    )

    private fun requireConnection(): PeerConnection =
        checkNotNull(peerConnection) { "Media engine belum disiapkan" }

    private fun releaseMedia() {
        scope?.cancel()
        scope = null
        peerConnection?.close()
        peerConnection = null
        localStream?.tracks?.forEach { it.stop() }
        localStream?.release()
        localStream = null
        mutableMedia.value = CallMediaState()
        videoEnabled = false
        audioSession.close()
    }
}

class NativeCallVideoTrack internal constructor(val delegate: VideoTrack) : CallVideoTrack

private fun IceServerResponse.toNative() = IceServer(
    urls = urls,
    username = username,
    password = credential,
)

private fun NativeSessionDescription.toShared() = SessionDescription(
    type = type.name.lowercase(),
    sdp = sdp,
)

private fun SessionDescription.toNative() = NativeSessionDescription(
    type = when (type.lowercase()) {
        "offer" -> SessionDescriptionType.Offer
        "answer" -> SessionDescriptionType.Answer
        "pranswer" -> SessionDescriptionType.Pranswer
        "rollback" -> SessionDescriptionType.Rollback
        else -> error("Tipe SDP tidak didukung: $type")
    },
    sdp = sdp,
)
