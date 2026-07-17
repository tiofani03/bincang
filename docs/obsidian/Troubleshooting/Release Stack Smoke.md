---
title: Release Stack Smoke
category: troubleshooting
status: active
last_updated: 2026-07-17
related:
  - "[[../Platform/Deployment]]"
  - "[[../Workspace/Last Task]]"
tags:
  - container
  - nginx
  - tls
  - troubleshooting
---

# Release Stack Smoke

## Edge configuration bind mount becomes a directory

### Symptom

The edge container stops immediately and Nginx reports `pread() "/config/nginx.conf" failed (21: Is a directory)` even though the host source is intended to be a file. This was reproduced through the active Colima Docker runtime while mounting the generated edge configuration/certificate paths.

### Verified resolution

The smoke builds a disposable edge image from `build/release-stack-smoke/edge-context` instead of bind-mounting individual files. The context receives the tracked Nginx template plus the ephemeral certificate/key, the image is used only for the current smoke, and the exit trap deletes both image and context. Do not publish this test-only image because its private key exists in an image layer.

## Nginx cannot resolve application upstreams during image build

### Symptom

`RUN nginx -t` in the edge Dockerfile fails with `host not found in upstream "server:8081"`.

### Cause

The `server` and `web` names are Docker network aliases created by the smoke harness. They do not exist in the isolated image-build network, so static upstream resolution cannot succeed there.

### Verified resolution

Do not run the edge config test in the image build. Nginx validates the same configuration when its container starts after joining the release-stack network. The readiness loop now checks that every container remains in `State.Running`, prints all three logs if a container stops, and then requires the proxied Ktor readiness endpoint to return successfully through TLS. This preserves meaningful validation without adding fake build-time DNS entries that differ from the real runtime topology.

## TLS trust in the local smoke

The generated one-day certificate contains SAN entries for `app.example.test` and `127.0.0.1`. Curl receives it through `--cacert`, while Node receives it through `NODE_EXTRA_CA_CERTS`; TLS verification remains enabled for both HTTPS and WSS. Do not replace this with `--insecure` or `NODE_TLS_REJECT_UNAUTHORIZED=0`, because those modes would stop the gate from detecting certificate name or trust regressions.
