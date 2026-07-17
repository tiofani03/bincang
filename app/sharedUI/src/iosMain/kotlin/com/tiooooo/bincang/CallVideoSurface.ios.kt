@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.tiooooo.bincang

import WebRTC.RTCMTLVideoView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.interop.UIKitView
import com.tiooooo.bincang.call.CallVideoTrack
import com.tiooooo.bincang.call.NativeCallVideoTrack
import platform.UIKit.UIViewContentMode

@Composable
actual fun CallVideoSurface(track: CallVideoTrack, modifier: Modifier) {
    val videoTrack = (track as? NativeCallVideoTrack)?.delegate ?: return
    UIKitView(
        factory = {
            RTCMTLVideoView().apply {
                videoContentMode = UIViewContentMode.UIViewContentModeScaleAspectFit
                videoTrack.addRenderer(this)
            }
        },
        modifier = modifier,
        onRelease = { videoTrack.removeRenderer(it) },
    )
}
