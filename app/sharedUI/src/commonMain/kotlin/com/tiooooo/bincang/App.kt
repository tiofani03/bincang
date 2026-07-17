package com.tiooooo.bincang

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiooooo.bincang.api.ConversationResponse
import com.tiooooo.bincang.api.MessageResponse
import com.tiooooo.bincang.api.UserSummary
import com.tiooooo.bincang.call.CallController
import com.tiooooo.bincang.call.CallMediaState
import com.tiooooo.bincang.call.CallState
import com.tiooooo.bincang.chat.ChatController
import com.tiooooo.bincang.chat.ChatState
import com.tiooooo.bincang.realtime.RealtimeController
import com.tiooooo.bincang.session.SessionController
import com.tiooooo.bincang.session.SessionStorage
import com.tiooooo.bincang.session.SessionState
import com.tiooooo.bincang.session.platformSecureStorage
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private val BincangBlue = Color(0xFF315EF6)
private val PrimarySoft = Color(0xFFEDF1FF)
private val Canvas = Color(0xFFF4F6FA)
private val SurfaceSoft = Color(0xFFF8F9FC)
private val Ink = Color(0xFF172033)
private val Muted = Color(0xFF667085)
private val Border = Color(0xFFE3E7EE)
private val Danger = Color(0xFFB42318)
private val DangerSoft = Color(0xFFFFF1F0)
private val BincangColorScheme = lightColorScheme(
    primary = BincangBlue,
    onPrimary = Color.White,
    primaryContainer = PrimarySoft,
    onPrimaryContainer = Ink,
    background = Canvas,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = SurfaceSoft,
    onSurfaceVariant = Muted,
    outline = Border,
    error = Danger,
    errorContainer = DangerSoft,
)
private val BincangTypography = Typography(
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun App(
    sessionControllerFactory: () -> SessionController = { SessionController() },
    secureStorageFactory: (String) -> SessionStorage = ::platformSecureStorage,
    requestCallPermissions: suspend (String) -> Boolean = { true },
    notificationPermissionSupported: Boolean = false,
    notificationsEnabled: () -> Boolean = { false },
    requestNotificationPermission: suspend () -> Boolean = { false },
    showPlatformNotification: (String, String, String) -> Unit = { _, _, _ -> },
) {
    val sessionController = remember { sessionControllerFactory() }
    val sessionState by sessionController.state.collectAsState()

    DisposableEffect(sessionController) { onDispose { sessionController.close() } }
    LaunchedEffect(sessionController) { sessionController.restore() }

    MaterialTheme(
        colorScheme = BincangColorScheme,
        typography = BincangTypography,
        shapes = MaterialTheme.shapes.copy(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(14.dp),
            large = RoundedCornerShape(24.dp),
        ),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Canvas) {
            when {
                sessionState.restoring -> LoadingScreen("Memulihkan sesi…")
                sessionState.session == null -> AuthScreen(sessionController, sessionState)
                else -> ChatApp(
                    sessionController,
                    sessionState,
                    secureStorageFactory,
                    requestCallPermissions,
                    notificationPermissionSupported,
                    notificationsEnabled,
                    requestNotificationPermission,
                    showPlatformNotification,
                )
            }
        }
    }
}

@Composable
private fun LoadingScreen(label: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Brand()
            CircularProgressIndicator(color = BincangBlue)
            Text(label, color = Muted)
        }
    }
}

