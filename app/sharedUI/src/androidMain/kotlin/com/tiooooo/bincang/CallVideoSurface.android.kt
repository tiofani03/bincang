package com.tiooooo.bincang

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shepeliev.webrtckmp.VideoTrack
import com.shepeliev.webrtckmp.WebRtc
import com.tiooooo.bincang.call.CallVideoTrack
import com.tiooooo.bincang.call.NativeCallVideoTrack
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSink

@Composable
actual fun CallVideoSurface(track: CallVideoTrack, modifier: Modifier) {
    val videoTrack = (track as? NativeCallVideoTrack)?.delegate ?: return
    val renderer = remember(videoTrack) { mutableStateOf<SurfaceViewRenderer?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    val observer = remember(videoTrack) {
        LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> renderer.value?.let {
                    runCatching { it.init(WebRtc.rootEglBase.eglBaseContext, null) }
                    videoTrack.addSinkSafely(it)
                }
                Lifecycle.Event.ON_PAUSE -> renderer.value?.let {
                    videoTrack.removeSinkSafely(it)
                    it.release()
                }
                else -> Unit
            }
        }
    }

    DisposableEffect(lifecycle, observer, videoTrack) {
        lifecycle.addObserver(observer)
        onDispose {
            renderer.value?.let {
                videoTrack.removeSinkSafely(it)
                it.release()
            }
            lifecycle.removeObserver(observer)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceViewRenderer(context).apply {
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                renderer.value = this
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    runCatching { init(WebRtc.rootEglBase.eglBaseContext, null) }
                    videoTrack.addSinkSafely(this)
                }
            }
        },
    )
}

private fun VideoTrack.addSinkSafely(sink: VideoSink) {
    runCatching { addSink(sink) }
}

private fun VideoTrack.removeSinkSafely(sink: VideoSink) {
    runCatching { removeSink(sink) }
}
