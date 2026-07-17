package com.tiooooo.bincang

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.tiooooo.bincang.call.CallVideoTrack

@Composable
expect fun CallVideoSurface(track: CallVideoTrack, modifier: Modifier = Modifier)
