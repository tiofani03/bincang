---
title: Documentation Standards
category: ai-operations
status: active
last_updated: 2026-07-15
related:
  - "[[Templates/README]]"
  - "[[Decision Records]]"
tags:
  - ai
  - documentation
---

# Documentation Standards

## Placement

Keep all durable project knowledge in `docs/obsidian/`. Create a category only when the project has a real need for it. Prefer updating a related note over creating duplicate documents.

## Format

Use standard Markdown and concise YAML front matter with `title`, `category`, `status`, `last_updated`, `related`, and `tags`. Link related notes with Obsidian wiki links. Use diagrams only when they clarify relationships better than short prose.

## Content Standard

Explain why an approach exists, the trade-offs, limitations, and future considerations. Keep implementation details accurate and avoid copying source code unless a compact example is necessary.

## When to Update

Update documentation for feature work, defects, refactors, public API changes, configuration changes, architecture changes, test strategy changes, and removal of behavior. Use [[Templates/README]] as a starting point.
