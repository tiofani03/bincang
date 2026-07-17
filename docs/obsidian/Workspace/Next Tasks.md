---
title: Next Tasks
category: workspace
status: active
last_updated: 2026-07-17
related:
  - "[[Current Sprint]]"
  - "[[Open Questions]]"
tags:
  - workspace
  - backlog
---

# Next Tasks

| Status | Priority | Description | Suggested Files | Dependencies | Notes |
| --- | --- | --- | --- | --- | --- |
| Completed | High | Audit and align React/Compose visual design across desktop and mobile. | `app/webApp/`, `app/sharedUI/`, `Architecture/Visual Design System.md` | Running local web app | Shared tokens, solid surfaces, responsive navigation, localized states, and full-width mobile root are implemented and validated. |
| Blocked by environment | High | Validate Windows DPAPI and Linux Secret Service session adapters on native runners. | `app/sharedLogic/` | Windows/Linux runners | Implemented; Linux without Secret Service fails safe to memory-only storage instead of Preferences. |
| Blocked by environment | High | Complete the physical-device/network WebRTC matrix and select a desktop engine or narrow desktop call support. | platform hosts, `app/sharedLogic/`, `app/sharedUI/` | Devices, Xcode 26.4, desktop decision | Android/iOS `webrtc-kmp` 0.125.11, iOS CocoaPods linkage, native renderers/audio routes, and Android-emulator↔web audio are implemented. Physical video, iOS app runtime, TURN/restrictive-network cases, background behavior, and desktop media remain. |
| Completed | High | Replace process-local realtime tickets/fan-out with Redis-backed distributed coordination. | `server/realtime/` | Redis | Verified with two live server processes and two browser clients. |
| Completed | High | Add email verification and password reset with retryable SMTP delivery. | `server/auth/`, `server/email/` | Local Mailpit | Single-use tokens, enumeration-safe reset, retry/backoff, token scrubbing, Compose/React entry points, and runtime SMTP verification are complete. |
| Blocked by external input | Medium | Connect the implemented webhook dispatcher to FCM/APNs/Web Push and complete process-dead incoming-call behavior. | platform hosts, provider gateway | Provider credentials, signing, devices | Leasing/retry/scrubbing worker, identifier-only payloads, foreground web notifications, Compose opt-in UI, Android channels, and iOS local scheduling exist. Provider token registration/delivery and process-dead behavior remain. |
| Blocked by external input | Medium | Complete hosted deployment, retention/privacy, signing, and load/network drills. | `docs/obsidian/`, CI | Hosting, policy, and release accounts | Pinned hardened server/web images, same-origin local HTTPS/WSS stack smoke, deployment runbook/fail-fast profile, TURN TLS URLs, local restore drill, anonymization, metrics, rate limits, and local two-replica load are implemented. Trusted hosted TLS, managed secrets, registry publishing/signing/scanning, rollback, and alert proof remain external. |
| Proposed | Medium | Configure production SMTP delivery, bounce/reputation handling, and alerting. | `server/email/`, deployment | SMTP provider credentials | STARTTLS/auth dispatcher and local Mailpit E2E are complete. |
| Completed | Medium | Add PostgreSQL advisory locking around startup migrations. | `server/database/` | Multiple replicas | Uses a transaction-scoped PostgreSQL advisory lock; H2 tests skip the dialect-specific statement. |
| In progress | Medium | Expand contract, UI, E2E, security, sustained staging, and real-network tests. | all modules | Feature slices and staging | Detailed REST/realtime contracts, server drift tests, generated TypeScript consumer compatibility, inbound frame enforcement, non-closing structured socket errors, and the local HTTPS edge flow are complete. The isolated two-replica PostgreSQL/Redis drill covers load distribution, aggregate metrics, cross-replica realtime, idempotency, history, thresholds, and cleanup; sustained staging and real-network proof remain. |
| Completed | Medium | Add a restart-persistent protected Compose pending-message outbox. | `app/sharedLogic/`, platform hosts | Existing platform vaults | Bounded to 20 items, preserves idempotency keys, restores as retryable failures, and clears on acknowledgement/logout/deletion. |
| Completed | High | Align client WebSocket command and browser ICE payloads with the strict realtime schema. | `app/sharedLogic/`, `app/webApp/`, realtime schema | Live Android↔web call | Shared clients now send only `{type,payload}` and React forwards only the allowed ICE fields; regression coverage locks the client envelope. |
| Paused | High | Diagnose Android realtime/session reconnect and finish the native background-notification smoke. | `app/androidApp/`, `app/sharedUI/`, `app/sharedLogic/` | Local Ktor and Android emulator | Permission opt-in, channels, granted state, and notifier callbacks compile and render. The final background message test saw `Tidak dapat terhubung ke server`, while host API readiness/direct calls remained healthy; no notification delivery claim is made yet. |
| Proposed | Low | Decide whether native clients need a full restart-readable offline history cache. | `app/sharedLogic/`, platform hosts | Product requirement and storage threat model | Durable server resync already restores history online; use an encrypted database/key-lifecycle design if offline history becomes required. |
| Proposed | Low | Decide desktop OS support, E2EE roadmap, region, and TURN budget. | `Workspace/Open Questions.md` | Product owner | These affect release validation and operations. |
| Blocked by environment | High | Link and run the iOS application. | Xcode, `app/iosApp/` | Xcode 26.4 | CocoaPods resolves `WebRTC-SDK` and the KMP iOS framework compiles/links independently. The final workspace app link still fails because installed Xcode 16.4 lacks Apple symbols required by Kotlin 2.4/Compose 1.11. |
