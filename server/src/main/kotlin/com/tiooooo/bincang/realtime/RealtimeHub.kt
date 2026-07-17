package com.tiooooo.bincang.realtime

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import com.tiooooo.bincang.observability.AppMetrics

class RealtimeHub(
    private val json: Json = Json { explicitNulls = false },
    private val metrics: AppMetrics = AppMetrics.NOOP,
) {
    private val connections = ConcurrentHashMap<String, ConcurrentHashMap<String, Connection>>()
    @Volatile
    private var distribution: RealtimeDistribution? = null

    fun attach(distribution: RealtimeDistribution) {
        this.distribution = distribution
        distribution.subscribe(::deliver)
    }

    fun connect(userId: String, send: suspend (String) -> Unit): ConnectionHandle {
        val connectionId = UUID.randomUUID().toString()
        val connection = Connection(send)
        connections.computeIfAbsent(userId) { ConcurrentHashMap() }[connectionId] = connection
        metrics.socketConnected()
        return ConnectionHandle(userId, connectionId)
    }

    fun disconnect(handle: ConnectionHandle) {
        var disconnected = false
        connections[handle.userId]?.let { userConnections ->
            disconnected = userConnections.remove(handle.connectionId) != null
            if (userConnections.isEmpty()) connections.remove(handle.userId, userConnections)
        }
        if (disconnected) metrics.socketDisconnected()
    }

    suspend fun publish(userIds: Collection<String>, type: String, payload: JsonObject) {
        metrics.realtimeEventPublished()
        val encoded = json.encodeToString(
            RealtimeEvent(
                eventId = UUID.randomUUID().toString(),
                type = type,
                timestamp = Instant.now().toString(),
                payload = payload,
            ),
        )
        val envelope = DistributedRealtimeEnvelope(userIds.toSet().toList(), encoded)
        val published = distribution?.let { runCatching { it.publish(envelope) }.isSuccess } ?: false
        if (!published) deliver(envelope)
    }

    private suspend fun deliver(envelope: DistributedRealtimeEnvelope) {
        envelope.userIds.toSet().flatMap { connections[it]?.values.orEmpty() }.forEach { connection ->
            runCatching { connection.send(envelope.encodedEvent) }
        }
    }

    fun isOnline(userId: String): Boolean = connections[userId]?.isNotEmpty() == true

    private class Connection(private val sender: suspend (String) -> Unit) {
        private val mutex = Mutex()
        suspend fun send(message: String) = mutex.withLock { sender(message) }
    }
}

data class ConnectionHandle(val userId: String, val connectionId: String)
