---
title: Module Map
category: architecture
status: active
last_updated: 2026-07-17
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
  Web[app/webApp] --> Server
  Logic --> Server[server]
  Server --> PostgreSQL[(PostgreSQL)]
  Server --> Redis[(Redis)]
```

## Responsibilities

| Area | Responsibility | Current limitation |
| --- | --- | --- |
| `core` | Dependency-light common domain utilities. | Domain ownership is still small and should grow only when multiple consumers need it. |
| `app/sharedLogic` | Typed Ktor API, rotating session controller, platform vault adapters, bounded restart-persistent pending-message outbox, chat/realtime/call state, and `CallEngine` boundary. A shared mobile engine uses `webrtc-kmp` for Android/iOS. | Full offline history is server-resynced rather than cached locally; Windows/Linux vaults need native-runner validation and desktop media remains unsupported. |
| `app/sharedUI` | Responsive Compose auth, conversation, message, realtime, and call presentation using the shared Bincang visual tokens, with Android/iOS native video surfaces. | Physical-device video/lifecycle validation and desktop video rendering remain. |
| Native clients | Host shared UI and supply platform facilities. Android uses Keystore, runtime media permissions, `AudioManager`, and a `SurfaceViewRenderer`; iOS/macOS use Keychain, while iOS uses `AVAudioSession`, `RTCMTLVideoView`, and a CocoaPods-linked WebRTC SDK. Windows uses DPAPI and Linux uses Secret Service when available. | Push/background integration, physical-device WebRTC, desktop media, and Windows/Linux vault runtime validation remain. |
| `app/webApp` | Independent React/Vite client with the shared Bincang visual language, REST, IndexedDB cache/outbox, reconnecting WebSocket, in-memory access tokens, HttpOnly refresh cookie, and browser WebRTC controls. | Android-emulator interoperability is proven; browser/device and restrictive-network coverage remains. |
| `server` | Ktor API, PostgreSQL persistence, Redis coordination, auth/recovery/device sessions, SMTP email outbox, direct chat, realtime gateway, rate limits/metrics, and call signalling/state. | Push delivery providers and production operations remain. |

## Future Scalability

As responsibilities become non-trivial, create module notes from [[../AI Operating System/Templates/Module Template]] and keep this map focused on cross-module boundaries.
