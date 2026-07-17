---
title: ADR-002 Email and Rotating Token Sessions
category: adr
status: accepted
last_updated: 2026-07-16
related:
  - "[[../Features/Chat and Call MVP]]"
  - "[[../Security/Authentication]]"
tags:
  - authentication
  - jwt
  - security
---

# ADR-002 — Email and Rotating Token Sessions

**Status:** accepted

## Context

The MVP needs one identity method that works consistently across Android, iOS, desktop, and web. Sessions must survive normal access-token expiry and support explicit revocation per device.

## Decision

- Use normalized email and password as the first MVP identity method.
- Hash passwords with bcrypt; the production default work factor is 12 and is configurable for controlled test environments.
- Issue signed JWT access tokens with a 15-minute default lifetime.
- Issue opaque random refresh tokens, store only their SHA-256 hashes, and rotate them on every refresh.
- Associate refresh tokens with device records and support logout revocation.
- Reject replay of a rotated or revoked refresh token; replay of a token with a recorded replacement revokes the user's complete refresh family.
- Verify email and recover passwords with hashed, single-use, expiring tokens delivered through a retryable outbox.
- Keep browser refresh tokens in an HttpOnly SameSite cookie protected by explicit origin checks; use platform vault boundaries for native/desktop persistence.

## Consequences

Email verification, password reset, compromised-token-family revocation, browser cookie protection, and platform storage adapters are implemented. Production still needs SMTP reputation/bounce handling, credential-stuffing monitoring, native Windows/Linux vault validation, and final HTTPS topology review. OAuth or phone identity can be added later without changing conversation ownership IDs.

## Alternatives Considered

Phone OTP adds delivery cost, abuse protection, and regional dependencies before core chat behavior is proven. OAuth reduces password handling but requires provider-specific client configuration across every target. Both remain compatible future additions.
