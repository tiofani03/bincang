---
title: Notifications
category: platform
status: active
last_updated: 2026-07-17
related:
  - "[[../Features/Chat and Call MVP]]"
  - "[[../Data/Database]]"
  - "[[../Performance/Observability]]"
tags:
  - push
  - notifications
  - mobile
---

# Notifications

## Implemented server boundary

Message and ringing-call commits enqueue privacy-minimized rows per registered device in `notification_outbox`; message bodies, SDP, ICE candidates, and credentials are excluded. When `PUSH_WEBHOOK_URL` is configured, a background worker leases rows with `FOR UPDATE SKIP LOCKED`, sends them to the gateway, retries failures with bounded exponential backoff, marks permanent failure after eight attempts, and scrubs the data payload after success.

The gateway request is JSON:

```json
{
  "deliveryId": "outbox-uuid",
  "token": "provider-device-token",
  "type": "MESSAGE",
  "data": {
    "conversationId": "uuid",
    "messageId": "uuid"
  }
}
```

`deliveryId` is the provider-gateway idempotency key. The gateway URL must use HTTPS except on localhost and may use `PUSH_WEBHOOK_BEARER_TOKEN`. The adapter behind that gateway owns FCM/APNs/Web Push authentication, invalid-token feedback, provider-specific collapse/priority/TTL fields, and bounce/reputation handling.

## Native client status

React can request browser notification permission and shows foreground message/call notifications. Compose now exposes an opt-in card using the same solid-surface visual system.

Android declares `POST_NOTIFICATIONS`, creates separate default/high-importance message and call channels, requests permission only after user action, and posts privacy-minimized local notifications when the activity is stopped but the process and realtime socket remain alive. iOS now requests local-notification authorization and schedules equivalent privacy-minimized notifications while the application is inactive. iOS also performs real microphone/camera authorization for calls rather than assuming permission.

Android opt-in rendering, the OS permission dialog, granted state, and channel creation were verified on the emulator. The final background-message smoke was inconclusive because the Android client entered `Tidak dapat terhubung ke server` before the peer event; investigate session/realtime reconnect before marking local background delivery complete.

## Provider and release gaps

Android/iOS still need provider SDK registration, token refresh upload through `PUT /v1/devices/current`, invalid-token cleanup, process-dead background delivery, full incoming-call UX, and physical-device testing. iOS call behavior may require APNs/PushKit/CallKit choices that must follow platform policy; these cannot be certified without signing identities, provider accounts, and physical devices. Local notifications are a process-alive enhancement, not a replacement for FCM/APNs.

Metrics expose aggregate success/failure counters only. Tokens and payloads must never be logged. Production alert thresholds and invalid-token cleanup must be defined with the selected gateway/provider.