@Composable
private fun AuthScreen(controller: SessionController, state: SessionState) {
    var registering by remember { mutableStateOf(false) }
    var recovering by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Box(Modifier.fillMaxSize().safeContentPadding().padding(24.dp), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.fillMaxWidth().width(460.dp),
            shape = RoundedCornerShape(24.dp),
            color = Color.White,
            tonalElevation = 2.dp,
        ) {
            Column(Modifier.padding(36.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Brand()
                Spacer(Modifier.height(2.dp))
                Text("CHAT PRIBADI · PANGGILAN 1:1", color = BincangBlue, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Text(if (recovering) "Pulihkan akun" else if (registering) "Buat akun baru" else "Selamat datang kembali", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text(if (recovering) "Kami akan mengirim instruksi jika email terdaftar." else if (registering) "Mulai percakapan aman dengan orang terdekat." else "Masuk untuk melanjutkan percakapanmu.", color = Muted)
                if (registering && !recovering) {
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Nama tampilan") },
                        singleLine = true,
                    )
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Email") },
                    singleLine = true,
                )
                if (!recovering) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Kata sandi") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                }
                state.notice?.let { Text(it, color = Color(0xFF16794B)) }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    enabled = !state.submitting && email.isNotBlank() && (recovering || password.length >= 10) && (!registering || displayName.isNotBlank()),
                    onClick = {
                        scope.launch {
                            if (recovering) controller.forgotPassword(email.trim())
                            else if (registering) controller.register(email.trim(), password, displayName.trim())
                            else controller.login(email.trim(), password)
                        }
                    },
                ) {
                    if (state.submitting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                    else Text(if (recovering) "Kirim instruksi" else if (registering) "Daftar" else "Masuk")
                }
                if (!recovering) {
                    TextButton(
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        onClick = { registering = !registering; controller.clearError() },
                    ) {
                        Text(if (registering) "Sudah punya akun? Masuk" else "Belum punya akun? Daftar")
                    }
                }
                if (!registering) {
                    TextButton(
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        onClick = { recovering = !recovering; controller.clearError() },
                    ) { Text(if (recovering) "Kembali ke masuk" else "Lupa kata sandi?") }
                }
            }
        }
    }
}

@Composable
private fun ChatApp(
    sessionController: SessionController,
    sessionState: SessionState,
    secureStorageFactory: (String) -> SessionStorage,
    requestCallPermissions: suspend (String) -> Boolean,
    notificationPermissionSupported: Boolean,
    notificationsEnabled: () -> Boolean,
    requestNotificationPermission: suspend () -> Boolean,
    showPlatformNotification: (String, String, String) -> Unit,
) {
    val chatController = remember(sessionController) {
        ChatController(sessionController, pendingStorage = secureStorageFactory("pending_messages"))
    }
    val realtimeController = remember(sessionController) { RealtimeController(sessionController) }
    val callController = remember(sessionController) { CallController(sessionController, realtimeController) }
    val chatState by chatController.state.collectAsState()
    val callState by callController.state.collectAsState()
    val callMedia by callController.media.collectAsState()
    val realtimeState by realtimeController.state.collectAsState()
    var notificationEnabled by remember { mutableStateOf(notificationsEnabled()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(chatController) { chatController.loadConversations() }
    LaunchedEffect(realtimeController) {
        realtimeController.start(this) { event ->
            chatController.handleRealtime(event)
            callController.handle(event)
            when (event.type) {
                "message.created" -> {
                    val senderId = event.payload["message"]?.jsonObject
                        ?.get("senderId")?.jsonPrimitive?.contentOrNull
                    if (senderId != sessionState.session?.user?.id) {
                        showPlatformNotification(
                            "MESSAGE",
                            "Pesan baru di Bincang",
                            "Buka Bincang untuk membaca pesan.",
                        )
                    }
                }
                "call.ringing" -> showPlatformNotification(
                    "CALL",
                    "Panggilan masuk di Bincang",
                    "Buka Bincang untuk menjawab panggilan.",
                )
            }
        }
        awaitCancellation()
    }
    LaunchedEffect(realtimeState.connected) {
        if (realtimeState.connected) {
            chatController.resynchronize()
            chatController.retryFailedMessages()
            callController.resynchronize()
        }
    }
    LaunchedEffect(realtimeState.errorCode) {
        when (realtimeState.errorCode) {
            "conversation_not_found" -> chatController.resynchronize()
            "call_not_found", "invalid_call_state", "invalid_signalling_actor" -> callController.resynchronize()
        }
    }
    DisposableEffect(realtimeController, callController) {
        onDispose {
            realtimeController.stop()
            callController.close()
        }
    }

    Box(Modifier.fillMaxSize().safeContentPadding()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxWidth < 760.dp
            if (compact && chatState.selectedConversation != null) {
                ConversationPane(
                    state = chatState,
                    currentUserId = sessionState.session!!.user.id,
                    onBack = chatController::clearSelection,
                    onLoadOlder = { scope.launch { chatController.loadOlderMessages() } },
                    onTyping = { typing -> realtimeController.send("chat.typing", buildJsonObject { put("conversationId", chatState.selectedConversation!!.id); put("typing", typing) }) },
                    onSend = { body -> scope.launch { chatController.sendMessage(body) } },
                    onRetry = { clientMessageId -> scope.launch { chatController.retryMessage(clientMessageId) } },
                    onCall = { mode ->
                        scope.launch {
                            if (!callState.mediaSupported || requestCallPermissions(mode)) {
                                callController.start(chatState.selectedConversation!!.id, mode)
                            } else {
                                callController.reportMediaPermissionDenied()
                            }
                        }
                    },
                )
            } else {
                Row(Modifier.fillMaxSize()) {
                    ConversationListPane(
                        modifier = if (compact) Modifier.fillMaxSize() else Modifier.width(360.dp).fillMaxHeight(),
                        state = chatState,
                        displayName = sessionState.session!!.user.displayName,
                        emailVerified = sessionState.session!!.user.emailVerified,
                        accountSubmitting = sessionState.submitting,
                        accountError = sessionState.error,
                        notificationSupported = notificationPermissionSupported,
                        notificationEnabled = notificationEnabled,
                        onEnableNotifications = {
                            scope.launch {
                                notificationEnabled = requestNotificationPermission()
                            }
                        },
                        onResendVerification = { scope.launch { sessionController.authenticated { sessionController.api.resendVerification(it) } } },
                        onDeleteAccount = { password -> scope.launch { sessionController.deleteAccount(password) } },
                        onSearch = { scope.launch { chatController.searchUsers(it) } },
                        onStartConversation = { scope.launch { chatController.startConversation(it) } },
                        onSelect = { scope.launch { chatController.selectConversation(it) } },
                        onLogout = { scope.launch { sessionController.logout() } },
                    )
                    if (!compact) {
                        ConversationPane(
                            modifier = Modifier.weight(1f),
                            state = chatState,
                            currentUserId = sessionState.session!!.user.id,
                            onLoadOlder = { scope.launch { chatController.loadOlderMessages() } },
                            onTyping = { typing -> chatState.selectedConversation?.let { realtimeController.send("chat.typing", buildJsonObject { put("conversationId", it.id); put("typing", typing) }) } },
                            onSend = { body -> scope.launch { chatController.sendMessage(body) } },
                            onRetry = { clientMessageId -> scope.launch { chatController.retryMessage(clientMessageId) } },
                            onCall = { mode ->
                                chatState.selectedConversation?.let { conversation ->
                                    scope.launch {
                                        if (!callState.mediaSupported || requestCallPermissions(mode)) {
                                            callController.start(conversation.id, mode)
                                        } else {
                                            callController.reportMediaPermissionDenied()
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
        if (callState.status != "IDLE") {
            CallOverlay(
                state = callState,
                media = callMedia,
                participantName = chatState.selectedConversation?.participant?.displayName ?: "Panggilan Bincang",
                onAccept = {
                    scope.launch {
                        val mode = callState.call?.mode ?: "AUDIO"
                        if (!callState.mediaSupported || requestCallPermissions(mode)) {
                            callController.accept()
                        } else {
                            callController.reject()
                            callController.reportMediaPermissionDenied()
                        }
                    }
                },
                onReject = { scope.launch { callController.reject() } },
                onEnd = { scope.launch { callController.end() } },
                onDismiss = callController::dismissEnded,
                onToggleMute = callController::toggleMute,
                onToggleSpeaker = callController::toggleSpeaker,
                onToggleCamera = callController::toggleCamera,
                onSwitchCamera = callController::switchCamera,
            )
        }
        realtimeState.error?.let { message ->
            Surface(
                modifier = Modifier.align(Alignment.TopCenter).padding(16.dp).widthIn(max = 560.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.error,
                shape = RoundedCornerShape(14.dp),
                shadowElevation = 8.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(message, modifier = Modifier.weight(1f), fontSize = 13.sp)
                    TextButton(onClick = realtimeController::clearError) { Text("Tutup") }
                }
            }
        }
    }
}

@Composable
private fun ConversationListPane(
    state: ChatState,
    displayName: String,
    emailVerified: Boolean,
    accountSubmitting: Boolean,
    accountError: String?,
    notificationSupported: Boolean,
    notificationEnabled: Boolean,
    onEnableNotifications: () -> Unit,
    onResendVerification: () -> Unit,
    onDeleteAccount: (String) -> Unit,
    onSearch: (String) -> Unit,
    onStartConversation: (String) -> Unit,
    onSelect: (ConversationResponse) -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var privacyExpanded by remember { mutableStateOf(false) }
    var deletePassword by remember { mutableStateOf("") }
    var deleteConfirmed by remember { mutableStateOf(false) }
    Surface(modifier, color = Color.White) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Brand(Modifier.weight(1f))
                TextButton(onClick = onLogout) { Text("Keluar") }
            }
            HorizontalDivider(color = Border)
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
                color = SurfaceSoft,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Border),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("RUANG PERCAKAPAN", color = BincangBlue, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    Text("Halo, $displayName", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Text("Siapa yang ingin kamu hubungi hari ini?", color = Muted, fontSize = 12.sp)
                }
            }
            if (!emailVerified) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp),
                    color = DangerSoft,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFFFFD7D3)),
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Email belum diverifikasi.", Modifier.weight(1f), color = Danger, fontSize = 12.sp)
                        TextButton(onClick = onResendVerification) { Text("Kirim ulang", color = Danger, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
            if (notificationSupported) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp),
                    color = if (notificationEnabled) PrimarySoft else SurfaceSoft,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Border),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Notifikasi perangkat", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (notificationEnabled) "Aktif untuk pesan dan panggilan masuk."
                                else "Aktifkan agar tidak melewatkan aktivitas baru.",
                                color = Muted,
                                fontSize = 11.sp,
                            )
                        }
                        if (!notificationEnabled) {
                            TextButton(onClick = onEnableNotifications) {
                                Text("Aktifkan", color = BincangBlue, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            OutlinedButton(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                onClick = { privacyExpanded = !privacyExpanded; deleteConfirmed = false },
            ) { Text(if (privacyExpanded) "Tutup privasi akun" else "Privasi akun") }
            if (privacyExpanded) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Penghapusan mencabut semua sesi dan menganonimkan identitas pada riwayat yang wajib dipertahankan.", color = Muted, fontSize = 12.sp)
                    OutlinedTextField(
                        value = deletePassword,
                        onValueChange = { deletePassword = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Konfirmasi kata sandi") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                    OutlinedButton(
                        enabled = !accountSubmitting && deletePassword.length >= 10,
                        onClick = {
                            if (deleteConfirmed) onDeleteAccount(deletePassword) else deleteConfirmed = true
                        },
                    ) { Text(if (accountSubmitting) "Menghapus…" else if (deleteConfirmed) "Konfirmasi hapus akun" else "Lanjut hapus akun", color = MaterialTheme.colorScheme.error) }
                    accountError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; onSearch(it) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                placeholder = { Text("Cari pengguna…") },
                singleLine = true,
            )
            if (query.isNotBlank()) {
                if (state.searchResults.isEmpty() && !state.loading) {
                    Text("Pengguna tidak ditemukan.", Modifier.padding(20.dp), color = Muted)
                } else {
                    LazyColumn {
                        items(state.searchResults, key = { it.id }) { user ->
                            UserRow(user) { onStartConversation(user.id); query = "" }
                        }
                    }
                }
            } else {
                Text("PERCAKAPAN", Modifier.padding(horizontal = 20.dp, vertical = 10.dp), color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                if (state.conversations.isEmpty() && !state.loading) {
                    Text("Belum ada percakapan. Cari pengguna untuk memulai.", Modifier.padding(20.dp), color = Muted)
                }
                LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(state.conversations, key = { it.id }) { conversation ->
                        ConversationRow(conversation, state.selectedConversation?.id == conversation.id) { onSelect(conversation) }
                    }
                }
            }
            if (state.loading) LinearLoading()
            state.error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun ConversationPane(
    state: ChatState,
    currentUserId: String,
    onLoadOlder: () -> Unit,
    onTyping: (Boolean) -> Unit,
    onSend: (String) -> Unit,
    onRetry: (String) -> Unit,
    onCall: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    val conversation = state.selectedConversation
    Surface(modifier.fillMaxHeight(), color = Canvas) {
        if (conversation == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EmptyMark()
                    Spacer(Modifier.height(4.dp))
                    Text("Pilih percakapan", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text("Pesanmu akan tampil di sini.", color = Muted)
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().height(72.dp).background(Color.White).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    onBack?.let { TextButton(onClick = it) { Text("‹", fontSize = 28.sp) } }
                    Avatar(conversation.participant.displayName)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(conversation.participant.displayName, fontWeight = FontWeight.Bold, color = Ink)
                        Text("Percakapan langsung", color = Muted, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { onCall("AUDIO") }) { Text("Audio") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onCall("VIDEO") }) { Text("Video") }
                }
                HorizontalDivider(color = Border)
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.nextCursor != null) {
                        item {
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !state.loading,
                                onClick = onLoadOlder,
                            ) { Text(if (state.loading) "Memuat…" else "Muat pesan sebelumnya") }
                        }
                    }
                    items(state.messages, key = { it.clientMessageId }) { message ->
                        MessageBubble(message, message.senderId == currentUserId, onRetry)
                    }
                    if (state.messages.isEmpty() && !state.loading) {
                        item {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                EmptyMark(compact = true)
                                Text("Mulai percakapan", fontWeight = FontWeight.SemiBold, color = Ink)
                                Text("Kirim pesan pertama untuk membuka obrolan.", color = Muted, fontSize = 12.sp)
                            }
                        }
                    }
                    if (state.peerTyping) item { Text("sedang mengetik…", color = Muted, fontSize = 12.sp) }
                }
                MessageComposer(sending = state.sending, onTyping = onTyping, onSend = onSend)
            }
        }
    }
}

@Composable
private fun CallOverlay(
    state: CallState,
    media: CallMediaState,
    participantName: String,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onEnd: () -> Unit,
    onDismiss: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color(0xCC0A0F1D)).padding(24.dp), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(24.dp), color = Ink, tonalElevation = 8.dp, border = BorderStroke(1.dp, Color(0xFF303A50))) {
            Column(
                Modifier.width(400.dp).padding(30.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(state.call?.mode?.let { "$it CALL" } ?: "CALL", color = Color(0xFFAEBcff), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(participantName, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(callStatusLabel(state), color = Color.White.copy(alpha = .72f))
                if (state.call?.mode == "VIDEO" && state.mediaSupported && state.status in setOf("CONNECTING", "ACTIVE")) {
                    Box(
                        Modifier.fillMaxWidth().height(220.dp).background(Color(0xFF0E1628), RoundedCornerShape(16.dp)),
                    ) {
                        media.remoteVideoTrack?.let { track ->
                            CallVideoSurface(track, Modifier.fillMaxSize())
                        } ?: Text(
                            "Menunggu video lawan bicara…",
                            modifier = Modifier.align(Alignment.Center),
                            color = Color.White.copy(alpha = .62f),
                            fontSize = 12.sp,
                        )
                        media.localVideoTrack?.let { track ->
                            Surface(
                                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).size(width = 104.dp, height = 78.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = .25f)),
                                color = Color(0xFF172033),
                            ) {
                                CallVideoSurface(track, Modifier.fillMaxSize())
                            }
                        }
                    }
                }
                if (!state.mediaSupported && state.status in setOf("CONNECTING", "ACTIVE")) {
                    Text("Media belum tersedia pada target ini; signalling dan lifecycle tetap aktif.", color = Color(0xFFFFD7A8), fontSize = 12.sp)
                }
                state.error?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 12.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.status == "INCOMING_RINGING") {
                        Button(onClick = onAccept) { Text("Terima") }
                        OutlinedButton(onClick = onReject) { Text("Tolak", color = Color.White) }
                    } else if (state.status == "ENDED") {
                        Button(onClick = onDismiss) { Text("Tutup") }
                    } else {
                        Button(onClick = onEnd) { Text("Akhiri") }
                    }
                }
                if (state.mediaSupported && state.status in setOf("CONNECTING", "ACTIVE")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        OutlinedButton(onClick = onToggleMute) { Text(if (state.muted) "Aktifkan mic" else "Bisukan", color = Color.White) }
                        OutlinedButton(onClick = onToggleSpeaker) { Text(if (state.speakerEnabled) "Earpiece" else "Speaker", color = Color.White) }
                    }
                    if (state.call?.mode == "VIDEO") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        ) {
                            OutlinedButton(onClick = onToggleCamera) { Text(if (state.cameraEnabled) "Kamera off" else "Kamera on", color = Color.White) }
                            OutlinedButton(onClick = onSwitchCamera) { Text("Ganti", color = Color.White) }
                        }
                    }
                }
            }
        }
    }
}

