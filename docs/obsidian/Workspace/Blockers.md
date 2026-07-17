---
title: Blockers
category: workspace
status: blocked
last_updated: 2026-07-17
related:
  - "[[Open Questions]]"
tags:
  - workspace
  - blockers
---

# Blockers

The repository remains implementable, but three MVP exit gates are blocked by the current environment:

- Installed Xcode is 16.4, while the Kotlin 2.4 toolchain used by this checkout officially requires Xcode 26.4. Kotlin compilation succeeds, but the iOS framework cannot link against Apple symbols absent from Xcode 16.4.
- No physical Android/iOS devices are attached. Android emulator↔web audio, permission, mute, audio-route state, and hangup now pass, but real microphones/cameras, iOS runtime, background behavior, NAT switching, and TURN fallback cannot be truthfully certified without the real-device/network matrix.
- No Windows/Linux runner is available, so the implemented DPAPI/Secret Service adapters cannot be runtime-certified on their native operating systems.

Production push/SMTP credentials, signing identities, hosting topology, trusted certificates, backup destination, approved retention policy, and release stores are also not present. Local SMTP delivery, the isolated two-replica PostgreSQL/Redis load, cross-replica realtime, hardened production server/web image smokes, and the same-origin HTTPS/WSS edge smoke now pass; sustained staging/provider/network/hosted-release proof still requires these external inputs. They do not prevent local server/web/Android/desktop development.
