---
title: Task History
category: workspace
status: active
last_updated: 2026-07-17
related:
  - "[[Last Task]]"
tags:
  - workspace
  - history
---

# Task History

## 2026-07-17 — Pause implementation and consolidate MVP handoff

**Files changed:** Compose notification opt-in, Android notification permission/channels/lifecycle notifier, iOS media and notification authorization/scheduling, platform notification documentation, and workspace handoff/status documents.

**Notes:** Added locally testable native notification boundaries and replaced iOS's permissive call-permission default with real AVFoundation authorization. Android UI/system permission/channel checks and the Android/Desktop/iOS compilation matrix passed. The final process-alive background-message smoke remained inconclusive because Android showed `Tidak dapat terhubung ke server` while host API checks were healthy, so notification delivery is explicitly recorded as partial. At the user's request, further implementation was paused and the completed, remaining, external, and unverified state was consolidated in `Workspace/Session Handoff.md` before pushing to the main branch.

## 2026-07-17 — Implement and prove Android/iOS native media

**Files changed:** shared mobile call engine and call contract, Android/iOS audio and permission adapters, native video surfaces, iOS CocoaPods/Xcode integration, Compose call UI, React ICE signalling, shared regression tests, README, ADR/feature/troubleshooting notes, and workspace documentation.

**Notes:** Adopted `webrtc-kmp` 0.125.11 for Android/iOS behind `CallEngine`, pinned the matching iOS `WebRTC-SDK` 125.6422.07 pod, added capture/peer/ICE/SDP lifecycle, local and remote video tracks, audio focus/session and route handling, runtime permissions, renderer surfaces, camera controls, deterministic cleanup, and media-failure termination. A live Android-emulator↔React audio run exposed strict realtime-envelope and browser ICE field drift; both were fixed without weakening server validation. The rerun reached server `ACTIVE`, Android `Terhubung`, verified mute and speaker/earpiece state, persisted `ENDED:HANGUP`, cleared the web overlay, and produced no Android fatal exception. Android/desktop/iOS compilation, shared JVM tests, and React production build passed. Physical devices/networks, iOS app runtime under Xcode 26.4, push/background behavior, and desktop media remain.

## 2026-07-17 — Prove the same-origin HTTPS release stack

**Files changed:** release-edge Nginx template and test image, HTTPS/WSS smoke client and harness, npm scripts, CI workflow, README, deployment/feature/troubleshooting notes, and workspace documentation.

**Notes:** Added a production-like local edge that routes API/health/contracts and WebSocket upgrades to the server image while serving SPA routes from the web image. The cleanup-safe gate builds all three images, creates an ephemeral one-day self-signed certificate, and runs non-root/read-only containers with dropped capabilities, `no-new-privileges`, bounded tmpfs, and memory limits. It passed deep-link SPA HTML, HSTS/CSP, exact-origin CORS, Secure/HttpOnly/SameSite cookie issuance and refresh, authenticated WSS `system.error`, fatal-log checks, and independent cleanup checks for containers, images, network, PostgreSQL role/database, Redis DB 13, listener, and files. CI now executes this gate after both individual image smokes; trusted hosted TLS and release accounts remain external.

## 2026-07-17 — Build and smoke-test the hardened production web image

**Files changed:** React production API resolution, web Dockerfile/context policy, Nginx configuration, web-image smoke harness, npm scripts, CI workflow, README, deployment/feature notes, and workspace documentation.

**Notes:** Added a multi-stage image with digest-pinned Node 22.23.1 builder and Nginx 1.30.3 runtime. Production API/WebSocket URLs now default to the page origin. The image runs as `101:101` with a read-only root, no Linux capabilities, `no-new-privileges`, bounded noexec tmpfs, and a 128 MB limit. Smoke coverage proves health, root/deep-link SPA HTML, immutable hashed assets, missing-asset 404, CSP/security headers, and clean logs, with complete cleanup. React TypeScript/Vite build and the first full image smoke passed; CI now runs both production image gates.

## 2026-07-17 — Build and smoke-test the hardened production server image

**Files changed:** Docker build context policy, server Dockerfile, image-smoke harness, root npm scripts, CI workflow, README, deployment/troubleshooting/feature notes, and workspace documentation.

