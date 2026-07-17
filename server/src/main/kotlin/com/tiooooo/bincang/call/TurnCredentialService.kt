package com.tiooooo.bincang.call

import com.tiooooo.bincang.config.TurnConfig
import java.time.Instant
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class TurnCredentialService(private val config: TurnConfig) {
    fun create(userId: String, now: Instant = Instant.now()): TurnCredentialsResponse {
        val expiresAt = now.plusSeconds(config.credentialTtlSeconds)
        val username = "${expiresAt.epochSecond}:$userId"
        val mac = Mac.getInstance("HmacSHA1").apply {
            init(SecretKeySpec(config.sharedSecret.toByteArray(Charsets.UTF_8), "HmacSHA1"))
        }
        val credential = Base64.getEncoder().encodeToString(mac.doFinal(username.toByteArray(Charsets.UTF_8)))
        val urls = buildList {
            add("stun:${config.host}:${config.port}")
            add("turn:${config.host}:${config.port}?transport=udp")
            add("turn:${config.host}:${config.port}?transport=tcp")
            config.tlsPort?.let { add("turns:${config.host}:$it?transport=tcp") }
        }
        return TurnCredentialsResponse(
            iceServers = listOf(
                IceServerResponse(
                    urls = urls,
                    username = username,
                    credential = credential,
                ),
            ),
            expiresAt = expiresAt.toString(),
        )
    }
}
