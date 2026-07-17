package com.tiooooo.bincang.email

import com.tiooooo.bincang.config.EmailConfig
import com.tiooooo.bincang.database.DatabaseFactory
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Socket
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.sql.Connection
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import com.tiooooo.bincang.observability.AppMetrics

class EmailDispatcher(
    private val database: DatabaseFactory,
    private val config: EmailConfig,
    private val sender: EmailSender = SmtpEmailSender(config),
    private val metrics: AppMetrics = AppMetrics.NOOP,
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    fun start(scope: CoroutineScope): Job = scope.launch(Dispatchers.IO) {
        while (isActive) {
            runCatching { dispatchBatch() }
                .onFailure { logger.error("Email outbox dispatch failed", it) }
            delay(config.pollIntervalMillis)
        }
    }

    internal suspend fun dispatchBatch(limit: Int = 10) {
        val items = withContext(Dispatchers.IO) { claim(limit) }
        items.forEach { item ->
            runCatching { sender.send(render(item)) }
                .onSuccess {
                    if (markSent(item.id)) metrics.emailDelivered()
                }
                .onFailure { error ->
                    metrics.emailDeliveryFailed()
                    logger.warn("Email delivery failed for outbox item {}: {}", item.id, error.message)
                    markFailed(item.id, item.attemptCount)
                }
        }
    }

    private fun claim(limit: Int): List<OutboxEmail> = database.query { connection ->
        transaction(connection) {
            val items = connection.prepareStatement(
                """
                SELECT id, recipient, template, payload_json, attempt_count
                FROM email_outbox
                WHERE status IN ('PENDING', 'PROCESSING') AND available_at <= CURRENT_TIMESTAMP
                ORDER BY created_at
                LIMIT ?
                FOR UPDATE SKIP LOCKED
                """.trimIndent(),
            ).use { statement ->
                statement.setInt(1, limit)
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) add(
                            OutboxEmail(
                                id = result.getString("id"),
                                recipient = result.getString("recipient"),
                                template = result.getString("template"),
                                token = Json.parseToJsonElement(result.getString("payload_json"))
                                    .jsonObject.getValue("token").jsonPrimitive.content,
                                attemptCount = result.getInt("attempt_count"),
                            ),
                        )
                    }
                }
            }
            if (items.isNotEmpty()) {
                connection.prepareStatement(
                    "UPDATE email_outbox SET status = 'PROCESSING', available_at = ? WHERE id = ?",
                ).use { update ->
                    val leaseUntil = OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(5)
                    items.forEach { item ->
                        update.setObject(1, leaseUntil)
                        update.setString(2, item.id)
                        update.addBatch()
                    }
                    update.executeBatch()
                }
            }
            items
        }
    }

    private fun markSent(id: String): Boolean = database.query { connection ->
        connection.prepareStatement(
            "UPDATE email_outbox SET status = 'SENT', payload_json = '{}', processed_at = CURRENT_TIMESTAMP WHERE id = ? AND status = 'PROCESSING'",
        ).use { it.setString(1, id); it.executeUpdate() == 1 }
    }

    private fun markFailed(id: String, previousAttempts: Int) = database.query { connection ->
        val attempt = previousAttempts + 1
        val permanentlyFailed = attempt >= MAX_ATTEMPTS
        val retryAt = OffsetDateTime.now(ZoneOffset.UTC).plusSeconds((1L shl attempt.coerceAtMost(10)).coerceAtMost(900))
        connection.prepareStatement(
            "UPDATE email_outbox SET status = ?, attempt_count = ?, available_at = ?, processed_at = ? WHERE id = ? AND status = 'PROCESSING'",
        ).use {
            it.setString(1, if (permanentlyFailed) "FAILED" else "PENDING")
            it.setInt(2, attempt)
            it.setObject(3, retryAt)
            it.setObject(4, if (permanentlyFailed) OffsetDateTime.now(ZoneOffset.UTC) else null)
            it.setString(5, id)
            it.executeUpdate()
        }
    }

    private fun render(item: OutboxEmail): EmailMessage {
        val encodedToken = URLEncoder.encode(item.token, StandardCharsets.UTF_8)
        return when (item.template) {
            "EMAIL_VERIFY" -> EmailMessage(
                to = item.recipient,
                subject = "Verify your Bincang email",
                body = "Verify your Bincang email by opening this link:\n\n${config.webBaseUrl}/?verifyToken=$encodedToken\n\nThis link expires in 24 hours.",
            )
            "PASSWORD_RESET" -> EmailMessage(
                to = item.recipient,
                subject = "Reset your Bincang password",
                body = "Reset your Bincang password by opening this link:\n\n${config.webBaseUrl}/?resetToken=$encodedToken\n\nThis link expires in 30 minutes. Ignore this email if you did not request it.",
            )
            else -> error("Unsupported email template: ${item.template}")
        }
    }

    private fun <T> transaction(connection: Connection, block: () -> T): T {
        val autoCommit = connection.autoCommit
        connection.autoCommit = false
        return try {
            block().also { connection.commit() }
        } catch (error: Throwable) {
            connection.rollback()
            throw error
        } finally {
            connection.autoCommit = autoCommit
        }
    }

    private data class OutboxEmail(
        val id: String,
        val recipient: String,
        val template: String,
        val token: String,
        val attemptCount: Int,
    )

    private companion object {
        const val MAX_ATTEMPTS = 8
    }
}

