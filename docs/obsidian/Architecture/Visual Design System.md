---
title: Visual Design System
category: architecture
status: active
last_updated: 2026-07-17
related:
  - "[[Project Overview]]"
  - "[[Module Map]]"
  - "[[../Features/Chat and Call MVP]]"
tags:
  - design-system
  - ui
  - compose
  - react
---

# Visual Design System

## Intent

Bincang presents one calm, private communication product across React and Compose. Platform-native controls and capabilities may differ, but hierarchy, color, spacing, shape, state language, and responsive behavior should remain recognizably consistent.

The interface uses solid neutral surfaces and one blue action color. Gradients are not part of the default product language; depth comes from borders, spacing, selected surfaces, and restrained shadows. A gradient may be introduced only when it communicates a specific state or media layer and has a documented reason.

## Shared Tokens

| Role | Value | Use |
| --- | --- | --- |
| Primary | `#315EF6` | Primary actions, active state, brand mark, focus. |
| Primary soft | `#EDF1FF` | Selected conversations, avatars, focus support. |
| Canvas | `#F4F6FA` | App and conversation background. |
| Surface | `#FFFFFF` | Cards, sidebar, headers, composer, received messages. |
| Surface soft | `#F8F9FC` | Intro card and quiet controls. |
| Ink | `#172033` | Primary text and dark call surface. |
| Muted | `#667085` | Supporting text and metadata. |
| Border | `#E3E7EE` | Surface separation. |
| Danger | `#B42318` | Destructive actions and verification/error copy. |

Corner radii use `12` for controls and banners, `14–16` for list items and supporting cards, and `24` for auth/call cards. Interactive controls target at least `44px/dp`; primary form actions use `48px/dp`.

## Cross-platform Component Contract

| Product component | React | Compose |
| --- | --- | --- |
| Brand | Blue rounded `B` mark and bold wordmark. | Same mark, dimensions, color, and hierarchy. |
| Auth | Solid canvas, 24-radius white card, blue eyebrow, 48-height primary action. | Same hierarchy and tokens through the Bincang Material theme. |
| Conversation list | 360-wide desktop pane, inset intro/status cards, 14-radius rows. | Same desktop width, section hierarchy, selected surface, and row geometry. |
| Conversation header | 72-height surface, avatar/title, outlined audio and primary video actions. | Same height, ordering, and action emphasis. |
| Messages | White received bubble, blue sent bubble, asymmetric lower corner. | Same colors, border, shape, and localized delivery labels. |
| Empty state | Solid blue Bincang mark with concise title/help text. | Same mark and copy; no platform-dependent emoji. |
| Call surface | Dark solid card over a dimmed layer. | Same solid palette and 24-radius card; media capability remains platform-specific. |
| Realtime feedback | Fixed, dismissible danger-soft alert above the active layout. | Top-centered dismissible surface using the same danger tokens, 14-radius shape, and concise localized copy. |

## Responsive Rules

- At widths below `760px/dp`, show either the list or the selected conversation, never a compressed two-pane layout.
- The conversation header keeps back, identity, audio, and video actions visible at `390px` without horizontal overflow.
- Use `100dvh` on web and safe-content padding on Compose so the composer remains reachable around browser and device chrome.
- The web root must occupy the full viewport; bootstrap/loading styles must not center or constrain the mounted app.

## Accessibility and State

- Use semantic labels for search, message input, back navigation, and brand identity.
- Keep a visible focus ring; do not rely on browser-default outlines that conflict with selected rows.
- Disabled actions remain recognizable and non-interactive.
- Delivery states are presented consistently as `Mengirim`, `Terkirim`, `Tersampaikan`, `Dibaca`, and `Gagal`.
- Realtime connection/command failures use localized code-based copy, `role="alert"` on web, and an explicit `Tutup` action. Raw server messages, SDP, and ICE data are never rendered.
- Motion is reduced when the operating system requests reduced motion.

## Audit Notes

The 2026-07-16 audit removed the auth-page radial gradient, legacy inline body centering/padding, fixed-width Compose message bubbles, raw English delivery states, emoji empty states, and divergent status/list treatments. React was visually verified at desktop and `390×844`; Compose desktop launched and Android/iOS/JVM targets compiled, but OS accessibility restrictions prevented an isolated native-window screenshot during automated review.
