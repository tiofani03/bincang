---
title: Observability
category: performance
status: active
last_updated: 2026-07-17
related:
  - "[[../Features/Chat and Call MVP]]"
  - "[[../API/API Contract]]"
tags:
  - metrics
  - operations
  - privacy
---

# Observability

## Runtime signals

`GET /metrics` emits Prometheus text for process uptime, active and total realtime connections, published realtime events, created messages, created calls, and queued notification-outbox items. Set `METRICS_BEARER_TOKEN` whenever the endpoint is reachable outside a trusted local network; scrapers then send `Authorization: Bearer <token>`.

The endpoint deliberately exposes no user identifiers, message bodies, bearer/refresh tokens, push tokens, SDP, ICE candidates, TURN credentials, or raw error payloads. HTTP logs contain route/status/duration only. Notification-outbox payloads contain resource identifiers and call mode, not message content.

## Current limits

Metrics are process-local and reset on restart. A production deployment should scrape every replica and aggregate centrally. Email/push delivery success and failure counters and a timed-out-call counter are included without recipients, tokens, or payloads. Histograms for delivery latency and call setup, selected relay rate, reconnect causes, TURN bandwidth, alert thresholds, and trace correlation remain release work because they require the final hosting and media-provider topology.

## Local load baseline

Run `npm run verify:load` while the Docker Compose PostgreSQL and Redis services are healthy. The drill builds and concurrently starts two replicas of the real server fat JAR with Java 21 on ports `8093` and `8094`, creates a uniquely named PostgreSQL database, isolates coordination and rate-limit state in Redis database 15, and then round-robins concurrent registration, direct-conversation creation, message writes, idempotent retries, and history reads across both processes. It sums the process-local Prometheus counters and requires each replica to have accepted at least one durable message.

Defaults are eight virtual senders, 20 messages per sender, request concurrency 24, and a message p95 ceiling of 2,000 ms. Override them with `LOAD_VIRTUAL_USERS`, `LOAD_MESSAGES_PER_USER`, `LOAD_REQUEST_CONCURRENCY`, and `LOAD_MAX_P95_MILLIS`. The registration rate limit caps the built-in virtual-user setting at nine senders. `LOAD_JAVA_HOME` can identify a Java 21 runtime when Gradle toolchain discovery is unavailable.

The current passing two-replica baseline on 2026-07-17 completed 195 requests and 161 durable messages with zero errors: p50 107.2 ms, p95 207.8 ms, and maximum 263.6 ms. Message writes were distributed 81/80 between the two process-local counters. Each retry reused an existing idempotency key and every pre-probe history contained exactly 20 unique messages. A dedicated probe created a ticket through replica 1, connected the receiver socket to replica 2, wrote the message through replica 1, and observed the Redis-fanned-out `message.created` event on replica 2.

Cleanup removed the temporary database, flushed only Redis database 15, stopped both temporary servers, and released ports `8093` and `8094`. Both server logs were checked for errors, exceptions, out-of-memory failures, and deadlocks.

This is a repeatable local multi-replica regression gate, not a production capacity claim. Sustained staging load, geographically realistic network latency, WebSocket fan-out saturation, TURN bandwidth, and provider delivery load still require the selected hosting topology.
