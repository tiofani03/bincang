---
title: Project Overview
category: architecture
status: active
last_updated: 2026-07-15
related:
  - "[[Module Map]]"
  - "[[Documentation Workflow]]"
tags:
  - architecture
  - overview
---

# Project Overview

## Purpose

Bincang is a multi-target application foundation for cross-platform direct chat and one-to-one audio/video calling. The product plan is documented in [[../Features/Chat and Call MVP]]. Current source code remains starter scaffolding; no product workflow is implemented yet.

## Current Shape

The Gradle build contains shared core, shared logic, shared UI, Android, desktop, iOS, and server modules. The web client is a separate Node-based workspace that consumes the JavaScript artifact built from shared logic. The server provides a minimal Ktor HTTP route.

## Design Intent and Trade-off

Shared logic reduces duplicated platform behavior; shared Compose UI extends that reuse to native client surfaces. The web client uses its native React toolchain while reusing Kotlin/JS logic. This provides broad target coverage but adds build and test surfaces. The project currently favors scaffolding and demonstration over product completeness.

## Build and Test Entry Points

See `README.md` for the maintained commands. Gradle is the primary build system; the web workspace uses npm. Existing test coverage includes the server route plus placeholder shared-module tests.

## Known Limitations

There is no implemented domain model, persistence, authentication, realtime transport, call stack, deployment configuration, or CI configuration. The proposed target architecture adds PostgreSQL, Redis, coturn, and a versioned API/event contract; adoption remains pending implementation and the decisions in [[../Workspace/Pending Decisions]].

## Related Documents

- [[Module Map]]
- [[../Features/Chat and Call MVP]]
- [[../Workspace/Open Questions]]
- [[../Workspace/Next Tasks]]
