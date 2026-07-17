---
title: Deployment
category: platform
status: active
last_updated: 2026-07-17
related:
  - "[[../Data/Backup and Restore]]"
  - "[[Notifications]]"
  - "[[../Security/Authentication]]"
  - "[[../Performance/Observability]]"
  - "[[../Troubleshooting/Release Stack Smoke]]"
tags:
  - deployment
  - production
  - operations
---

# Deployment

## Production safety profile

Set `APP_ENV=production` to enable fail-fast configuration validation. The server will refuse to start unless all of these boundaries are explicit:

- non-default `DATABASE_PASSWORD`;
- `JWT_SECRET` and `TURN_SHARED_SECRET` of at least 32 characters;
- `WEB_COOKIE_SECURE=true` and HTTPS-only `ALLOWED_ORIGINS`;
- `METRICS_BEARER_TOKEN` of at least 32 characters;
- non-local `TURN_HOST` with `TURN_TLS_PORT` so ICE responses include a `turns:` TCP fallback;
- external SMTP with STARTTLS and an HTTPS `WEB_APP_URL`;
- HTTPS `PUSH_WEBHOOK_URL` with a strong bearer token.

Secrets belong in the deployment secret manager, never `.env`, images, logs, client bundles, or CI output. Local `APP_ENV=development` intentionally retains Docker Compose defaults.

## Server image

`server/Dockerfile` is the production backend artifact. Its builder and runtime use the official Eclipse Temurin Java 21.0.11 JDK/JRE images with multi-architecture manifest digests pinned in source. The multi-stage build copies only the server fat JAR into the runtime image; `.dockerignore` excludes VCS metadata, local environment files, documentation, scripts, web dependencies/builds, and all Gradle build output.

The runtime image:

- runs as numeric UID/GID `10001:10001` with no home or login shell;
- contains a JRE rather than the builder JDK;
- uses container-aware heap sizing and exits on a real JVM out-of-memory error;
- expects configuration and secrets only through the deployment environment/secret manager;
- exposes application port `8081` but does not make database, Redis, SMTP, push, or TURN endpoints public.

Build it with:

```shell
docker build --file server/Dockerfile --tag bincang-server:1.0.0 .
```

The orchestrator should run it with a read-only root filesystem, all Linux capabilities dropped, `no-new-privileges`, an explicit memory limit, and a small ephemeral `/tmp`. Jansi loads a packaged native console library from the configured Java temporary directory, so that tmpfs must permit execution; keep it size-limited, `nosuid`, and `nodev`. See [[../Troubleshooting/Server Container Runtime]] for the verified failure mode and rationale.

`npm run verify:server-image` is the executable release regression gate. It creates a temporary PostgreSQL role/database with non-default credentials and Redis DB 14, builds the image, validates the configured non-root user, starts the container with the hardened flags above and the full production fail-fast profile, and verifies liveness, readiness, OpenAPI, realtime schema, unauthenticated metrics rejection, authenticated metrics access, and clean logs. Its trap removes the container, smoke image tag, database, role, and Redis keys on success, failure, or interruption. CI runs this gate on Ubuntu after starting only PostgreSQL and Redis.

## Web image

`app/webApp/Dockerfile` builds React with digest-pinned Node 22.23.1 and copies only the production `dist` output into digest-pinned Nginx 1.30.3 Alpine. The runtime declares numeric user `101:101`, listens on unprivileged port `8080`, and uses a custom configuration that supports SPA deep links without turning missing hashed assets into index responses.

The Nginx policy provides:

- one-year immutable caching only for hashed `/assets/` files and `no-store` for HTML/routes;
- Content Security Policy, frame denial, MIME sniffing protection, restricted camera/microphone permissions, same-origin opener/resource policy, and no-referrer behavior;
- a lightweight `/healthz` endpoint for the orchestrator;
- stdout/stderr access and error logs without application payloads;
- writable paths only under a bounded ephemeral `/tmp` when the container root is read-only.

Production builds default `VITE_API_URL` to the page origin. This keeps refresh cookies and WebSocket upgrades on one visible origin when the edge routes `/v1` to the server image and all other application paths to the web image. A separate HTTPS API origin can be compiled explicitly:

