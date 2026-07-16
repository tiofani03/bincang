---
title: Open Questions
category: workspace
status: active
last_updated: 2026-07-15
related:
  - "[[Next Tasks]]"
tags:
  - workspace
  - questions
---

# Open Questions

## MVP identity method

**Why it matters:** Email/password, phone OTP, and OAuth have different data, security, rate-limit, and delivery requirements.

**Current status:** Open.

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
