---
title: Module Map
category: architecture
status: active
last_updated: 2026-07-15
related:
  - "[[Project Overview]]"
tags:
  - architecture
  - modules
---

# Module Map

## Dependency Flow

```mermaid
flowchart LR
  Core[core] --> Logic[app/sharedLogic]
  Core --> Server[server]
  Logic --> UI[app/sharedUI]
  UI --> Android[app/androidApp]
  UI --> Desktop[app/desktopApp]
  UI --> iOS[app/iosApp]
  Logic --> Web[app/webApp]
```

## Responsibilities

| Area | Responsibility | Current limitation |
| --- | --- | --- |
| `core` | Common utility code. | Only a greeting helper exists. |
| `app/sharedLogic` | Shared platform abstraction and JavaScript-exported greeting. | No product domain logic. |
| `app/sharedUI` | Shared Compose presentation. | Single starter interaction. |
| Native clients | Host the shared UI on their target platform. | Thin entry points only. |
| `app/webApp` | React web UI consuming shared JavaScript logic. | Separate starter presentation. |
| `server` | Ktor server and root HTTP route. | No product API or persistence. |

## Future Scalability

As responsibilities become non-trivial, create module notes from [[../AI Operating System/Templates/Module Template]] and keep this map focused on cross-module boundaries.
