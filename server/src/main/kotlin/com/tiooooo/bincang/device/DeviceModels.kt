package com.tiooooo.bincang.device

import kotlinx.serialization.Serializable

@Serializable
data class UpdateDeviceRequest(val pushToken: String? = null)

@Serializable
data class DeviceResponse(
    val id: String,
    val platform: String,
    val pushEnabled: Boolean,
    val lastActiveAt: String,
    val createdAt: String,
    val current: Boolean,
)
