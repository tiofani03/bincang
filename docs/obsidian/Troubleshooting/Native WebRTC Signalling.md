---
title: Native WebRTC Signalling
category: troubleshooting
status: active
last_updated: 2026-07-17
related:
  - "[[../Features/Chat and Call MVP]]"
  - "[[../ADR/ADR-001 Realtime, WebRTC, and TURN Architecture]]"
tags:
  - troubleshooting
  - webrtc
  - realtime
  - android
  - web
---

# Native WebRTC Signalling

## Symptom

An Android caller can reach `CONNECTING`, but Compose displays `Aksi realtime tidak dapat diproses`, the peer never receives usable signalling, and the server leaves the call in `CONNECTING` until hangup or timeout. The socket itself remains connected because strict command errors are returned as `system.error`.

## Causes Found

1. The shared Ktor client serialized `RealtimeEvent` for outbound commands. That DTO is the server-event envelope and adds `eventId` plus `timestamp`, while client commands allow only `type` and `payload`.
2. React sent the complete result of `RTCIceCandidate.toJSON()`. Browsers may include diagnostic fields outside the versioned command schema.

## Correct Contract

Shared clients must send only:

```json
{"type":"call.offer","payload":{"callId":"uuid","description":{}}}
```

ICE candidates may contain only `candidate`, nullable `sdpMid`, nullable `sdpMLineIndex`, and nullable `usernameFragment`. Do not weaken `requireOnly` on the server to accommodate client DTO leakage; the allowlist protects the versioned boundary.

## Verification

1. Run shared JVM tests and the React production build.
2. Start PostgreSQL, Redis, coturn, Ktor, and React.
3. Install the Android debug APK, open a conversation with a web user, and start an audio call.
4. Accept in React and confirm Android reaches `Terhubung` and the latest database call reaches `ACTIVE`.
5. Toggle mute and the audio route, hang up, and confirm `ENDED:HANGUP` plus no `AndroidRuntime` fatal log.

The 2026-07-17 emulator↔web run passed this sequence. Repeat it on physical devices and restrictive networks before release certification.
