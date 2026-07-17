package com.tiooooo.bincang.call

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

fun Route.callRoutes(callService: CallService, turnCredentialService: TurnCredentialService) {
    authenticate(ACCESS_TOKEN_AUTH) {
        route("/v1") {
            get("/turn-credentials") {
                call.respond(turnCredentialService.create(call.authenticatedUserId()))
            }
            route("/calls") {
                get("/active") {
                    call.respond(ActiveCallResponse(callService.active(call.authenticatedUserId())))
                }
                post {
                    call.respond(
                        HttpStatusCode.Created,
                        callService.create(call.authenticatedUserId(), call.receive<CreateCallRequest>()),
                    )
                }
                post("/{callId}/accept") {
                    call.respond(callService.accept(call.authenticatedUserId(), call.requireCallId()))
                }
                post("/{callId}/reject") {
                    call.respond(callService.reject(call.authenticatedUserId(), call.requireCallId()))
                }
                post("/{callId}/end") {
                    call.respond(
                        callService.end(
                            call.authenticatedUserId(),
                            call.requireCallId(),
                            call.receive<EndCallRequest>(),
                        ),
                    )
                }
            }
        }
    }
}

private fun io.ktor.server.application.ApplicationCall.requireCallId(): String =
    parameters["callId"]?.takeIf(String::isNotBlank) ?: error("The call route must define callId")
