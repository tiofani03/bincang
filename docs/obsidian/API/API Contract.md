---
title: API Contract
category: api
status: active
last_updated: 2026-07-17
related:
  - "[[../Features/Chat and Call MVP]]"
  - "[[../ADR/ADR-001 Realtime, WebRTC, and TURN Architecture]]"
tags:
  - api
  - websocket
  - contract
---

# API Contract

## Purpose

Bincang clients integrate through versioned REST and WebSocket contracts. The executable HTTP contract lives at `server/src/main/resources/openapi/v1.yaml`; the bidirectional realtime frame schema lives at `server/src/main/resources/schema/realtime-v1.json`. A running server exposes them at `/openapi/v1.yaml` and `/schema/realtime-v1.json`.

## Runtime endpoints

| Endpoint | Purpose |
| --- | --- |
| `GET /health/live` | Confirms that the Ktor process is serving requests. |
| `GET /health/ready` | Confirms that PostgreSQL and configured Redis coordination are reachable. |
| `GET /v1` | Announces the active API version. |
| `GET /openapi/v1.yaml` | Returns the maintained OpenAPI contract. |
| `GET /schema/realtime-v1.json` | Returns the JSON Schema for client commands and server WebSocket events. |
| `GET /metrics` | Returns aggregate Prometheus text metrics; require `METRICS_BEARER_TOKEN` outside trusted local networks. |

The API uses JSON for product requests and responses. Errors share a stable envelope containing `code`, `message`, and optional string details. Authentication, user lookup, direct chat, call lifecycle and active-call resynchronization, TURN credentials, and realtime-ticket routes are implemented. The OpenAPI document defines all 24 product REST paths and 26 operations, including request/response DTOs, structured errors, reusable path/query parameters, bearer and refresh-cookie security, validation bounds, and domain enums.

`OpenApiContractTest` locks the product path inventory, operation-ID uniqueness, body DTO mappings, required public schemas, and every local component reference. `RealtimeSchemaContractTest` parses the JSON Schema, locks all implemented event types and core definitions, and resolves every local schema reference. The server test host proves that both packaged artifacts are served with their expected media types. Kotlin DTOs and route behavior remain the implementation source of truth; contract changes must update both in the same task.

`npm run verify:openapi-client` adds a consumer-side compatibility gate. It uses the pinned `openapi-typescript` 7.13.0 CLI to parse and validate the local OpenAPI YAML, writes generated types only under ignored `build/contracts/`, and compiles both the generated artifact and `scripts/openapi-client-smoke.ts` with strict TypeScript plus unchecked-index protection. The smoke consumer exercises typed auth registration, direct-conversation creation, message send, realtime-ticket success, and structured unauthorized responses. CI runs this after `npm ci`, so an OpenAPI change that no longer generates or changes these consumer-facing shapes fails the web job.

## Implemented product operations

| Area | Operations | Main errors |
| --- | --- | --- |
| Session | register, login, refresh, logout, current user | `validation_error`, `email_exists`, `invalid_credentials`, `invalid_refresh_token` |
| Recovery | verify/resend email, request/complete password reset | `invalid_account_token`, `validation_error`, rate-limit response |
| Privacy | password-confirmed account deletion and identity anonymization | `invalid_credentials`, `invalid_session` |
| Devices | list sessions, register/remove push token, revoke a device | `device_not_found`, `invalid_push_token` |
| Discovery | search/list users | `invalid_access_token` |
| Chat | list/create direct conversation, list/send messages, mark read | `conversation_not_found`, `message_not_found`, `validation_error` |
| Call | create, accept, reject, end | `user_busy`, `call_not_found`, `invalid_call_state` |
| Media infrastructure | obtain temporary ICE/TURN credentials | `invalid_access_token` |
| Realtime | obtain one-time ticket and connect to `/v1/realtime?ticket=...` | WebSocket policy close for invalid, expired, or reused tickets |

Message bodies are limited to 4,000 characters and `clientMessageId` to 64 characters. History uses a message-ID cursor and a limit clamped to 1–100. Call modes are `AUDIO` and `VIDEO`.

Web login/register responses rotate the refresh credential into a `HttpOnly`, `SameSite=Lax` cookie scoped to `/v1/auth`; the JSON `refreshToken` is blank for web sessions. Native clients continue sending the opaque refresh token in the request body. Production must set `WEB_COOKIE_SECURE=true` and serve the web client/API on a same-site HTTPS topology.

When a refresh/logout request uses that cookie, the server requires the request `Origin` to match `ALLOWED_ORIGINS`; a mismatch or missing origin returns `invalid_origin` with HTTP 403. This check does not apply to native clients that submit their opaque refresh token in the body.

## Realtime event envelope

Every server-to-client WebSocket event uses the following fields:

```json
{
  "eventId": "uuid",
  "type": "message.created",
  "timestamp": "2026-07-16T12:00:00Z",
  "payload": {}
}
```

Clients must ignore unknown event fields and resynchronize durable state through REST after reconnect. WebSocket delivery is not the durable source of truth.

Implemented server events are `message.created`, `message.read`, `chat.typing`, `presence.changed`, `call.ringing`, `call.accepted`, `call.offer`, `call.answer`, `call.ice_candidate`, `call.ended`, and `system.error`. Call offer/answer actors and conversation/call membership are authorized before fan-out. One-time tickets and event fan-out use Redis when `REDIS_URL` is configured; local delivery remains a deliberate test/degraded fallback.

Client-to-server commands contain only `type` and `payload`. The versioned schema permits `chat.typing`, `call.offer`, `call.answer`, and `call.ice_candidate`; server signalling events add the authenticated `fromUserId`. Runtime validation enforces the supported command/field inventory, UUIDs, primitive types, matching offer/answer description types, SDP/candidate bounds, and browser-nullable ICE fields. Malformed, unsupported, rate-limited, unauthorized, or invalid-state commands return a structured `system.error` event without closing an otherwise healthy socket. Unexpected failures use a generic message and are logged server-side without echoing frame content.

Compose and React map stable `system.error.payload.code` values to localized safe copy rather than displaying the server message. Conversation/call state errors trigger REST resynchronization, connection loss is surfaced during automatic reconnect, and the alert can be dismissed without disrupting the socket.

`GET /v1/calls/active` returns an optional active call so reconnecting clients can recover lifecycle state even when a transient event was missed. Call creation locks both participant rows in deterministic order before checking availability, preserving the single-active-call invariant across concurrent replicas.

## Compatibility rules

- Breaking HTTP or event changes require a new contract version.
- `clientMessageId` is the message-send idempotency key and is unique per sender.
- Database timestamps are canonical.
- Authentication and object-level authorization apply to all product routes and events.
- Payloads larger than the configured WebSocket limit are rejected.

## Errors

```json
{
  "error": {
    "code": "not_found",
    "message": "The requested resource does not exist",
    "details": {}
  }
}
```

Clients should branch on `code`, not on the human-readable message.

Because server JSON uses `explicitNulls = false` and does not encode default values, optional/default response fields may be absent on the wire. OpenAPI defaults document the decoder behavior for fields such as `accepted`, `emailVerified`, `deliveryState`, and empty error `details`.
