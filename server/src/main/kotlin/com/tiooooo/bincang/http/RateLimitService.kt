package com.tiooooo.bincang.http

import com.tiooooo.bincang.realtime.RealtimeDistribution
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

class RateLimitService(private val distribution: RealtimeDistribution? = null) {
    private data class Window(var count: Int, val expiresAt: Instant)
    private val local = ConcurrentHashMap<String, Window>()

    suspend fun requireAllowed(bucket: String, subject: String, limit: Int, windowSeconds: Long) {
        val key = "bincang:rate:$bucket:${subject.take(160)}"
        val distributed = distribution?.let {
            runCatching { it.allowRateLimit(key, limit, windowSeconds) }.getOrNull()
        }
        val allowed = distributed ?: allowLocal(key, limit, windowSeconds)
        if (!allowed) {
            throw ApiException(
                io.ktor.http.HttpStatusCode.TooManyRequests,
                "rate_limited",
                "Too many requests. Try again later.",
            )
        }
    }

    private fun allowLocal(key: String, limit: Int, windowSeconds: Long): Boolean {
        val now = Instant.now()
        val window = local.compute(key) { _, current ->
            if (current == null || !current.expiresAt.isAfter(now)) Window(1, now.plusSeconds(windowSeconds))
            else current.apply { count += 1 }
        } ?: return true
        if (local.size > 10_000) local.entries.removeIf { !it.value.expiresAt.isAfter(now) }
        return window.count <= limit
    }
}
