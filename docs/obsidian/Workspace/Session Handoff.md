---
title: Session Handoff
category: workspace
status: paused
last_updated: 2026-07-17
related:
  - "[[Current Sprint]]"
  - "[[Last Task]]"
  - "[[Next Tasks]]"
  - "[[../Features/Chat and Call MVP]]"
tags:
  - workspace
  - handoff
---

# Session Handoff

## Current State

Implementation is paused at the user's request. The repository contains a runnable local Chat and Call vertical slice across Ktor, React, Compose Desktop, and Android, plus compiling iOS shared/framework code. The overall MVP is not certified complete because physical-device/network, provider, desktop-media, iOS-toolchain, and hosted-release gates remain.

At the pause point PostgreSQL, Redis, coturn, Mailpit, Ktor on `8081`, React on `8080`, and the Android emulator were running locally. Treat these as session-local state and recheck them before continuing.

## Completed

### Foundation and contracts

- Docker Compose development stack for PostgreSQL, Redis, coturn, and Mailpit.
- Versioned SQL migrations, detailed OpenAPI 3.1 REST contract, bidirectional realtime JSON Schema, readiness/metrics endpoints, and CI gates.
- Strict inbound realtime validation with non-closing structured `system.error` responses.
- Redis-backed one-time realtime tickets, multi-instance fan-out, presence/typing state, and rate limits.

### Identity, security, and data

- Email/password registration, login/logout, rotating refresh tokens, refresh-family replay revocation, device sessions, email verification, password reset, and password-confirmed account anonymization.
- Android Keystore, iOS/macOS Keychain, Windows DPAPI, and Linux Secret Service session adapters; Windows/Linux adapters still need native-runner certification.
- HttpOnly/Secure/SameSite web refresh-cookie boundary and cookie-origin enforcement.
- PostgreSQL-backed direct conversations, cursor history, receipts, idempotent sends, retry-safe Compose pending outbox, and React IndexedDB cache/outbox.

### UI and cross-platform consistency

- Responsive Compose and React auth/chat/call flows with shared visual rules, solid neutral surfaces, limited/no decorative gradients, consistent colors, radii, spacing, empty states, and localized status/error copy.
- React desktop/mobile visual audit and Android emulator launch validation.
- Compose Desktop, Android, and iOS compilation coverage.

### Calling

- Server call lifecycle, participant locking, signalling authorization, active-call resynchronization, timeout worker, temporary TURN credentials, and explicit media-failure termination.
- Browser WebRTC capture/rendering, mute, camera toggle/switch, and ICE restart.
- Android/iOS `webrtc-kmp` 0.125.11 engine behind `CallEngine`: capture, peer connection, SDP/ICE, local/remote tracks, cleanup, mute, camera controls, Android audio focus/routes, iOS `AVAudioSession`, native video renderers, and runtime media permissions.
- iOS CocoaPods linkage pins `WebRTC-SDK` 125.6422.07 and the shared iOS framework links successfully.
- Live Android-emulator to React audio passed `RINGING -> CONNECTING -> ACTIVE -> ENDED`; mute and speaker/earpiece state toggled, PostgreSQL recorded `ENDED:HANGUP`, and Android produced no fatal runtime exception.
- Fixed two live signalling defects: shared clients now send exactly `{type,payload}`, and React ICE commands forward only schema-approved fields.

### Operations and release preparation

- SMTP outbox with Mailpit E2E, notification outbox with leased/retrying webhook dispatcher, aggregate metrics, rate limits, migration locking, backup/restore drill, and two-replica PostgreSQL/Redis load baseline.
- Hardened non-root/read-only server and web images plus production-like same-origin HTTPS/WSS edge smoke.
- Generated OpenAPI TypeScript consumer compatibility gate.

## Partially Implemented at Pause

- Compose now exposes a native notification opt-in card.
- Android declares `POST_NOTIFICATIONS`, creates message/call channels, requests permission at action time, and can post privacy-minimized local notifications while the activity is backgrounded but the process/socket remains alive.
- iOS now performs real microphone/camera authorization instead of assuming permission, requests local-notification authorization, and can schedule privacy-minimized local notifications while inactive.
- Android opt-in UI, OS permission dialog, granted state, channels, and cross-target compilation passed.
- The final Android background-message notification smoke did **not** complete: after returning from the permission flow the app displayed `Tidak dapat terhubung ke server`, so no realtime event reached the local notifier. Host API readiness and direct API login/list calls were still healthy. Diagnose the Android session/realtime reconnect before claiming native local notifications complete.
- Provider token registration and delivery while the process is dead are still absent; local notifications do not replace FCM/APNs/Web Push.

## Not Completed / External Gates

- Physical Android/iOS audio and bidirectional video, real camera/microphone behavior, background transitions, common NATs, network switching, and TURN UDP/TCP/TLS fallback.
- Final iOS app build/run. Installed Xcode 16.4 lacks symbols required by Kotlin 2.4/Compose 1.11; use Xcode 26.4.
- Desktop WebRTC engine and supported desktop OS decision. Desktop deliberately remains `UnsupportedCallEngine`.
- FCM/APNs/Web Push gateway/provider integration, token refresh upload, invalid-token cleanup, and process-dead incoming-call UX.
- Production SMTP provider, bounce/reputation handling, hosted secrets, trusted certificates, registry/signing/scanning, rollback/alerts, and release-store accounts.
- Windows/Linux secure-storage runtime certification.
- Approved retention/privacy policy, hosted encrypted backup/deletion audit, sustained staging/load/security testing, and public release validation.
- Product decisions listed in [[Open Questions]] and [[Pending Decisions]], especially desktop support, background incoming-call policy, hosting/region/TURN budget, and retention.

## Last Verified Commands and Runtime Evidence

- `./gradlew :app:androidApp:assembleDebug :app:desktopApp:compileKotlin :app:sharedLogic:jvmTest` — passed after notification/permission changes.
- `./gradlew :app:sharedUI:compileKotlinIosSimulatorArm64` — passed after real iOS permission and local-notification integration.
- `./gradlew :app:sharedUI:linkDebugFrameworkIosSimulatorArm64` — passed before the final notification change; rerun when resuming.
- `npm --prefix app/webApp run build` — passed after the React signalling fix.
- Ktor readiness returned database and Redis `ok`; React returned HTTP 200.
- Android notification opt-in rendered, the system permission dialog appeared, `POST_NOTIFICATIONS` became granted, and both notification channels existed.
- Android background notification delivery remains unproven for the reconnect reason above.

## Recommended Continuation

1. Reproduce and diagnose the Android `Tidak dapat terhubung ke server` state after notification permission/restart; prove a background realtime message and incoming call create OS notifications without exposing message content.
2. Add FCM/APNs provider adapters and token upload only after credentials/signing are available.
3. Upgrade to Xcode 26.4 and run the iOS workspace.
4. Execute the physical-device audio/video and restrictive-network/TURN matrix.
5. Decide desktop call support, then complete hosted release and policy gates.

## Important Files

- [[../Features/Chat and Call MVP]]
- [[../Architecture/Visual Design System]]
- [[../Platform/Notifications]]
- [[../Troubleshooting/Native WebRTC Signalling]]
- [[Next Tasks]]
- `app/sharedLogic/src/mobileMain/`
- `app/sharedUI/src/commonMain/kotlin/com/tiooooo/bincang/App.kt`
- `app/androidApp/src/main/kotlin/com/tiooooo/bincang/MainActivity.kt`
- `app/sharedUI/src/iosMain/kotlin/com/tiooooo/bincang/MainViewController.kt`
- `server/src/main/kotlin/com/tiooooo/bincang/`
