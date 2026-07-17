---
title: Open Questions
category: workspace
status: active
last_updated: 2026-07-16
related:
  - "[[Next Tasks]]"
tags:
  - workspace
  - questions
---

# Open Questions

## MVP identity method

**Why it matters:** Email/password, phone OTP, and OAuth have different data, security, rate-limit, and delivery requirements.

**Current status:** Resolved for MVP — email/password per [[../ADR/ADR-002 Email and Rotating Token Sessions]].

## Supported desktop operating systems

**Why it matters:** The selected WebRTC implementation and release pipeline must be validated against each supported desktop target.

**Current status:** Open.

## End-to-end encryption expectation

**Why it matters:** WebRTC transport encryption does not make chat E2EE. Full E2EE requires a separate key lifecycle and multi-device design.

**Current status:** Open — excluded from the proposed MVP unless explicitly required.

## Incoming-call expectation when clients are backgrounded or closed

**Why it matters:** iOS, Android, web, and desktop have different push and background-execution capabilities.

**Current status:** Open.

## Hosting, data region, and TURN bandwidth budget

**Why it matters:** TURN-relayed media consumption can dominate operational cost and determines deployment choices.

**Current status:** Open.

## Account and message retention

**Why it matters:** Account deletion currently anonymizes identity while retaining message/call records for conversation integrity. Production needs an explicit retention duration, legal basis, user disclosure, and erasure/export escalation process.

**Current status:** Open — the technical anonymization workflow exists, but product/legal policy is not yet approved.

## Full native offline history cache

**Why it matters:** A full restart-readable native history cache contains substantially more message content than the bounded pending-message outbox and requires database encryption, key lifecycle, migration, and backup behavior.

**Current status:** Partially resolved — Compose now stores at most 20 pending messages in platform-protected storage and clears them on acknowledgement/logout/deletion; React uses an origin-scoped IndexedDB cache. Whether native clients need full offline history remains a product decision because online restart uses durable server resynchronization.
