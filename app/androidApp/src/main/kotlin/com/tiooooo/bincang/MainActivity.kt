package com.tiooooo.bincang

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.tiooooo.bincang.session.AndroidSessionStorage
import com.tiooooo.bincang.session.SessionController
import com.tiooooo.bincang.call.initializeAndroidCallEngine
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class MainActivity : ComponentActivity() {
    private var appStarted = false
    private var permissionContinuation: CancellableContinuation<Boolean>? = null
    private var notificationPermissionContinuation: CancellableContinuation<Boolean>? = null
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val continuation = permissionContinuation
        permissionContinuation = null
        continuation?.resume(grants.values.all { it })
    }
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val continuation = notificationPermissionContinuation
        notificationPermissionContinuation = null
        continuation?.resume(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        initializeAndroidCallEngine(applicationContext)
        createNotificationChannels()

        setContent {
            App(
                sessionControllerFactory = {
                    SessionController(
                        storage = AndroidSessionStorage(applicationContext),
                        clearClientData = { AndroidSessionStorage(applicationContext, "pending_messages").clear() },
                    )
                },
                secureStorageFactory = { kind -> AndroidSessionStorage(applicationContext, kind) },
                requestCallPermissions = ::requestCallPermissions,
                notificationPermissionSupported = true,
                notificationsEnabled = ::areNotificationsEnabled,
                requestNotificationPermission = ::requestNotificationPermission,
                showPlatformNotification = ::showPlatformNotification,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        appStarted = true
    }

    override fun onStop() {
        appStarted = false
        super.onStop()
    }

    private suspend fun requestCallPermissions(mode: String): Boolean {
        val permissions = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (mode == "VIDEO") add(Manifest.permission.CAMERA)
        }
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) return true

        return suspendCancellableCoroutine { continuation ->
            if (permissionContinuation != null) {
                continuation.resume(false)
                return@suspendCancellableCoroutine
            }
            permissionContinuation = continuation
            continuation.invokeOnCancellation {
                if (permissionContinuation === continuation) permissionContinuation = null
            }
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun areNotificationsEnabled(): Boolean =
        NotificationManagerCompat.from(this).areNotificationsEnabled()

    private suspend fun requestNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return areNotificationsEnabled()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            return true
        }
        return suspendCancellableCoroutine { continuation ->
            if (notificationPermissionContinuation != null) {
                continuation.resume(false)
                return@suspendCancellableCoroutine
            }
            notificationPermissionContinuation = continuation
            continuation.invokeOnCancellation {
                if (notificationPermissionContinuation === continuation) notificationPermissionContinuation = null
            }
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(MESSAGE_CHANNEL, "Pesan", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CALL_CHANNEL, "Panggilan masuk", NotificationManager.IMPORTANCE_HIGH),
            ),
        )
    }

    private fun showPlatformNotification(type: String, title: String, body: String) {
        if (appStarted || !areNotificationsEnabled()) return
        val channel = if (type == "CALL") CALL_CHANNEL else MESSAGE_CHANNEL
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, channel)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setCategory(if (type == "CALL") NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (type == "CALL") NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(this).notify(System.currentTimeMillis().toInt(), notification)
    }

    private companion object {
        const val MESSAGE_CHANNEL = "bincang_messages"
        const val CALL_CHANNEL = "bincang_calls"
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}
