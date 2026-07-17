---
title: Project Overview
category: architecture
status: active
last_updated: 2026-07-16
related:
  - "[[Module Map]]"
  - "[[Documentation Workflow]]"
  - "[[Visual Design System]]"
  - "[[../Features/Chat and Call MVP]]"
tags:
  - architecture
  - overview
---

# Project Overview

## Purpose

Bincang is a multi-target direct-chat and one-to-one audio/video calling application for Android, iOS, desktop, and web. The maintained product boundary is documented in [[../Features/Chat and Call MVP]].

## Current Shape

The Ktor server provides a versioned JSON API, PostgreSQL migrations, bcrypt/JWT authentication with rotating refresh tokens, email verification/password reset delivery, account anonymization, retry-safe direct messaging, delivered/read state, Redis-backed ticket-authenticated WebSockets, call lifecycle/signalling authorization, temporary TURN credentials, rate limits, and metrics. Docker Compose starts PostgreSQL, Redis, coturn, and Mailpit. CI builds server/shared targets and the React client.

Compose and React now provide product auth/chat/call shells backed by the shared tokens, component hierarchy, state language, and responsive rules in [[Visual Design System]]. Shared client networking/controllers and platform secure-session boundaries are implemented. React has a browser WebRTC engine; native media engines, push/background behavior, and production release infrastructure are the current frontier.

## Design Intent and Trade-off

PostgreSQL is durable truth. REST performs durable commands and resynchronization; WebSocket distributes low-latency events; WebRTC carries browser media and will carry native media after target engines are selected. Shared Kotlin logic and Compose UI reduce native duplication, while React remains a native web presentation using the versioned HTTP/event contract. This broad platform scope makes contract tests and physical-device compatibility testing mandatory.

## Build and Test Entry Points

See `README.md`. Gradle owns Kotlin builds and server tests; npm owns the React workspace. Server tests use the same versioned SQL migrations against H2 PostgreSQL mode, while local runtime verification uses PostgreSQL 17.

## Known Limitations

Redis-backed fan-out, one-time realtime tickets, product shells, and platform secure-session boundaries are implemented. Browser WebRTC media is implemented. Native WebRTC engines, push-provider delivery/background UX, production SMTP credentials, coturn TLS/public-IP configuration, release infrastructure, and physical-device/network certification remain pending.
