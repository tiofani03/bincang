package com.tiooooo.bincang.realtime

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

class RealtimeTicketService(
    private val ttlSeconds: Long = 60,
    private val distribution: RealtimeDistribution? = null,
) {
    private val random = SecureRandom()
    private val tickets = ConcurrentHashMap<String, Ticket>()

    suspend fun create(userId: String): RealtimeTicketResponse {
        cleanupExpired()
        val raw = ByteArray(32).also(random::nextBytes)
            .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        val ticketHash = hash(raw)
        val stored = distribution?.let { runCatching { it.storeTicket(ticketHash, userId, ttlSeconds) }.isSuccess } ?: false
        if (!stored) tickets[ticketHash] = Ticket(userId, Instant.now().plusSeconds(ttlSeconds))
        return RealtimeTicketResponse(raw, ttlSeconds)
    }

    suspend fun consume(raw: String): String? {
        if (raw.length !in 32..256) return null
        val ticketHash = hash(raw)
        distribution?.let { runCatching { it.consumeTicket(ticketHash) }.getOrNull() }?.let { return it }
        val ticket = tickets.remove(ticketHash) ?: return null
        return ticket.userId.takeIf { ticket.expiresAt.isAfter(Instant.now()) }
    }

    private fun cleanupExpired(now: Instant = Instant.now()) {
        tickets.entries.removeIf { !it.value.expiresAt.isAfter(now) }
    }

    private fun hash(raw: String): String = MessageDigest.getInstance("SHA-256")
        .digest(raw.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    private data class Ticket(val userId: String, val expiresAt: Instant)
}