**Notes:** Added a multi-stage server image using digest-pinned Eclipse Temurin 21.0.11 JDK/JRE bases and numeric non-root UID/GID 10001. The smoke gate creates isolated PostgreSQL/Redis state and runs the production fail-fast profile with a read-only root, dropped capabilities, `no-new-privileges`, bounded temp storage, memory limit, and bearer-protected metrics. It verifies health/contracts/logs and cleans all resources. Initial validation found Jansi cannot load its extracted native library from a `noexec` tmpfs; explicit executable tmpfs fixed the real runtime warning while retaining `nosuid`, `nodev`, size bounds, and ephemeral lifetime. The final cached smoke passed and the gate now runs on Ubuntu CI.

## 2026-07-17 — Compile a generated OpenAPI TypeScript consumer in CI

**Files changed:** root npm manifest/lockfile, generated-client smoke consumer, web CI workflow, README, API/feature notes, and workspace documentation.

**Notes:** Pinned `openapi-typescript` 7.13.0 and added `npm run verify:openapi-client`. The gate validates the local YAML, generates types into ignored build output, and strict-compiles representative registration, direct-chat, message, realtime-ticket, and error consumers with unchecked-index protection. It now runs in the web CI job. A clean `npm ci`, generation/compilation, React production build, and high-severity dependency audit all passed with zero vulnerabilities.

## 2026-07-17 — Validate load and realtime across two server replicas

**Files changed:** local load harness, load client, README, performance/feature notes, and workspace documentation.

**Notes:** Reworked the isolated drill to start two real Java 21 fat-JAR processes concurrently against one temporary PostgreSQL database and Redis DB 15. REST traffic is round-robined, process-local message counters are aggregated and required to show writes on both replicas, and a dedicated ticket/socket/message probe proves Redis realtime delivery from replica 1 to replica 2. The gate passed 195 requests and 161 messages with zero errors, an 81/80 write split, p50 107.2 ms, p95 207.8 ms, and max 263.6 ms. Cleanup left no temporary database, Redis keys, listeners, or server-log errors.

## 2026-07-17 — Surface realtime failures consistently across clients

**Files changed:** shared realtime controller/tests, Compose app shell, React app/styles, visual/API/feature notes, and workspace documentation.

**Notes:** Added safe code-based Indonesian realtime error mapping, connection-loss feedback, dismissible alerts, and targeted REST resynchronization for missing conversation/call state. Shared JVM/JS tests, Compose JVM/Android/iOS compilation, Android debug assembly, and the React production build passed. Live Redis-injected `system.error` events were visually verified on desktop and `390×844`; dismiss semantics worked and browser logs contained no errors.

## 2026-07-17 — Enforce the realtime command contract safely

**Files changed:** realtime route validation/error handling, realtime JSON Schema, integration/contract tests, API/feature/security notes, and workspace documentation.

**Notes:** Replaced silent malformed/unknown-frame drops and socket-terminating domain errors with strict allowlisted validation plus structured `system.error` events. Validation covers UUIDs, primitive types, extra fields, SDP type/size, and browser-compatible ICE candidates. Tests prove malformed JSON, unknown commands, string-encoded booleans, mismatched SDP types, and authorized-service errors are reported while the same socket remains able to receive a newly committed message.

## 2026-07-17 — Add the versioned realtime frame contract

**Files changed:** realtime JSON Schema resource, server contract route, server contract tests, README, API/feature notes, and workspace documentation.

**Notes:** Added a draft 2020-12 JSON Schema covering every implemented client command and server WebSocket event, including typing, presence, durable message events, call lifecycle, SDP descriptions, ICE candidates, and server-added actor identity. The server now exposes it as `application/schema+json`; tests parse the resource, lock the event inventory/core definitions, resolve local references, and verify packaged HTTP delivery.

## 2026-07-17 — Complete the versioned REST contract and drift tests

**Files changed:** `server/src/main/resources/openapi/v1.yaml`, `OpenApiContractTest`, API/feature notes, and workspace documentation.

**Notes:** Expanded the OpenAPI 3.1 artifact from route descriptions to a full 24-path/26-operation contract with typed request/response/error schemas, parameters, bearer/cookie security, validation bounds, and domain enums. Added server tests that lock the path inventory, operation-ID uniqueness, Kotlin DTO mappings, public schemas, and resolution of every local component reference. Schema required/default behavior follows the server's actual omission of null and default-valued fields.

## 2026-07-17 — Add an isolated PostgreSQL/Redis load baseline

**Files changed:** `scripts/load-test.mjs`, `scripts/verify-local-load.sh`, root npm scripts, README, performance/deployment/feature notes, and workspace documentation.