private fun callStatusLabel(state: CallState): String = when (state.status) {
    "OUTGOING_RINGING" -> "Memanggil…"
    "INCOMING_RINGING" -> "Panggilan masuk"
    "CONNECTING" -> "Menghubungkan…"
    "ACTIVE" -> "Terhubung"
    "ENDED" -> "Panggilan berakhir"
    else -> state.status.lowercase()
}

@Composable
private fun MessageComposer(sending: Boolean, onTyping: (Boolean) -> Unit, onSend: (String) -> Unit) {
    var body by remember { mutableStateOf("") }
    Row(
        Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = body,
            onValueChange = { body = it; onTyping(it.isNotBlank()) },
            modifier = Modifier.weight(1f),
            placeholder = { Text("Tulis pesan…") },
            maxLines = 4,
        )
        Button(
            enabled = body.isNotBlank() && !sending,
            onClick = { val value = body; body = ""; onTyping(false); onSend(value) },
        ) { Text(if (sending) "…" else "Kirim") }
    }
}

@Composable
private fun MessageBubble(message: MessageResponse, mine: Boolean, onRetry: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Surface(
            color = if (mine) BincangBlue else Color.White,
            shape = if (mine) RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp) else RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp),
            tonalElevation = if (mine) 0.dp else 1.dp,
            border = if (mine) null else BorderStroke(1.dp, Border),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).widthIn(max = 560.dp)) {
                Text(message.body, color = if (mine) Color.White else Ink)
                Text(deliveryLabel(message.deliveryState), color = if (mine) Color.White.copy(alpha = .72f) else Muted, fontSize = 10.sp, modifier = Modifier.align(Alignment.End))
                if (message.deliveryState == "FAILED") {
                    TextButton(
                        modifier = Modifier.align(Alignment.End),
                        onClick = { onRetry(message.clientMessageId) },
                    ) { Text("Coba lagi", color = if (mine) Color.White else BincangBlue, fontSize = 11.sp) }
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(conversation: ConversationResponse, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
        onClick = onClick,
        color = if (selected) PrimarySoft else Color.Transparent,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(conversation.participant.displayName)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(conversation.participant.displayName, fontWeight = FontWeight.SemiBold, color = Ink)
                Text(conversation.lastMessage?.body ?: "Mulai percakapan", maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun UserRow(user: UserSummary, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
        onClick = onClick,
        color = Color.Transparent,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(user.displayName)
            Text(user.displayName, Modifier.padding(start = 12.dp).weight(1f), fontWeight = FontWeight.SemiBold, color = Ink)
            Text("Mulai", color = BincangBlue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Avatar(name: String) {
    Box(Modifier.size(42.dp).background(PrimarySoft, CircleShape), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = BincangBlue, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Brand(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(34.dp).background(BincangBlue, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
            Text("B", color = Color.White, fontWeight = FontWeight.Black)
        }
        Text("Bincang", fontSize = 21.sp, fontWeight = FontWeight.Black, color = Ink)
    }
}

@Composable
private fun EmptyMark(compact: Boolean = false) {
    val size = if (compact) 44.dp else 64.dp
    val radius = if (compact) 15.dp else 22.dp
    Box(Modifier.size(size).background(BincangBlue, RoundedCornerShape(radius)), contentAlignment = Alignment.Center) {
        Text("B", color = Color.White, fontSize = if (compact) 17.sp else 24.sp, fontWeight = FontWeight.Black)
    }
}

private fun deliveryLabel(state: String): String = when (state) {
    "SENDING" -> "Mengirim"
    "SENT" -> "Terkirim"
    "DELIVERED" -> "Tersampaikan"
    "READ" -> "Dibaca"
    "FAILED" -> "Gagal"
    else -> state
}

@Composable
private fun LinearLoading() {
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = BincangBlue)
    }
}
