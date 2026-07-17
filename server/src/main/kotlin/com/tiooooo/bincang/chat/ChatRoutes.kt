package com.tiooooo.bincang.chat

import com.tiooooo.bincang.auth.ACCESS_TOKEN_AUTH
import com.tiooooo.bincang.auth.authenticatedUserId
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

fun Route.chatRoutes(chatService: ChatService) {
    authenticate(ACCESS_TOKEN_AUTH) {
        route("/v1") {
            get("/users") {
                call.respond(
                    chatService.searchUsers(
                        userId = call.authenticatedUserId(),
                        query = call.request.queryParameters["query"],
                    ),
                )
            }
            route("/conversations") {
                get {
                    call.respond(chatService.listConversations(call.authenticatedUserId()))
                }
                post("/direct") {
                    call.respond(
                        chatService.createDirectConversation(
                            call.authenticatedUserId(),
                            call.receive<CreateDirectConversationRequest>(),
                        ),
                    )
                }
                route("/{conversationId}") {
                    get("/messages") {
                        call.respond(
                            chatService.listMessages(
                                userId = call.authenticatedUserId(),
                                conversationId = call.requireConversationId(),
                                cursor = call.request.queryParameters["cursor"],
                                requestedLimit = call.request.queryParameters["limit"]?.toIntOrNull(),
                            ),
                        )
                    }
                    post("/messages") {
                        call.respond(
                            HttpStatusCode.Created,
                            chatService.sendMessage(
                                call.authenticatedUserId(),
                                call.requireConversationId(),
                                call.receive<SendMessageRequest>(),
                            ),
                        )
                    }
                    post("/read") {
                        chatService.markRead(
                            call.authenticatedUserId(),
                            call.requireConversationId(),
                            call.receive<MarkReadRequest>(),
                        )
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
            }
        }
    }
}

private fun io.ktor.server.application.ApplicationCall.requireConversationId(): String =
    parameters["conversationId"]?.takeIf(String::isNotBlank)
        ?: error("The conversation route must define conversationId")
