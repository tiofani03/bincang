---
title: Documentation Workflow
category: architecture
status: active
last_updated: 2026-07-15
related:
  - "[[Workspace/Session Handoff]]"
  - "[[Workspace/Next Tasks]]"
tags:
  - process
  - documentation
---

# Documentation Workflow

## Purpose

The knowledge base is the durable source of project context between engineers and AI agents. It records why the system is shaped as it is, current work, and unresolved decisions so a new contributor can continue without reconstructing context from source alone.

## Working Agreement

Read relevant documents before changing code. Update the affected technical document during the change, then synchronize workspace memory at the end. Prefer modifying an existing note over creating a parallel explanation.

Use [[Workspace/Session Handoff]] for the immediate continuation point and [[Workspace/Next Tasks]] for prioritized discovered work. The complete agent-facing checklist is in the repository root's `AGENTS.md`.

## Scope

Documentation lives only in `docs/obsidian/` and uses standard Markdown with YAML front matter. Add folders only when the corresponding concern exists in the project.

## Related Documents

- [[Workspace/Current Sprint]]
- [[Workspace/Last Task]]
- [[Workspace/Task History]]
- [[Workspace/Session Handoff]]
