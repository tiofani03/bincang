---
title: Pending Decisions
category: workspace
status: active
last_updated: 2026-07-17
related:
  - "[[Open Questions]]"
tags:
  - workspace
  - decisions
---

# Pending Decisions

## ADR-001 — Realtime, WebRTC, and TURN architecture

**Problem:** Chat, realtime events, WebRTC signalling, and media relay require durable and transient communication paths with safe credential handling.

**Recommendation:** Adopt the proposed REST + WebSocket + WebRTC + coturn architecture described in [[../ADR/ADR-001 Realtime, WebRTC, and TURN Architecture]].

**Status:** Accepted and implemented for the backend foundation.

## Authentication and session strategy

**Problem:** Identity method and token lifecycle affect data model, push-device registration, and security boundaries.

**Options:** Email/password, phone OTP, OAuth, or a staged combination.

**Recommendation:** Start email/password with short access tokens and rotating refresh tokens unless product requirements require phone-centric identity.

**Status:** Accepted — email/password with rotating refresh tokens; see [[../ADR/ADR-002 Email and Rotating Token Sessions]].

## KMP WebRTC implementation

**Problem:** Native WebRTC support must work across Android, iOS, and the selected desktop OS targets.

**Options:** Adopt a maintained KMP wrapper after proof of concept, write target-native bridges behind `CallEngine`, or narrow supported targets.

**Recommendation:** Use the wrapper only behind `CallEngine` for its supported mobile targets, then retain a separate desktop decision and require the physical-device/network matrix before certifying release compatibility.

**Status:** Partially resolved. `webrtc-kmp` 0.125.11 is adopted for Android/iOS behind `CallEngine`; iOS pins the matching `WebRTC-SDK` 125.6422.07 CocoaPod, React retains browser WebRTC, and desktop remains `UnsupportedCallEngine`. Android-emulator↔web audio reached `ACTIVE`. Physical Android/iOS, iOS app runtime, restrictive networks/TURN, and the supported desktop OS/engine remain pending.

## Full native offline history storage

**Problem:** The bounded Compose pending-message outbox is now restart-persistent in platform-protected storage, but a full offline history cache would retain substantially more message content on Android, iOS, and desktop.

**Recommendation:** Keep server resynchronization as the default. If product requirements add restart-readable offline history, select an encrypted database/key-lifecycle design per supported OS; do not use unencrypted preferences as an expedient fallback.

**Status:** Pending product requirement, storage threat model, and supported-desktop decision. The smaller delivery-outbox requirement is resolved.
