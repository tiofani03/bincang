---
title: Quality and Review
category: ai-operations
status: active
last_updated: 2026-07-15
related:
  - "[[Definition of Done]]"
  - "[[Implementation Workflow]]"
tags:
  - ai
  - quality
  - review
---

# Quality and Review

## Code Expectations

- Match local naming, structure, error-handling, and dependency conventions.
- Prefer clear code and cohesive modules over speculative abstractions.
- Keep public interfaces intentional and backward compatible unless change is explicit.
- Avoid unrelated formatting or generated-file changes.

## Review Checklist

- Does the result satisfy the requested outcome and handle relevant edge cases?
- Are dependencies, configuration, and public interfaces still coherent?
- Are tests added or updated where behavior changed?
- Were relevant checks run, and are remaining risks stated?
- Are documentation, workspace memory, and follow-up work synchronized?

## Verification Principle

Select verification based on risk and scope. A documentation-only change needs content validation; a behavior change needs the narrowest meaningful automated or manual check, expanding when the change crosses module boundaries.
