---
title: Decision Records
category: ai-operations
status: active
last_updated: 2026-07-15
related:
  - "[[Templates/ADR Template]]"
  - "[[../Workspace/Pending Decisions]]"
tags:
  - ai
  - adr
  - architecture
---

# Decision Records

## Policy

Create an ADR in `docs/obsidian/ADR/` when a decision materially changes system structure, a cross-cutting convention, public compatibility, data handling, security posture, or a difficult-to-reverse dependency.

## When Not to Create One

Do not create ADRs for local implementation details with no material alternatives or lasting impact. Document those decisions in the relevant feature or module note instead.

## Lifecycle

Use `proposed`, `accepted`, `superseded`, or `rejected` status. Link a superseding ADR rather than rewriting history. Put unresolved choices in [[../Workspace/Pending Decisions]] until a decision is made.
