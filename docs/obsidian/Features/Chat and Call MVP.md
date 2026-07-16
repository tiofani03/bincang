---
title: Chat and Call MVP Implementation Plan
category: feature
status: proposed
last_updated: 2026-07-15
related:
  - "[[../Architecture/Project Overview]]"
  - "[[../ADR/ADR-001 Realtime, WebRTC, and TURN Architecture]]"
  - "[[../Workspace/Pending Decisions]]"
  - "[[../Workspace/Next Tasks]]"
tags:
  - chat
  - realtime
  - webrtc
  - kmp
  - react
---

# Chat and Call MVP Implementation Plan

## Purpose and Value

Bincang will provide private, cross-platform conversation: persistent direct text chat and one-to-one audio/video calling. Native Android, iOS, and desktop clients use Kotlin Multiplatform and Compose Multiplatform; the web client uses React with Vite. The plan deliberately validates the highest-risk interoperability path before substantial call UI is built.

## Product Boundary

### Included in MVP

| Capability | Scope |
| --- | --- |
| Identity | Registration, login, logout, refresh session, device session management. |
| Chat | Direct 1:1 conversations, persistent text messages, retry-safe delivery, delivered/read state, message history. |
| Realtime | New-message delivery, typing indicator, multi-device presence, reconnect and resynchronisation. |
| Calling | One-to-one incoming/outgoing audio and video calls, accept/reject/cancel/end, mute, camera enable/disable, camera switch, audio-route handling. |
| Notifications | Push notifications for messages and incoming mobile calls; desktop and web notifications within platform constraints. |
| Platforms | Android, iOS, desktop Compose, and React/Vite web. |

### Explicitly Deferred

- Group chat and multi-party calls.
- Attachments, voice notes, message edit/delete, reactions, search, and message forwarding.
- Recording, screen sharing, moderation, and call transfer.
- Full end-to-end encrypted messaging and cross-device key management.

Multi-party calling is deferred because a mesh WebRTC topology grows media uploads per participant and requires an SFU for a production-quality implementation.

## Design and Flow

```mermaid
flowchart TB
  Native["Android / iOS / Desktop\nCompose Multiplatform"] --> API
  Web["React + Vite"] --> API
  Native <-->|"WSS: chat, presence, signalling"| Gateway
  Web <-->|"WSS: chat, presence, signalling"| Gateway
  API["Ktor REST API"] --> DB[(PostgreSQL)]
  Gateway["Ktor WebSocket gateway"] --> DB
  API --> Redis[(Redis)]
  Gateway --> Redis
  Native <-->|"WebRTC media"| Web
  Native --> Turn["coturn\nSTUN / TURN"]
  Web --> Turn
```

REST remains the durable command/query path. WebSocket distributes transient and realtime events. WebRTC carries voice/video media. TURN is not the call protocol: it relays WebRTC media only when a direct peer connection cannot be established.

### Direct-message flow

1. The client creates or finds a direct conversation through REST.
2. The client sends a message with a per-sender `clientMessageId` idempotency key.
3. The server commits the message to PostgreSQL before publishing `message.created` over WebSocket.
4. Connected recipient devices receive the event; disconnected devices receive a push notification where supported.
5. A reconnecting client fetches missed history with a cursor rather than trusting socket replay alone.

### One-to-one call flow

1. Caller creates a `RINGING` call through REST; backend validates availability and notifies the callee through WebSocket/push.
2. Callee accepts or rejects. On accept, both clients retrieve short-lived ICE credentials.
3. Caller sends the SDP offer through authenticated WebSocket signalling; callee returns the SDP answer.
4. Both sides exchange ICE candidates. Candidate handling queues candidates received before the remote SDP is installed.
5. WebRTC connects media peer-to-peer where possible, or through TURN when ICE selects a relay candidate.
6. Either client ends the call; backend persists the terminal call state and broadcasts `call.ended`.

The client state machine is `IDLE → OUTGOING_RINGING|INCOMING_RINGING → CONNECTING → ACTIVE → RECONNECTING|ENDED|FAILED`.

## Components and Dependencies

