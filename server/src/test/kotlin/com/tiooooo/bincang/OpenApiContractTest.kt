package com.tiooooo.bincang

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OpenApiContractTest {
    private val contract: String = requireNotNull(javaClass.getResource("/openapi/v1.yaml")) {
        "The versioned OpenAPI resource must be packaged with the server"
    }.readText()

    @Test
    fun documentsEveryProductRestPath() {
        val expectedPaths = setOf(
            "/auth/register",
            "/auth/login",
            "/auth/refresh",
            "/auth/logout",
            "/auth/verify-email",
            "/auth/resend-verification",
            "/auth/forgot-password",
            "/auth/reset-password",
            "/me",
            "/devices",
            "/devices/current",
            "/devices/{deviceId}",
            "/users",
            "/conversations",
            "/conversations/direct",
            "/conversations/{conversationId}/messages",
            "/conversations/{conversationId}/read",
            "/calls",
            "/calls/active",
            "/calls/{callId}/accept",
            "/calls/{callId}/reject",
            "/calls/{callId}/end",
            "/turn-credentials",
            "/realtime/ticket",
        )
        val documentedPaths = Regex("^  (/[^:]+):$", RegexOption.MULTILINE)
            .findAll(contract)
            .map { it.groupValues[1] }
            .toSet()

        assertEquals(expectedPaths, documentedPaths)
    }

    @Test
    fun definesUniqueOperationsAndDtoSchemas() {
        val operationIds = Regex("^      operationId: (\\S+)$", RegexOption.MULTILINE)
            .findAll(contract)
            .map { it.groupValues[1] }
            .toList()
        assertEquals(26, operationIds.size)
        assertEquals(operationIds.size, operationIds.toSet().size, "operationId values must be unique")

        val requiredSchemas = setOf(
            "RegisterRequest",
            "LoginRequest",
            "RefreshSessionRequest",
            "LogoutRequest",
            "SessionResponse",
            "UserResponse",
            "DeviceResponse",
            "ConversationResponse",
            "MessageResponse",
            "MessagePageResponse",
            "CallResponse",
            "TurnCredentialsResponse",
            "RealtimeTicketResponse",
            "ApiErrorEnvelope",
        )
        requiredSchemas.forEach { schema -> assertContains(contract, "\n    $schema:\n") }
    }

    @Test
    fun requestOperationsReferenceTheirKotlinDtoCounterparts() {
        val requestSchemasByOperation = mapOf(
            "register" to "RegisterRequest",
            "login" to "LoginRequest",
            "refreshSession" to "RefreshSessionRequest",
            "logout" to "LogoutRequest",
            "verifyEmail" to "VerifyEmailRequest",
            "forgotPassword" to "ForgotPasswordRequest",
            "resetPassword" to "ResetPasswordRequest",
            "deleteCurrentUser" to "DeleteAccountRequest",
            "updateCurrentDevice" to "UpdateDeviceRequest",
            "createDirectConversation" to "CreateDirectConversationRequest",
            "sendMessage" to "SendMessageRequest",
            "markConversationRead" to "MarkReadRequest",
            "createCall" to "CreateCallRequest",
            "endCall" to "EndCallRequest",
        )

        requestSchemasByOperation.forEach { (operationId, schema) ->
            val operation = Regex(
                "operationId: $operationId[\\s\\S]*?^      responses:",
                setOf(RegexOption.MULTILINE),
            ).find(contract)?.value
            assertTrue(operation != null, "Missing operation $operationId")
            assertContains(operation, "requestBody:")
            assertContains(operation, "#/components/schemas/$schema")
        }
    }

    @Test
    fun allLocalComponentReferencesResolve() {
        val sections = mapOf(
            "schemas" to componentNames("schemas"),
            "responses" to componentNames("responses"),
            "parameters" to componentNames("parameters"),
            "securitySchemes" to componentNames("securitySchemes"),
        )
        val references = Regex("\\\$ref: \"#/components/(schemas|responses|parameters|securitySchemes)/([^\"]+)\"")
            .findAll(contract)
            .map { it.groupValues[1] to it.groupValues[2] }
            .toList()

        assertTrue(references.isNotEmpty(), "The contract must use reusable components")
        references.forEach { (section, name) ->
            assertTrue(name in sections.getValue(section), "Unresolved component reference: $section/$name")
        }
    }

    private fun componentNames(section: String): Set<String> {
        val sectionBody = Regex(
            "^  $section:\n([\\s\\S]*?)(?=^  [a-zA-Z][a-zA-Z]+:|\\z)",
            setOf(RegexOption.MULTILINE),
        ).find(contract)?.groupValues?.get(1).orEmpty()
        return Regex("^    ([A-Za-z][A-Za-z0-9]+):$", RegexOption.MULTILINE)
            .findAll(sectionBody)
            .map { it.groupValues[1] }
            .toSet()
    }
}
