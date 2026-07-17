---
title: Server Container Runtime
category: troubleshooting
status: active
last_updated: 2026-07-17
related:
  - "[[../Platform/Deployment]]"
  - "[[../Performance/Observability]]"
tags:
  - container
  - java
  - troubleshooting
---

# Server Container Runtime

## Jansi native library fails on a noexec temporary directory

### Symptom

The Ktor server reaches readiness, but startup logs contain `UnsatisfiedLinkError` for a file named like `jansi-*.so` under `/tmp` and state that the native library cannot map an executable segment.

### Cause

Jansi packages platform native libraries in its JAR, extracts the matching library to `jansi.tmpdir` or `java.io.tmpdir`, marks it executable, and loads it with `System.load`. A tmpfs mounted with `noexec` permits the extraction but prevents the dynamic loader from mapping the library.

### Verified resolution

Keep the container root filesystem read-only, but mount a bounded ephemeral Java temp directory with `rw,exec,nosuid,nodev`. The release smoke uses a 16 MB `/tmp`, drops all Linux capabilities, enables `no-new-privileges`, and removes the container after verification. With explicit `exec`, the native error disappears and the log-error assertion passes.

Do not silence the stack trace or weaken the log assertion. If the runtime dependency stops needing native extraction in a future upgrade, retest a `noexec` tmpfs and tighten the mount again.
