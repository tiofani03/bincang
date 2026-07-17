@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.tiooooo.bincang.call

import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionAllowBluetooth
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionModeVideoChat
import platform.AVFAudio.AVAudioSessionModeVoiceChat
import platform.AVFAudio.AVAudioSessionPortOverrideNone
import platform.AVFAudio.AVAudioSessionPortOverrideSpeaker
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive

actual fun createPlatformCallEngine(): CallEngine = WebRtcCallEngine(IosCallAudioSession())

private class IosCallAudioSession : CallAudioSession {
    private val session = AVAudioSession.sharedInstance()
    private var active = false

    override fun start(mode: String) {
        if (active) close()
        val video = mode == "VIDEO"
        val options = AVAudioSessionCategoryOptionAllowBluetooth or
            if (video) AVAudioSessionCategoryOptionDefaultToSpeaker else 0u
        check(
            session.setCategory(
                AVAudioSessionCategoryPlayAndRecord,
                mode = if (video) AVAudioSessionModeVideoChat else AVAudioSessionModeVoiceChat,
                options = options,
                error = null,
            ),
        ) { "Audio session panggilan tidak dapat dikonfigurasi" }
        check(session.setActive(true, error = null)) { "Audio session panggilan tidak dapat diaktifkan" }
        active = true
    }

    override fun setSpeakerEnabled(enabled: Boolean) {
        check(
            session.overrideOutputAudioPort(
                if (enabled) AVAudioSessionPortOverrideSpeaker else AVAudioSessionPortOverrideNone,
                error = null,
            ),
        ) { "Rute audio panggilan tidak dapat diubah" }
    }

    override fun close() {
        if (!active) return
        session.setActive(
            false,
            withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation,
            error = null,
        )
        active = false
    }
}