| Component | Responsibility | Key constraints |
| --- | --- | --- |
| `core` | Domain models, use cases, validation, error types, time abstractions. | No HTTP, UI, or platform WebRTC dependency. |
| `app/sharedLogic` | Repositories, local cache abstractions, REST/WebSocket clients, feature state holders, platform capability interfaces. | Must expose stable contracts to shared UI. |
| `app/sharedUI` | Compose design system, navigation, chat and call screen states. | No direct Ktor/WebRTC SDK calls. |
| Native hosts | Permissions, secure storage, notifications, audio session/focus, native media renderers. | iOS lifecycle and Android foreground/background restrictions require target-specific handling. |
| `app/webApp` | React/Vite routes, UI, IndexedDB cache, browser WebSocket/WebRTC integration. | Web remains a native web client; do not force Compose UI sharing. |
| `server` | Ktor REST API, auth, WebSocket gateway, signalling authorisation, notification dispatch, TURN credential endpoint. | Stateless instances require distributed socket/event coordination. |
| PostgreSQL | Durable product data. | Use migration tooling and cursor pagination. |
| Redis | Presence, typing TTL, rate limits, distributed event fan-out. | Must not become the source of truth for messages/calls. |
| coturn | STUN/TURN connectivity relay. | Public IP, port range, TLS, quota, and short-lived credentials are required. |

Introduce a platform-neutral `CallEngine` in shared logic. Each target owns its WebRTC implementation; this prevents a third-party WebRTC wrapper from leaking into feature and UI code. Validate a candidate KMP WebRTC library with a real Android↔iOS↔desktop↔web proof of concept before committing to it.

## Data and Public Interfaces

### Durable data

| Entity | Required fields |
| --- | --- |
| `users` | id, identity, password/provider credential, display name, avatar URL, timestamps |
| `devices` | id, user id, platform, push token, last active time |
| `conversations` | id, type (`DIRECT`), created time, last-message time |
| `conversation_members` | conversation id, user id, joined time, last-read message id |
| `messages` | id, conversation id, sender id, `client_message_id`, body, kind, sent time, edited/deleted time |
| `message_receipts` | message id, user id, delivered/read time |
| `calls` | id, conversation id, caller/callee, mode, state, started/answered/ended times, end reason |
| `refresh_tokens` | id, user id, token hash, expiry, revocation time |

`client_message_id` must be unique in its sender scope. The database server time is canonical; clients may display an optimistic local state until acknowledgement.

### REST surface, first iteration

```text
POST /v1/auth/register              POST /v1/auth/login
POST /v1/auth/refresh               POST /v1/auth/logout
GET  /v1/me                         PATCH /v1/me
GET  /v1/conversations              POST /v1/conversations/direct
GET  /v1/conversations/{id}/messages?cursor=&limit=
POST /v1/conversations/{id}/messages
POST /v1/conversations/{id}/read
POST /v1/devices                    DELETE /v1/devices/{id}
POST /v1/calls                      POST /v1/calls/{id}/accept
POST /v1/calls/{id}/reject          POST /v1/calls/{id}/end
GET  /v1/turn-credentials
```

The API and realtime event schema must be versioned and maintained as the shared contract. REST uses HTTPS, and all errors use one structured error envelope.

### WebSocket contract

```json
{
  "eventId": "uuid",
  "type": "call.offer",
  "timestamp": "2026-07-15T10:00:00Z",
  "payload": {}
}
```

Minimum events: `message.created`, `message.receipt`, `message.read`, `presence.changed`, `chat.typing`, `call.ringing`, `call.offer`, `call.answer`, `call.ice_candidate`, `call.ended`, and `system.error`.

All events require authentication, authorization against the conversation/call membership, bounded payload size, schema validation, heartbeat, acknowledgement when applicable, and exponential-backoff reconnect with jitter.

### TURN credential response

The backend returns short-lived STUN/TURN URLs and credentials. The static TURN secret is server-only. Configure UDP first, with TCP and TLS fallback (`turns`) for restrictive networks.

## Delivery Plan

### Phase 0 — Product and technical foundation

- Write acceptance criteria, API/event schemas, and ADRs for realtime and session policy.
- Add Docker Compose for local PostgreSQL, Redis, and coturn.
- Establish database migrations, environment configuration, secret handling, formatting/linting, and CI baseline.
- Build the cross-platform WebRTC proof of concept before committing call UI.