fun interface EmailSender {
    fun send(message: EmailMessage)
}

data class EmailMessage(val to: String, val subject: String, val body: String)

class SmtpEmailSender(private val config: EmailConfig) : EmailSender {
    override fun send(message: EmailMessage) {
        requireHeaderSafe(message.to)
        requireHeaderSafe(message.subject)
        requireHeaderSafe(config.fromAddress)

        var socket = Socket(config.smtpHost, config.smtpPort).apply { soTimeout = 10_000 }
        try {
            var channel = SmtpChannel(socket)
            channel.expect(220)
            channel.command("EHLO bincang", 250)

            if (config.startTls) {
                channel.command("STARTTLS", 220)
                socket = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(socket, config.smtpHost, config.smtpPort, true)
                    .apply { soTimeout = 10_000 }
                channel = SmtpChannel(socket)
                channel.command("EHLO bincang", 250)
            }

            if (config.smtpUsername != null && config.smtpPassword != null) {
                channel.command("AUTH LOGIN", 334)
                channel.command(Base64.getEncoder().encodeToString(config.smtpUsername.toByteArray()), 334)
                channel.command(Base64.getEncoder().encodeToString(config.smtpPassword.toByteArray()), 235)
            }

            val envelopeFrom = config.fromAddress.substringAfter('<').substringBefore('>')
            channel.command("MAIL FROM:<$envelopeFrom>", 250)
            channel.command("RCPT TO:<${message.to}>", 250, 251)
            channel.command("DATA", 354)
            channel.data(
                buildString {
                    append("From: ").append(config.fromAddress).append("\r\n")
                    append("To: ").append(message.to).append("\r\n")
                    append("Subject: ").append(message.subject).append("\r\n")
                    append("MIME-Version: 1.0\r\n")
                    append("Content-Type: text/plain; charset=UTF-8\r\n")
                    append("Content-Transfer-Encoding: 8bit\r\n\r\n")
                    append(message.body.replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\r\n"))
                },
            )
            channel.expect(250)
            runCatching { channel.command("QUIT", 221) }
        } finally {
            socket.close()
        }
    }

    private fun requireHeaderSafe(value: String) {
        require('\r' !in value && '\n' !in value) { "Email header contains an invalid newline" }
    }
}

private class SmtpChannel(socket: Socket) {
    private val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
    private val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))

    fun command(value: String, vararg expected: Int) {
        writer.write(value)
        writer.write("\r\n")
        writer.flush()
        expect(*expected)
    }

    fun data(value: String) {
        value.lineSequence().forEach { line ->
            if (line.startsWith('.')) writer.write(".")
            writer.write(line)
            writer.write("\r\n")
        }
        writer.write(".\r\n")
        writer.flush()
    }

    fun expect(vararg expected: Int) {
        var line = reader.readLine() ?: error("SMTP server closed the connection")
        val code = line.take(3).toIntOrNull() ?: error("Invalid SMTP response")
        while (line.length > 3 && line[3] == '-') {
            line = reader.readLine() ?: error("SMTP server closed a multiline response")
        }
        check(code in expected) { "SMTP command failed with status $code" }
    }
}