```shell
docker build --file app/webApp/Dockerfile \
  --build-arg VITE_API_URL=https://api.example.com \
  --tag bincang-web:1.0.0 .
```

Revalidate `ALLOWED_ORIGINS`, `WEB_COOKIE_SECURE`, same-site cookie behavior, CSP `connect-src`, and edge WebSocket forwarding against that final topology. The current CSP accepts only same-origin scripts/styles/assets and HTTPS/WSS connections; it deliberately excludes insecure production API connections.

`npm run verify:web-image` builds and runs the web image with UID/GID `101`, read-only root, dropped capabilities, `no-new-privileges`, a 128 MB memory limit, and a non-executable 16 MB tmpfs. It verifies health, root HTML, SPA fallback, immutable asset caching, missing-asset 404 behavior, security headers, and fatal-log absence, then removes all temporary state. The production-images CI job runs both server and web gates.

## Same-origin HTTPS release stack

`deploy/release-edge/nginx.conf` is the executable reference for the preferred same-origin edge. It terminates HTTPS/WSS on port `8443`, sends `/v1`, health, contract, schema, and metrics paths to the server image, sends application routes to the web image, preserves forwarded host/protocol metadata, and forwards WebSocket upgrade headers. It is a topology template rather than a complete hosting product: the selected platform still owns trusted certificates, secret injection, public ports, autoscaling, observability, and rollback.

`npm run verify:release-stack` builds the server and web artifacts plus a test-only edge image from `deploy/release-edge/Dockerfile.smoke`. The harness creates a one-day self-signed certificate only inside ignored build output, runs all three containers as non-root with read-only roots, dropped capabilities, `no-new-privileges`, bounded tmpfs, and explicit memory limits, then verifies:

- HTTPS deep-link delivery with web CSP and edge HSTS;
- CORS preflight against the exact configured HTTPS origin;
- WEB registration without a refresh token in JSON and with a Secure, HttpOnly, SameSite=Lax cookie;
- cookie-backed refresh through the edge;
- authenticated WSS upgrade and a structured `system.error` response without closing the socket;
- fatal-log absence and complete container/image/network/database/role/Redis/file cleanup.

The smoke certificate and key are ephemeral and deliberately untrusted outside the harness; curl and Node receive the generated certificate as a temporary trust anchor so TLS verification remains enabled. Do not publish the test-only edge image or bake a production certificate into any image; mount or provision trusted certificates through the chosen hosting secret mechanism. CI runs this stack gate after the individual image gates. See [[../Troubleshooting/Release Stack Smoke]] for the verified Colima mount and build-time upstream-resolution failures.

## Topology requirements

Terminate HTTPS/WSS at a trusted edge or load balancer, preserve the client origin, and restrict direct server/metrics/database/Redis access to the intended network. Redis is transient coordination; PostgreSQL is durable truth. coturn needs a public address, UDP allocation range, TCP and TLS listeners, quotas, and bandwidth monitoring. The push gateway owns provider credentials and invalid-token feedback; SMTP owns bounce/reputation handling.

Run at least two application replicas in staging to exercise Redis fan-out and migration advisory locking. Scrape aggregate metrics from every replica. Configure health probes against `/health/live` and `/health/ready`, but keep `/metrics` behind bearer auth and network controls.

Call timeout processing is safe across replicas through row locking with `SKIP LOCKED`. Tune `CALL_RINGING_TIMEOUT_SECONDS`, `CALL_CONNECTING_TIMEOUT_SECONDS`, and `CALL_TIMEOUT_POLL_INTERVAL_MILLIS` only against measured call setup behavior; the local defaults are 45 seconds, 90 seconds, and one second.

## Release gate

Before production, execute [[../Data/Backup and Restore]], the isolated load drill in [[../Performance/Observability]], both image smoke gates, the same-origin HTTPS stack gate, security tests, the documented real-device/network matrix, deletion/retention audit, signing/store workflows, rollback rehearsal, and alert drills. The repository supplies a passing local two-replica PostgreSQL/Redis baseline, hardened server/web image smokes, a production-like local HTTPS/WSS topology smoke, and fail-fast checks; sustained staging load, hosted TLS, managed secrets, provider accounts, signing identities, backup storage, and release approvals remain environment-specific.
