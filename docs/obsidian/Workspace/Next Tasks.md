---
title: Next Tasks
category: workspace
status: active
last_updated: 2026-07-15
related:
  - "[[Current Sprint]]"
  - "[[Open Questions]]"
tags:
  - workspace
  - backlog
---

# Next Tasks

## Proposed

| Status | Priority | Description | Suggested Files | Dependencies | Notes |
| --- | --- | --- | --- | --- | --- |
| Proposed | High | Resolve MVP product decisions: identity method, supported desktop OS, E2EE scope, call/push expectations, and hosting budget. | `Workspace/Open Questions.md`, `Workspace/Pending Decisions.md` | Product owner | These choices determine data, security, and platform implementation. |
| Proposed | High | Create the Phase 0 foundation: versioned REST/WebSocket contract, local Docker Compose for PostgreSQL/Redis/coturn, migration baseline, and CI checks. | `server/`, root config, `docs/obsidian/API/` | Product decisions | Follow [[Features/Chat and Call MVP]]. |
| Proposed | High | Run a physical-device WebRTC compatibility proof of concept across Android, iOS, desktop, and web; choose the KMP WebRTC implementation only after it passes. | platform hosts, `app/sharedLogic/` | Phase 0 infrastructure | This is the primary technical risk. |
| Proposed | Medium | Implement Phase 1 identity, secure storage, and application shells after the contract and identity decision are approved. | clients, `server/` | Phase 0 | Keep auth/session policy in an ADR. |
| Proposed | Medium | Replace placeholder shared-module tests with behavior-based coverage as chat and call logic is introduced. | `app/sharedLogic/src/*Test`, `app/sharedUI/src/commonTest` | Feature implementation | Existing tests only assert basic arithmetic. |
| Proposed | Low | Add focused module notes as modules gain non-template responsibilities. | `docs/obsidian/Modules/` | Implementation | Avoid documenting scaffolding in excessive detail. |