**Notes:** Added a cleanup-safe load harness that discovers Java 21, builds and runs the real server fat JAR on port 8093, uses a unique PostgreSQL database plus Redis DB 15, exercises concurrent chat writes and idempotent retries, validates history and Prometheus counters, enforces a configurable p95 threshold, and removes all state. The first passing run completed 193 requests and 160 messages with zero errors, p50 115.7 ms, p95 194.1 ms, and max 268.9 ms. Cleanup was independently verified.

## 2026-07-16 — Audit and align React/Compose visual design

**Files changed:** React app structure/styles/bootstrap HTML, Compose theme and UI components, visual design architecture note, and workspace documentation.

**Notes:** Replaced the auth gradient with solid surfaces, introduced shared visual tokens and component contracts, aligned sidebar/header/message/call states, localized message delivery labels, improved semantic labels/focus/reduced-motion behavior, and removed legacy inline body centering that reduced the 390 px mobile root to about 293 px. React desktop/mobile and auth screens were visually audited; React build, Compose JVM tests, Android APK assembly, iOS simulator Kotlin compilation, and Compose Desktop launch passed.

## 2026-07-16 — Persist the Compose pending-message outbox securely across restart

**Files changed:** shared session-storage adapters, `SessionController`, `ChatController`, Android host injection, shared tests, and Obsidian feature/security/workspace notes.

**Notes:** Generalized platform-protected storage into named namespaces and added a bounded pending-message outbox. Compose now restores at most 20 pending messages after restart as explicit retryable failures, reuses the original `clientMessageId`, retries items outside the currently selected conversation, and removes protected records after acknowledgement/logout/account deletion. JVM/shared UI tests, JS browser tests, Android host tests, Android debug assembly, desktop DMG packaging, and iOS simulator Kotlin compilation passed. Full native media and production release exits remain externally blocked.

## 2026-07-16 — Complete account recovery, SMTP delivery, and account anonymization checkpoint

**Files changed:** server auth/email/config/migration/OpenAPI code, shared API/session/UI, React UI, Docker Compose, environment example, README, tests, and Obsidian API/data/security/workspace notes.

**Notes:** Added atomic email-verification issuance, enumeration-safe password reset, hashed single-use tokens, SMTP STARTTLS/auth support, leased email/push processing with retry/backoff and payload scrubbing, local Mailpit, password-confirmed anonymization, refresh-family replay revocation, cookie-origin protection, Windows DPAPI/Linux Secret Service adapters, a production fail-fast configuration profile with TURN TLS URLs, retry-safe Compose/browser message outboxes, IndexedDB web cache, server-enforced call timeouts, active-call resynchronization, concurrency-safe participant locking, browser media controls/ICE restart, and a passing local PostgreSQL restore drill. Outbox completion is conditional so account cancellation wins an in-flight delivery race. Full server/shared tests, React build, real PostgreSQL migration, live SMTP verification, live call-timeout verification, webhook contract tests, and package builds passed. The overall MVP remains active because native media, production providers, physical-device/network tests, release infrastructure, and policy inputs are unresolved.

## 2026-07-16 — Implement runnable backend MVP vertical slice

**Files changed:** server auth/chat/call/realtime/database packages, migrations, Docker Compose, OpenAPI, CI, README, and Obsidian architecture/API/data/security/workspace notes.

**Notes:** Added real PostgreSQL-backed auth/session rotation, retry-safe direct chat, delivered/read receipts, ticketed WebSockets, call lifecycle and signalling authorization, and short-lived TURN credentials. Tests and a PostgreSQL runtime smoke check passed. Client UI/media work remains active.

## 2026-07-15 — Document Chat and Call MVP implementation plan

**Files changed:** `docs/obsidian/Features/Chat and Call MVP.md`, `docs/obsidian/ADR/ADR-001 Realtime, WebRTC, and TURN Architecture.md`, project overview, and workspace notes.

**Notes:** Defined a proposed direct-chat and one-to-one WebRTC calling MVP for Android, iOS, desktop Compose, and React/Vite web. The plan uses Ktor REST, WebSocket signalling/events, PostgreSQL, Redis, and coturn. No application code changed; material product and dependency choices remain pending.

## 2026-07-15 — Bootstrap AI operating system

**Files changed:** `AGENTS.md`, `docs/obsidian/AI Operating System/`, architecture overview and module map, and workspace notes.

**Notes:** Added technology-agnostic contribution workflow, review and completion rules, reusable documentation templates, and a concise description of the existing project. No application behavior changed.

## 2026-07-15 — Initialize persistent agent workflow

**Files changed:** `AGENTS.md`, `docs/obsidian/Architecture/Documentation Workflow.md`, and workspace notes.

**Notes:** Established repository-local instructions and durable handoff state; no application behavior changed.
