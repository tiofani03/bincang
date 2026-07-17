package com.tiooooo.bincang.device

import com.tiooooo.bincang.auth.ACCESS_TOKEN_AUTH
import com.tiooooo.bincang.auth.authenticatedDeviceId
import com.tiooooo.bincang.auth.authenticatedUserId
import com.tiooooo.bincang.http.ApiException
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.put

fun Route.deviceRoutes(service: DeviceService) {
    authenticate(ACCESS_TOKEN_AUTH) {
        get("/v1/devices") {
            call.respond(service.list(call.authenticatedUserId(), call.authenticatedDeviceId()))
        }
        put("/v1/devices/current") {
            call.respond(service.update(call.authenticatedUserId(), call.authenticatedDeviceId(), call.receive<UpdateDeviceRequest>()))
        }
        delete("/v1/devices/{deviceId}") {
            val deviceId = call.parameters["deviceId"]
                ?: throw ApiException(HttpStatusCode.BadRequest, "invalid_device_id", "Device id is required")
            service.delete(call.authenticatedUserId(), deviceId)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}
