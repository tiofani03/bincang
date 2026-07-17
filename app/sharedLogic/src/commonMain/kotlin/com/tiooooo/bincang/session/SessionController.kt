package com.tiooooo.bincang.session

import com.tiooooo.bincang.api.BincangApi
import com.tiooooo.bincang.api.BincangApiClient
import com.tiooooo.bincang.api.BincangApiException
import com.tiooooo.bincang.api.LoginRequest
import com.tiooooo.bincang.api.RegisterRequest
import com.tiooooo.bincang.api.SessionResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class SessionState(
    val restoring: Boolean = false,
    val submitting: Boolean = false,
    val session: SessionResponse? = null,
    val error: String? = null,
    val notice: String? = null,
)

class SessionController(
    val api: BincangApi = BincangApiClient(),
    private val storage: SessionStorage = platformSessionStorage(),
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val clearClientData: () -> Unit = { platformSecureStorage("pending_messages").clear() },
) : AutoCloseable {
    private val mutableState = MutableStateFlow(SessionState())
    private val refreshMutex = Mutex()

    val state: StateFlow<SessionState> = mutableState.asStateFlow()

    suspend fun restore() {
        mutableState.value = mutableState.value.copy(restoring = true, error = null)
        val stored = storage.read()?.let { encoded ->
            runCatching { json.decodeFromString<SessionResponse>(encoded) }.getOrNull()
        }
        if (stored == null) {
            clearClientData()
            mutableState.value = SessionState()
            return
        }
        runCatching {
            val user = api.currentUser(stored.accessToken)
            stored.copy(user = user)
        }.recoverCatching { error ->
            if (error is BincangApiException && error.statusCode == 401) {
                api.refresh(stored.refreshToken)
            } else {
                throw error
            }
        }.onSuccess(::setSession)
            .onFailure {
                storage.clear()
                clearClientData()
                mutableState.value = SessionState(error = "Sesi berakhir. Silakan masuk kembali.")
            }
    }

    suspend fun register(email: String, password: String, displayName: String): Boolean = submit {
        api.register(RegisterRequest(email, password, displayName, clientPlatformCode()))
    }

    suspend fun login(email: String, password: String): Boolean = submit {
        api.login(LoginRequest(email, password, clientPlatformCode()))
    }

    suspend fun logout() {
        val session = mutableState.value.session
        if (session != null) {
            runCatching { api.logout(session.accessToken, session.refreshToken) }
        }
        storage.clear()
        clearClientData()
        mutableState.value = SessionState()
    }

    suspend fun forgotPassword(email: String): Boolean {
        mutableState.value = mutableState.value.copy(submitting = true, error = null, notice = null)
        return runCatching { api.forgotPassword(email) }.fold(
            onSuccess = {
                mutableState.value = mutableState.value.copy(
                    submitting = false,
                    notice = "Jika akun tersedia, instruksi reset telah dikirim.",
                )
                true
            },
            onFailure = { error ->
                mutableState.value = mutableState.value.copy(
                    submitting = false,
                    error = (error as? BincangApiException)?.message ?: "Tidak dapat terhubung ke server.",
                )
                false
            },
        )
    }

    suspend fun deleteAccount(password: String): Boolean {
        mutableState.value = mutableState.value.copy(submitting = true, error = null, notice = null)
        return runCatching { authenticated { api.deleteAccount(it, password) } }.fold(
            onSuccess = {
                storage.clear()
                clearClientData()
                mutableState.value = SessionState()
                true
            },
            onFailure = { error ->
                mutableState.value = mutableState.value.copy(
                    submitting = false,
                    error = (error as? BincangApiException)?.message ?: "Tidak dapat menghapus akun.",
                )
                false
            },
        )
    }

    suspend fun <T> authenticated(block: suspend (accessToken: String) -> T): T {
        val current = requireNotNull(mutableState.value.session) { "Authentication is required" }
        return try {
            block(current.accessToken)
        } catch (error: BincangApiException) {
            if (error.statusCode != 401) throw error
            val refreshed = refreshMutex.withLock {
                val latest = requireNotNull(mutableState.value.session) { "Authentication is required" }
                if (latest.accessToken != current.accessToken) latest else api.refresh(latest.refreshToken).also(::setSession)
            }
            block(refreshed.accessToken)
        }
    }

    fun clearError() {
        mutableState.value = mutableState.value.copy(error = null, notice = null)
    }

    override fun close() {
        api.close()
    }

    private suspend fun submit(action: suspend () -> SessionResponse): Boolean {
        mutableState.value = mutableState.value.copy(submitting = true, error = null, notice = null)
        return runCatching { action() }
            .onSuccess(::setSession)
            .fold(
                onSuccess = { true },
                onFailure = { error ->
                    mutableState.value = mutableState.value.copy(
                        submitting = false,
                        error = (error as? BincangApiException)?.message ?: "Tidak dapat terhubung ke server.",
                    )
                    false
                },
            )
    }

    private fun setSession(session: SessionResponse) {
        storage.write(json.encodeToString(session))
        mutableState.value = SessionState(session = session)
    }
}
