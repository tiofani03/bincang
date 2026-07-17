---
title: Database
category: data
status: active
last_updated: 2026-07-16
related:
  - "[[../Features/Chat and Call MVP]]"
  - "[[../API/API Contract]]"
  - "[[Backup and Restore]]"
tags:
  - postgresql
  - migration
  - persistence
---

# Database

## Purpose

PostgreSQL is the durable source of truth for identity, devices, conversations, messages, receipts, calls, and refresh sessions. Redis is intentionally excluded from durable product state.

## Migration lifecycle

Versioned SQL files live under `server/src/main/resources/db/migration/`. Server startup applies unapplied migrations in one transaction and records successful versions in `schema_migrations`. PostgreSQL startup takes a transaction-scoped advisory lock before reading migration history, so concurrent replicas serialize schema changes. Tests run the same SQL against H2 in PostgreSQL compatibility mode; a local runtime check against PostgreSQL remains the authoritative dialect validation.

The migration runner is deliberately small and transparent for the initial baseline. Replace it with an established migration engine if future migrations need checksums, repair commands, repeatable migrations, or richer rollout controls.

## Baseline model

The first migration creates:

- `users` and `devices` for identity and client registrations;
- `conversations` and `conversation_members` for direct-chat membership;
- `messages` and `message_receipts` for durable messaging;
- `calls` for one-to-one call lifecycle state;
- `refresh_tokens` for rotating, revocable sessions.

Migration V2 adds the canonical direct-conversation key used to make 1:1 creation idempotent. Migration V3 adds `notification_outbox`, which records per-device push work after a durable message or incoming call. Outbox payloads contain identifiers and call mode only; message bodies are deliberately excluded. The leased/retrying webhook dispatcher is implemented; the selected gateway still needs FCM/APNs/Web Push credentials and native client integration. See [[../Platform/Notifications]].

Migration V4 adds email verification, account recovery, and privacy state: `users.email_verified_at`, `users.deleted_at`, hashed single-use records in `account_tokens`, and the retryable `email_outbox`. An SMTP dispatcher leases pending rows with `FOR UPDATE SKIP LOCKED`, retries failures with bounded exponential backoff, marks permanent failure after eight attempts, and scrubs the raw delivery token from a successful row. Account deletion also scrubs/cancels that user's email rows.

Message retries are deduplicated by the unique `(sender_id, client_message_id)` constraint. Product code must enforce membership and call-participant authorization in addition to database constraints.

## Local operation

`docker compose up -d` starts PostgreSQL on host port `5433`, Redis on `6379`, coturn on `3478`, and Mailpit SMTP/UI on `1025`/`8025`. PostgreSQL deliberately uses `5433` to avoid colliding with a developer's default local database. Local credentials are development-only defaults and must be replaced outside local development. The server reads database and SMTP settings documented in `.env.example` from its environment.

See [[Backup and Restore]] for the tested local restore drill and the production controls that still depend on hosting decisions.
