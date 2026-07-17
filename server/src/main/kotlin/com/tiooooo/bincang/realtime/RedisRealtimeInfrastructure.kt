package com.tiooooo.bincang.realtime

import io.lettuce.core.RedisClient
import io.lettuce.core.ScriptOutputType
import io.lettuce.core.pubsub.RedisPubSubAdapter
import io.lettuce.core.pubsub.StatefulRedisPubSubConnection
import io.lettuce.core.api.StatefulRedisConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class DistributedRealtimeEnvelope(
    val userIds: List<String>,
    val encodedEvent: String,
)

interface RealtimeDistribution : AutoCloseable {
    fun subscribe(listener: suspend (DistributedRealtimeEnvelope) -> Unit)
    suspend fun publish(envelope: DistributedRealtimeEnvelope)
    suspend fun storeTicket(ticketHash: String, userId: String, ttlSeconds: Long)
    suspend fun consumeTicket(ticketHash: String): String?
    suspend fun isReady(): Boolean
    suspend fun allowRateLimit(key: String, limit: Int, windowSeconds: Long): Boolean
}

class RedisRealtimeInfrastructure(
    redisUrl: String,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : RealtimeDistribution {
    private val client = RedisClient.create(redisUrl)
    private val commandConnection: StatefulRedisConnection<String, String> = client.connect()
    private val pubSubConnection: StatefulRedisPubSubConnection<String, String> = client.connectPubSub()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var subscribed = false

    override fun subscribe(listener: suspend (DistributedRealtimeEnvelope) -> Unit) {
        if (subscribed) return
        subscribed = true
        pubSubConnection.addListener(object : RedisPubSubAdapter<String, String>() {
            override fun message(channel: String, message: String) {
                if (channel != EVENTS_CHANNEL) return
                val envelope = runCatching { json.decodeFromString<DistributedRealtimeEnvelope>(message) }.getOrNull() ?: return
                scope.launch { listener(envelope) }
            }
        })
        pubSubConnection.async().subscribe(EVENTS_CHANNEL)
    }

    override suspend fun publish(envelope: DistributedRealtimeEnvelope) = withContext(Dispatchers.IO) {
        commandConnection.sync().publish(EVENTS_CHANNEL, json.encodeToString(envelope))
        Unit
    }

    override suspend fun storeTicket(ticketHash: String, userId: String, ttlSeconds: Long) = withContext(Dispatchers.IO) {
        commandConnection.sync().setex("$TICKET_PREFIX$ticketHash", ttlSeconds, userId)
        Unit
    }

    override suspend fun consumeTicket(ticketHash: String): String? = withContext(Dispatchers.IO) {
        commandConnection.sync().getdel("$TICKET_PREFIX$ticketHash")
    }

    override suspend fun isReady(): Boolean = withContext(Dispatchers.IO) {
        runCatching { commandConnection.sync().ping() == "PONG" }.getOrDefault(false)
    }

    override suspend fun allowRateLimit(key: String, limit: Int, windowSeconds: Long): Boolean = withContext(Dispatchers.IO) {
        val count = commandConnection.sync().eval<Long>(
            RATE_LIMIT_SCRIPT,
            ScriptOutputType.INTEGER,
            arrayOf(key),
            windowSeconds.toString(),
        )
        count <= limit
    }

    override fun close() {
        scope.cancel()
        pubSubConnection.close()
        commandConnection.close()
        client.shutdown()
    }

    private companion object {
        const val EVENTS_CHANNEL = "bincang:realtime:events:v1"
        const val TICKET_PREFIX = "bincang:realtime:ticket:"
        const val RATE_LIMIT_SCRIPT = "local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],ARGV[1]); end; return n"
    }
}
