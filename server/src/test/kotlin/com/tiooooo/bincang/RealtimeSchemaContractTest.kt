package com.tiooooo.bincang

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RealtimeSchemaContractTest {
    private val contract = requireNotNull(javaClass.getResource("/schema/realtime-v1.json")) {
        "The realtime schema must be packaged with the server"
    }.readText()
    private val document = Json.parseToJsonElement(contract).jsonObject

    @Test
    fun usesVersionedJsonSchemaAndDefinesBothFrameDirections() {
        assertEquals("https://json-schema.org/draft/2020-12/schema", document.getValue("\$schema").jsonPrimitive.content)
        assertEquals("https://bincang.local/schema/realtime-v1.json", document.getValue("\$id").jsonPrimitive.content)

        val definitions = document.getValue("\$defs").jsonObject
        setOf("ClientEvent", "ServerEvent", "Message", "Call", "SessionDescription", "IceCandidate").forEach {
            assertTrue(it in definitions, "Missing realtime definition: $it")
        }
    }

    @Test
    fun capturesEveryImplementedClientAndServerEventType() {
        val expectedTypes = setOf(
            "chat.typing",
            "call.offer",
            "call.answer",
            "call.ice_candidate",
            "presence.changed",
            "message.created",
            "message.read",
            "call.ringing",
            "call.accepted",
            "call.ended",
            "system.error",
        )
        val documentedTypes = Regex("\"((?:chat|call|presence|message|system)\\.[a-z_]+)\"")
            .findAll(contract)
            .map { it.groupValues[1] }
            .toSet()
        assertEquals(expectedTypes, documentedTypes)

        assertContains(contract, "\"fromUserId\"")
        assertContains(contract, "\"description\"")
        assertContains(contract, "\"candidate\"")
    }

    @Test
    fun allLocalDefinitionsResolve() {
        val definitions = document.getValue("\$defs").jsonObject.keys
        val references = Regex("\"\\\$ref\": \"#/\\\$defs/([^\"]+)\"")
            .findAll(contract)
            .map { it.groupValues[1] }
            .toList()

        assertTrue(references.isNotEmpty())
        references.forEach { assertTrue(it in definitions, "Unresolved realtime definition: $it") }
    }
}
