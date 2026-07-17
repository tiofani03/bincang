package com.tiooooo.bincang.observability

import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

class AppMetrics(private val enabled: Boolean = true) {
    private val startedAt = Instant.now()
    private val activeSockets = AtomicLong()
    private val realtimeConnections = AtomicLong()
    private val realtimeEvents = AtomicLong()
    private val messagesCreated = AtomicLong()
    private val callsCreated = AtomicLong()
    private val callsTimedOut = AtomicLong()
    private val notificationOutboxItems = AtomicLong()
    private val emailDeliveries = AtomicLong()
    private val emailDeliveryFailures = AtomicLong()
    private val pushDeliveries = AtomicLong()
    private val pushDeliveryFailures = AtomicLong()

    fun socketConnected() {
        if (!enabled) return
        activeSockets.incrementAndGet()
        realtimeConnections.incrementAndGet()
    }

    fun socketDisconnected() {
        if (!enabled) return
        activeSockets.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
    }

    fun realtimeEventPublished() { if (enabled) realtimeEvents.incrementAndGet() }
    fun messageCreated() { if (enabled) messagesCreated.incrementAndGet() }
    fun callCreated() { if (enabled) callsCreated.incrementAndGet() }
    fun callTimedOut() { if (enabled) callsTimedOut.incrementAndGet() }
    fun notificationOutboxItems(count: Long) { if (enabled) notificationOutboxItems.addAndGet(count) }
    fun emailDelivered() { if (enabled) emailDeliveries.incrementAndGet() }
    fun emailDeliveryFailed() { if (enabled) emailDeliveryFailures.incrementAndGet() }
    fun pushDelivered() { if (enabled) pushDeliveries.incrementAndGet() }
    fun pushDeliveryFailed() { if (enabled) pushDeliveryFailures.incrementAndGet() }

    fun renderPrometheus(now: Instant = Instant.now()): String = buildString {
        gauge("bincang_uptime_seconds", now.epochSecond - startedAt.epochSecond)
        gauge("bincang_realtime_active_sockets", activeSockets.get())
        counter("bincang_realtime_connections_total", realtimeConnections.get())
        counter("bincang_realtime_events_published_total", realtimeEvents.get())
        counter("bincang_messages_created_total", messagesCreated.get())
        counter("bincang_calls_created_total", callsCreated.get())
        counter("bincang_calls_timed_out_total", callsTimedOut.get())
        counter("bincang_notification_outbox_items_total", notificationOutboxItems.get())
        counter("bincang_email_deliveries_total", emailDeliveries.get())
        counter("bincang_email_delivery_failures_total", emailDeliveryFailures.get())
        counter("bincang_push_deliveries_total", pushDeliveries.get())
        counter("bincang_push_delivery_failures_total", pushDeliveryFailures.get())
    }

    private fun StringBuilder.gauge(name: String, value: Long) {
        append("# TYPE ").append(name).append(" gauge\n")
        append(name).append(' ').append(value).append('\n')
    }

    private fun StringBuilder.counter(name: String, value: Long) {
        append("# TYPE ").append(name).append(" counter\n")
        append(name).append(' ').append(value).append('\n')
    }

    companion object {
        val NOOP = AppMetrics(enabled = false)
    }
}