Exit: every contributor can run the local service stack and the chosen WebRTC implementation completes the target compatibility matrix.

### Phase 1 — Identity and application shell

- Implement account/session/device persistence and refresh-token rotation.
- Add secure storage per platform, Compose/React app shell, navigation, auth guards, and consistent error states.

Exit: a user can sign in, restore a session, and sign out from every supported client.

### Phase 2 — Persistent direct chat

- Implement direct conversations, message history cursor pagination, retry-safe sending, optimistic UI, and local cache/offline queue.
- Add delivered/read state and authorization tests.

Exit: messages survive restart and reconnect, are not duplicated on retry, and are visible only to members.

### Phase 3 — Realtime and notifications

- Add authenticated WebSocket, socket lifecycle, Redis fan-out, presence, typing, resync, and message push notifications.

Exit: new messages update other clients without refresh and reconnect never loses durable messages.

### Phase 4 — One-to-one audio call

- Add call record/state machine, signalling, coturn credential service, permission/audio-session handling, incoming-call UX, and mobile push.
- Implement mute, accept/reject/cancel/end, timeout, availability, and ICE restart/recovery strategy.

Exit: each native/web pairing can reliably complete audio calls across common NAT and TURN fallback paths.

### Phase 5 — One-to-one video call

- Add camera capture/rendering, local preview, remote video, camera switch, camera enable/disable, and lifecycle handling.

Exit: bidirectional video works across the supported device/network matrix; audio-only fallback remains usable.

### Phase 6 — Production readiness

- Add observability, rate limits, abuse controls, load/network testing, release signing, backup/restore validation, privacy/deletion workflows, and deployment runbooks.

Exit: staging passes a real-device/network matrix and production diagnostics do not expose message content, tokens, SDP, or ICE credentials.

## Security and Operational Requirements

- TLS for HTTPS/WSS and TURN TLS fallback; no secrets in clients or logs.
- Password hashing with Argon2id or bcrypt; short access tokens; rotating and revocable refresh tokens.
- Object-level authorization for every message, conversation, call, and signalling event.
- Server-issued temporary TURN credentials, rate limits, payload limits, and abuse quotas.
- PostgreSQL is durable truth; Redis only stores ephemeral/distributed state.
- Encrypt backups and document data retention/deletion policy before release.
- WebRTC media uses DTLS-SRTP transport encryption, but chat is not E2EE in this MVP. Full E2EE requires a separate key-management design.
- Capture structured metrics: active sockets, reconnect rate, message delivery latency, call setup/success/failure, selected relay rate, and TURN bandwidth.

## Test Strategy

| Layer | Required coverage |
| --- | --- |
| Domain/shared logic | Use cases, message idempotency, call state transitions, reconnect reducer. |
| Server | Auth/authz, REST, database migration/repository integration, WebSocket event validation. |
| Contract | API and event schema compatibility between server and all clients. |
| UI | Compose and React states for loading, retry, incoming call, permissions, and error states. |
| End-to-end | Login, chat, receipt, reconnect, call accept/reject/end. |
| WebRTC | Real device tests on Wi-Fi, cellular, restrictive firewall, TURN UDP, TURN TCP, TURN TLS, and network switching mid-call. |
| Performance/security | Concurrent sockets, message throughput, rate limits, credential expiry, and dependency/secret scanning. |

## Edge Cases and Limitations

- A user may be online on several devices; presence is aggregated, while a direct call needs an explicit ringing/acceptance policy.
- Simulators do not replace physical-device audio/video and NAT tests.
- iOS, Android, browsers, and desktop platforms differ substantially for background execution and incoming calls; the UX must disclose these limits.
- ICE candidates can arrive before remote SDP; client implementations must queue them.
- A network change during a call can require ICE restart and may still fail on some platforms.
- Group calls require a separate SFU architecture and are not a safe incremental extension of this MVP.

## Related Documents

- [[../Architecture/Project Overview]]
- [[../ADR/ADR-001 Realtime, WebRTC, and TURN Architecture]]
- [[../Workspace/Open Questions]]
- [[../Workspace/Pending Decisions]]
- [[../Workspace/Next Tasks]]
