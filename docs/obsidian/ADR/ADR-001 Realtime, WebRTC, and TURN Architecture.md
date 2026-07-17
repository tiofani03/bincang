---
title: ADR-001 Realtime, WebRTC, and TURN Architecture
category: adr
status: accepted
last_updated: 2026-07-17
related:
  - "[[../Features/Chat and Call MVP]]"
  - "[[../Workspace/Pending Decisions]]"
tags:
  - adr
  - realtime
  - websocket
  - webrtc
  - turn
---

# ADR-001 — Realtime, WebRTC, and TURN Architecture

**Status:** accepted

## Context

Bincang needs persistent chat and one-to-one audio/video calling across Compose Multiplatform clients and a React web client. The system requires durable message delivery, low-latency realtime events, and media connectivity across NATs/firewalls without embedding relay secrets in clients.

## Decision

- Use Ktor HTTPS REST as the durable command/query interface and PostgreSQL as the durable source of truth.
- Use authenticated Ktor WebSocket connections for realtime chat events, presence, typing, and WebRTC signalling.
- Use WebRTC for one-to-one audio/video media and coturn as STUN/TURN infrastructure.
- Issue short-lived TURN credentials from an authenticated backend endpoint.
- Use Redis for distributed WebSocket fan-out, ephemeral presence/typing, and rate limiting when backend instances scale.
- Keep the WebRTC SDK behind a shared `CallEngine` abstraction.
- Use `webrtc-kmp` 0.125.11 for Android/iOS, with the matching `WebRTC-SDK` 125.6422.07 CocoaPod linked by the iOS workspace; use native browser WebRTC in React.
- Keep desktop media explicitly unsupported until a desktop engine and supported OS list pass their own proof of concept. Do not leak the mobile wrapper into the shared UI or claim signalling-only desktop calls as media support.

## Alternatives Considered

| Alternative | Decision |
| --- | --- |
| REST polling only | Rejected: insufficient latency and wasteful for chat, presence, and signalling. |
| WebSocket for all writes with no REST fallback | Rejected: durable retries, idempotency, pagination, and client resync become harder to reason about. |
| TURN as the media/call protocol | Rejected: TURN is a relay service; WebRTC manages media negotiation, transport, codecs, and encryption. |
| Vendor-managed chat/call platform | Deferred: faster initial delivery but creates vendor coupling and diverges from the Ktor-first project direction. |
| Mesh group WebRTC | Deferred: unsuitable for scalable group calls; use an SFU if this becomes a product requirement. |

## Advantages and Disadvantages

Advantages:

- Separates durable product state from low-latency transient state.
- Provides interoperable browser/native media transport with direct-media efficiency and TURN fallback.
- Enables independently scalable API/WebSocket and TURN infrastructure.
- Keeps a WebRTC dependency replaceable at the application boundary.
- Shares negotiation and media lifecycle code across Android/iOS while retaining target-specific permissions, audio routing, and renderers.

Disadvantages:

- Requires operating PostgreSQL, Redis, and coturn.
- Needs robust reconnect, idempotency, authorization, and real-device network testing.
- Desktop requires a different engine or a narrowed support promise, and iOS requires CocoaPods plus a compatible Xcode toolchain.

## Consequences

- API and event schemas become versioned cross-client contracts.
- Clients must resynchronise durable data after socket reconnect.
- coturn must have public connectivity, opened relay port ranges, TLS configuration, bandwidth monitoring, and abuse controls.
- Message content and temporary media credentials must be omitted from logs and telemetry.
- Client WebSocket commands use only `{type, payload}`; the server event envelope with `eventId` and `timestamp` is never reused for outbound commands.
- Full E2EE messaging remains a separate decision and is not implied by WebRTC transport encryption.

## Future Considerations

- Add an SFU only when group calling, recording, or large-room reliability is explicitly required.
- Evaluate push/incoming-call flows separately for iOS CallKit/PushKit, Android foreground/call notifications, desktop, and web limitations.
- Revisit direct WebSocket message submission if metrics show the REST command path is a material UX bottleneck.

## Related Documents

- [[../Features/Chat and Call MVP]]
- [[../Workspace/Pending Decisions]]
