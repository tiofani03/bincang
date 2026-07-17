---
title: Current Sprint
category: workspace
status: paused
last_updated: 2026-07-17
related:
  - "[[Session Handoff]]"
  - "[[Next Tasks]]"
tags:
  - workspace
---

# Current Sprint

## Current Goal

Paused by user request after delivering the runnable local Chat and Call vertical slice. Resume by closing the remaining device/provider/desktop/hosted gates documented in [[Session Handoff]].

## Completed

- Accepted the realtime/WebRTC/TURN architecture and email/rotating-token session strategy.
- Added Docker Compose for PostgreSQL, Redis, coturn, and Mailpit plus environment defaults.
- Added versioned SQL migrations, OpenAPI contract, readiness endpoints, and CI.
- Implemented and tested backend auth/session, direct chat, receipts, realtime message delivery, call lifecycle, signalling authorization, and temporary TURN credentials.
- Verified server startup and auth against the real local PostgreSQL container.
- Built responsive Compose and React auth/direct-chat/call-lifecycle shells.
- Verified two browser clients through register, restore, persistent chat, realtime delivery, and call reject flows.
- Added Redis-backed one-time tickets and multi-instance fan-out, verified across servers on ports `8081` and `8082`.
- Added shared API/session/chat/realtime/call controllers, optimistic send state, Android Keystore storage, and device-session management.
- Added iOS/macOS Keychain storage, HttpOnly web refresh rotation, cursor pagination UI, typing UI, notification outbox, Redis/local rate limits, and aggregate Prometheus metrics.
- Added transactional email-verification/password-reset tokens, retryable SMTP delivery with token scrubbing, Compose/React recovery UI, and password-confirmed account anonymization.
- Added refresh-token replay family revocation, explicit web-cookie origin checks, Windows DPAPI/Linux Secret Service adapters, and a passing PostgreSQL backup/restore drill.
- Added a production fail-fast configuration profile, TURN TLS credential URLs, and cancellation-safe outbox completion semantics.
- Added retry-safe Compose message delivery, a per-user IndexedDB web cache/outbox, automatic reconnect retry, server-enforced ringing/connecting timeouts, and browser mute/camera/switch controls.
- Added a bounded Compose pending-message outbox that survives restart in platform-protected storage, preserves idempotency keys, and clears on acknowledgement/logout/deletion.
- Audited and aligned React/Compose presentation with shared color, spacing, shape, state-language, and responsive rules; removed the web gradient and legacy root constraint.
- Expanded the cleanup-safe PostgreSQL/Redis load drill to two real server replicas; the baseline passed 195 requests and 161 messages with zero errors and p95 207.8 ms, split durable writes 81/80, and proved realtime delivery from replica 1 to a socket on replica 2.
- Expanded OpenAPI 3.1 from a route index into the detailed 24-path/26-operation REST contract and added drift-prevention tests for paths, DTOs, operation IDs, schemas, and local references.
- Added a pinned OpenAPI-to-TypeScript generation and strict consumer-compilation gate to the web CI job, covering representative auth, chat, realtime, and structured-error shapes.
- Added and smoke-tested a pinned multi-stage production server image with non-root execution, read-only root, dropped capabilities, production fail-fast configuration, protected metrics, isolated PostgreSQL/Redis state, and CI coverage.
- Added and smoke-tested a pinned production React/Nginx image with non-root execution, read-only root, SPA routing, immutable asset caching, security headers, same-origin production API fallback, and CI coverage.
- Added and smoke-tested a production-like local HTTPS edge across the server/web images, proving exact-origin CORS, secure cookie rotation, WSS upgrades, SPA routing, security headers, fatal-log absence, full cleanup, and CI coverage.
- Added and served a versioned JSON Schema for all implemented inbound/outbound WebSocket frames, with tests for syntax, event inventory, definitions, references, and media type.
- Enforced the realtime command contract at runtime and added structured `system.error` responses so malformed, unsupported, rate-limited, unauthorized, and invalid-state frames do not silently disappear or unnecessarily terminate a healthy socket.
- Added matching Compose/React realtime alerts, safe error-code localization, dismiss actions, reconnect feedback, and targeted conversation/call resynchronization; visually verified desktop and `390×844` web layouts.
- Added the real Android/iOS `webrtc-kmp` media engine, target permission/audio-session adapters, native video renderers, local/remote tracks, camera controls, and iOS CocoaPods linkage. Fixed both client-command envelope drift and browser ICE over-posting; an Android-emulator↔web audio call reached `ACTIVE`, mute/earpiece controls changed state, hangup persisted, and no Android runtime crash occurred.

## In Progress

- Paused: Android/iOS local-notification integration is implemented through permission/channel/scheduling boundaries, but Android background realtime delivery still needs reconnect diagnosis and end-to-end proof.
- Paused: physical-device/network/native-desktop media matrix, provider push/background behavior, native desktop-vault validation, and hosted release proof.

## Remaining Work

- Validate the implemented Windows DPAPI/Linux Secret Service adapters on native runners.
- Connect the notification outbox to push providers and native background UX.
- Validate the implemented Android/iOS WebRTC engine on physical devices and decide the desktop engine/support promise. `webrtc-kmp` 0.125.11 now powers mobile, the matching iOS SDK is linked through CocoaPods, React uses browser WebRTC, and desktop still reports media unsupported.
- Complete sustained staging, security, real-network/device testing, and hosted release configuration; the isolated local two-replica concurrency, cross-replica realtime, and same-origin HTTPS/WSS topology baselines are complete.
- Select a production SMTP provider, approve account/message retention policy, and run production backup/deletion audits against the chosen hosting topology.
- Decide whether a full native offline history cache is a product requirement; pending-message restart safety is complete without persisting the whole history.
- Build iOS with the supported Xcode 26.4 toolchain; the installed Xcode 16.4 cannot link Kotlin 2.4/Compose 1.11 Apple artifacts.

## Next Milestone

Provision notification providers and the supported iOS toolchain, then run Android/iOS/browser plus restrictive-network/TURN compatibility and decide desktop support.
