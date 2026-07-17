---
title: Authentication
category: security
status: active
last_updated: 2026-07-17
related:
  - "[[../ADR/ADR-002 Email and Rotating Token Sessions]]"
  - "[[../API/API Contract]]"
tags:
  - auth
  - sessions
  - security
---

# Authentication

## Current behavior

Registration normalizes email addresses, validates input, hashes passwords with bcrypt, creates a device record, and returns an access/refresh session. Login uses one stable error for unknown users and invalid passwords. JWT access tokens contain the user and device identity and are validated for signature, issuer, audience, type, and expiry.

Refresh tokens are random opaque values. Only a SHA-256 digest is persisted. Refresh rotates the token inside a database transaction and revokes the prior record. Reuse of a token that was already replaced is treated as a possible credential theft event and revokes every refresh token for that user. Logout revokes the submitted refresh token when it belongs to the authenticated user.

Registration also creates a single-use email-verification token and email-outbox item in the same database transaction as the account. Verification tokens expire after 24 hours; issuing another token consumes earlier unused tokens. Password-reset requests always return the same accepted response, whether or not the email exists, and reset tokens expire after 30 minutes. A successful reset revokes every refresh session for the account. Only token hashes are stored in `account_tokens`; the delivery token exists temporarily in `email_outbox.payload_json` and is scrubbed immediately after successful SMTP delivery.

Authenticated users can list their device sessions, update the current device push token, and delete one of their own devices. Deletion revokes all refresh tokens attached to that device. A missing device foreign key is treated as an invalid refresh session rather than an internal error.

Account deletion requires the current password. It revokes refresh tokens, removes devices, consumes recovery tokens, cancels and scrubs pending email, replaces the email/password/profile identity with an irreversible deleted-account alias, and makes existing access tokens fail user lookup. Message and call records remain attached to the anonymized user so conversation and abuse/audit integrity is preserved. This is an anonymization workflow, not erasure of message content; the final retention policy and legal basis must be approved before production.

## Public operations

- `POST /v1/auth/register`
- `POST /v1/auth/login`
- `POST /v1/auth/refresh`
- `POST /v1/auth/logout`
- `POST /v1/auth/verify-email`
- `POST /v1/auth/resend-verification`
- `POST /v1/auth/forgot-password`
- `POST /v1/auth/reset-password`
- `GET /v1/me`
- `DELETE /v1/me`
- `GET /v1/devices`
- `PUT /v1/devices/current`
- `DELETE /v1/devices/{deviceId}`

## Security boundaries

- Production must provide a random `JWT_SECRET` of at least 32 bytes and a separate random `TURN_SHARED_SECRET`.
- Native clients must store refresh tokens in platform secure storage.
- Access and refresh tokens must never appear in logs, analytics, URLs, or crash reports.
- Browser WebSockets use a short-lived, one-time realtime ticket so the access token is not placed in the WebSocket URL.
- Android encrypts the persisted session with an AES-GCM key generated and held by Android Keystore.
- iOS stores the session as a generic-password item in Apple Keychain with `AfterFirstUnlockThisDeviceOnly` accessibility.
- The macOS desktop distribution stores the session in macOS Keychain. Windows uses per-user DPAPI encryption, and Linux uses Secret Service through `secret-tool`. If Secret Service is unavailable, Linux deliberately falls back to memory-only storage instead of plaintext Preferences. Windows/Linux adapters compile cross-platform but still require native-runner validation.
- React does not persist bearer tokens. Its refresh token is an `HttpOnly`, `SameSite=Lax` cookie and the access token remains in memory; concurrent refreshes are serialized to preserve one-time rotation semantics.
- React's IndexedDB cache contains conversation/message content and pending idempotency records, never access or refresh tokens. Entries are namespaced by user and cleared on logout or account deletion.
- Compose persists only a bounded outbox of at most 20 pending messages in a separate platform-protected storage namespace. Android uses a separate Keystore key, iOS/macOS use separate Keychain items, Windows uses a separate DPAPI file, and Linux uses a separate Secret Service item or the existing memory-only fail-safe. The outbox is cleared after acknowledgement, logout, account deletion, or an invalid session. Full native history caching remains deferred until an encrypted database/key-lifecycle design is selected.
- Cookie-backed refresh/logout requests require an `Origin` present in `ALLOWED_ORIGINS`, adding explicit CSRF protection on top of SameSite and CORS. Native body-token requests do not use this cookie boundary.
- Register/login/refresh and inbound WebSocket events are rate limited through Redis with a process-local degraded fallback.
- Inbound WebSocket commands are allowlisted and type/shape/bounds validated before authorization or fan-out. Client-provided actor IDs are never trusted; signalling adds `fromUserId` from the consumed ticket identity. Rejected commands return a bounded `system.error` payload and do not echo SDP, ICE, tokens, or full input frames.
- Verification, resend, forgot-password, and reset-password endpoints have independent rate limits. Forgot-password never reveals account existence.
- SMTP supports optional STARTTLS and `AUTH LOGIN`. Production must configure a trusted SMTP provider and TLS; Mailpit on ports `1025`/`8025` is local development infrastructure only.

## Remaining production work

Add credential-stuffing monitoring, native Windows/Linux vault validation, an approved retention policy, provider reputation/bounce handling, and revalidate origin/cookie policy against the final HTTPS deployment topology before public deployment.
