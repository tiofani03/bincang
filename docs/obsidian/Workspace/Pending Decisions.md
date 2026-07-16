---
title: Pending Decisions
category: workspace
status: active
last_updated: 2026-07-15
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

**Status:** Proposed — approve before Phase 0 implementation.

## Authentication and session strategy

**Problem:** Identity method and token lifecycle affect data model, push-device registration, and security boundaries.

**Options:** Email/password, phone OTP, OAuth, or a staged combination.

**Recommendation:** Start email/password with short access tokens and rotating refresh tokens unless product requirements require phone-centric identity.

**Status:** Pending product decision.

## KMP WebRTC implementation

**Problem:** Native WebRTC support must work across Android, iOS, and the selected desktop OS targets.

**Options:** Adopt a maintained KMP wrapper after proof of concept, write target-native bridges behind `CallEngine`, or narrow supported targets.

**Recommendation:** Do not make a permanent dependency decision until a physical-device compatibility proof of concept passes.

**Status:** Pending Phase 0 proof of concept.
