---
title: Implementation Workflow
category: ai-operations
status: active
last_updated: 2026-07-15
related:
  - "[[Agent Guide]]"
  - "[[Definition of Done]]"
tags:
  - ai
  - workflow
---

# Implementation Workflow

## 1. Discover

Inspect the affected code, configuration, tests, and related knowledge-base notes. Identify the repository convention rather than imposing a new one.

## 2. Frame the Work

State the intended outcome, constraints, and verification approach. Record a pending decision when a choice would materially affect architecture, compatibility, data, security, or product behavior.

## 3. Implement

Make focused, readable changes. Preserve public behavior unless the task explicitly changes it. Add or revise tests in proportion to risk and existing test conventions.

## 4. Verify

Run the narrowest relevant checks first, then broader checks when justified. Report checks that were not run and why.

## 5. Capture Knowledge

Update the relevant architecture, module, feature, API, ADR, or troubleshooting note. Add discovered work to [[../Workspace/Next Tasks]].

## 6. Hand Off

Complete the workspace updates required by [[Definition of Done]] so the next session can begin without rediscovery.
