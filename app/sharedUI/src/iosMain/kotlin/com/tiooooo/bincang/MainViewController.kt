package com.tiooooo.bincang

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.Foundation.NSUUID
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationState
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.coroutines.resume

private var iosNotificationsEnabled = false

fun MainViewController() = ComposeUIViewController {
    App(
        requestCallPermissions = ::requestIosCallPermissions,
        notificationPermissionSupported = true,
        notificationsEnabled = { iosNotificationsEnabled },
        requestNotificationPermission = ::requestIosNotificationPermission,
        showPlatformNotification = ::showIosNotification,
    )
}

private suspend fun requestIosCallPermissions(mode: String): Boolean {
    if (!requestMediaPermission(AVMediaTypeAudio)) return false
    return mode != "VIDEO" || requestMediaPermission(AVMediaTypeVideo)
}

private suspend fun requestMediaPermission(mediaType: String?): Boolean = when (
    AVCaptureDevice.authorizationStatusForMediaType(mediaType)
) {
    AVAuthorizationStatusAuthorized -> true
    AVAuthorizationStatusNotDetermined -> suspendCancellableCoroutine { continuation ->
        AVCaptureDevice.requestAccessForMediaType(mediaType) { granted ->
            if (continuation.isActive) continuation.resume(granted)
        }
    }
    else -> false
}

private suspend fun requestIosNotificationPermission(): Boolean = suspendCancellableCoroutine { continuation ->
    UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(
        UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge,
    ) { granted, _ ->
        iosNotificationsEnabled = granted
        if (continuation.isActive) continuation.resume(granted)
    }
}

private fun showIosNotification(type: String, title: String, body: String) {
    if (
        !iosNotificationsEnabled ||
        UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive
    ) return
    val content = UNMutableNotificationContent().apply {
        setTitle(title)
        setBody(body)
        setSound(UNNotificationSound.defaultSound)
        setUserInfo(mapOf("type" to type))
    }
    val request = UNNotificationRequest.requestWithIdentifier(
        NSUUID().UUIDString,
        content,
        null,
    )
    UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(request, null)
}
