# Freefall-inspired Android integration audit

## Decision

Use Freefall as an architectural and implementation reference, not as Ad Astra's runtime backend. Keep Ad Astra's native Kotlin/Android app and its provider abstraction as the product foundation. Do not bind Ad Astra to OpenAI Skydive's undocumented WebRTC protocol.

This document records a source-level review and a staged integration plan. It does not claim that Freefall code has already been ported or that device-level tests have been run.

## Repositories reviewed

- [colonelpanic8/freefall](https://github.com/colonelpanic8/freefall): MIT-licensed native Rust desktop client and Kotlin Android client. Its README describes a direct WebRTC connection to OpenAI Skydive, an undocumented protocol, and says the backend is fixed to Skydive rather than standard OpenAI-compatible endpoints.
- [adra2n/freefall-android](https://github.com/adra2n/freefall-android): Android Freehand port. Its README describes a Kotlin client plus an embedded Python 3.13 Freefall brain using Chaquopy, a local WebSocket, AccessibilityService/MediaProjection/Shizuku paths, a foreground service, optional overlay, wake word and command execution. It also documents a large APK/model footprint and a separate MIT license for bundled upstream code.

The two projects are not interchangeable: one is a native client for Skydive; the other bundles an adapted Python agent. Ad Astra should not inherit either backend constraint by default.

## Ad Astra baseline reviewed

The ui-v2 baseline at commit 9bfd8399c7102c4b2a0e0313b6bd933abf1d0767 already contains:

- Native Kotlin Android app using Jetpack Compose, Room, coroutines and a provider abstraction.
- OpenAI-compatible chat-completions adapter.
- A foreground microphone service with local Sherpa-ONNX wake-word processing and notification controls.
- An opt-in AccessibilityService. Screen text is read only when the user explicitly requests a snapshot; password and editable node text are excluded from the summary.
- A bounded action dispatcher supporting local task creation, opening an HTTPS URL, approved exact-label clicks and approved scrolling.
- A central preflight policy requiring approval for external UI actions.

Important gap: the existing accessibility path reads a bounded text summary; it is not a screenshot/vision pipeline and does not yet provide Freefall-style drawing overlays or a complete autonomous computer-use loop.

## What to reuse as design patterns

| Freefall pattern | Ad Astra adaptation |
| --- | --- |
| Explicit session lifecycle and visible foreground service | Keep the existing voice service lifecycle; add a separate, user-started screen-sharing session only when needed. |
| Screen capture separated from agent protocol | Add a Kotlin capture interface with explicit consent, a stop path and no capture by default. |
| Structured command protocol | Keep typed AgentAction contracts; never execute arbitrary shell strings from model output. |
| Dry-run / preview and confirmation | Add a first-class preview state before any consequential action. |
| Sensitive-app blocklist | Add user-managed package exclusions before enabling screenshot or screen-text context. |
| Floating status/confirmation UI | Consider an optional overlay only after a clear permission explanation and an always-visible stop action. |
| Local wake-word processing | Retain Ad Astra's on-device wake-word path; do not import a second wake-word stack. |

## What not to port

1. Do not copy the Skydive WebRTC protocol or assume an OpenAI Codex/Skydive account is available to Ad Astra.
2. Do not embed the entire Python/Chaquopy brain as the first step. It adds runtime/dependency complexity and substantial APK size, while duplicating Ad Astra's Kotlin provider, task and policy layers.
3. Do not import Shizuku, root, arbitrary shell execution, or broad accessibility gestures just to match feature parity. Each would expand the permission and support surface.
4. Do not enable continuous screen capture, background microphone capture, or automatic actions by default.
5. Do not upload screenshots, accessibility text, or audio without a separate, visible user action and clear destination disclosure.

## Staged implementation

### Stage 1 — safety and contracts (this branch's scope)

- Record the source audit and establish the native-Kotlin integration boundary.
- Keep provider calls independent from screen capture and Android action execution.
- Preserve approval gates and add tests whenever preview/dry-run contracts are introduced.
- No permissions, background capture, overlays, or new runtime dependencies are added in this stage.

### Stage 2 — screen-context session

- Add a dedicated, explicit user-started screen-context session.
- On Android 11/API 30+, evaluate the AccessibilityService screenshot API; retain MediaProjection as a user-consented fallback where appropriate.
- Show persistent session status and provide an immediate stop control.
- Exclude secure windows and user-configured sensitive apps; do not persist frames by default.
- Add tests for consent state, stop behavior, blocked packages and failure handling.

### Stage 3 — multimodal provider boundary

- Extend the provider abstraction with a typed image input rather than embedding screenshots into plain text.
- Keep provider capability detection explicit; do not send images to text-only models.
- Enforce image size limits, request cancellation, timeouts and clear disclosure before upload.
- Verify that local-only screen summaries remain available when vision is unavailable.

### Stage 4 — bounded phone actions and overlay

- Add only typed, allowlisted Android actions with a preview and per-action approval.
- Add a user-managed sensitive-app exclusion list before enabling actions on arbitrary foreground apps.
- Consider an optional overlay for status/confirmation, with a persistent stop action.
- Keep arbitrary shell commands, root-only controls and unattended consequential actions out of scope.

### Stage 5 — device qualification

- Run unit tests and CI for every stage.
- Qualify on the Vivo 1901 / Android 11 device, including permission denial, app switching, secure windows, service stop, battery restrictions, and low-memory behavior.
- Measure APK size, RAM, CPU and battery before considering Python/NDK/extra model dependencies.

## Acceptance criteria before enabling screen vision

- Capture starts only after a clear user action and OS permission/consent where required.
- A persistent notification or equivalent system-visible indicator remains while capture is active.
- Stop immediately releases capture resources and prevents further frames from being sent.
- Sensitive-app exclusions are checked before any frame or accessibility summary reaches a provider.
- No screenshots are retained by default.
- Text-only providers never receive image payloads.
- Consequential actions remain previewed and individually approved.
- Android 11 behavior is verified on a physical device; emulator success alone is insufficient.

## License and attribution

The reviewed colonelpanic8/freefall repository declares the MIT License. If source files or substantial portions are copied, preserve the applicable copyright and license notice. The adra2n/freefall-android README also identifies upstream MIT-licensed code; before copying any file, inspect the exact license bundled with that component and preserve all required notices. This audit does not copy source code from either project.
