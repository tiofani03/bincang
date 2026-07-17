---
title: Backup and Restore
category: data
status: active
last_updated: 2026-07-16
related:
  - "[[Database]]"
  - "[[../Security/Authentication]]"
  - "[[../Workspace/Blockers]]"
tags:
  - backup
  - restore
  - operations
---

# Backup and Restore

## Local verification drill

Run `scripts/verify-local-backup.sh` from the repository root while the Docker Compose PostgreSQL service is healthy. The script creates a PostgreSQL custom-format dump under ignored `build/backups/`, restores it into a uniquely named temporary database, checks the public table count and applied migrations, and drops only that temporary database on exit.

The drill does not modify the active `bincang` database. Its output file is created under `umask 077` because backups contain account identifiers, password/token hashes, message content, and call history. Delete local dumps when they are no longer required.

## Production requirements

- Run backups from a least-privilege operator identity and store them outside the application host.
- Encrypt backups in transit and at rest with a managed key; restrict and audit access separately from database access.
- Define retention, legal hold, regional replication, deletion propagation, and key-rotation policy before launch.
- Monitor backup freshness and size, and alert on failed jobs.
- Restore into an isolated environment on a schedule. Verify schema migrations, representative row counts, application readiness, and recovery time/recovery point objectives before declaring a drill successful.
- Never restore a production dump into developer infrastructure without an approved, audited sanitization process.

The local script proves dump/restore mechanics for the current schema only. Cloud storage, encryption keys, scheduling, alerting, and production recovery objectives depend on the selected hosting topology and remain externally gated.
