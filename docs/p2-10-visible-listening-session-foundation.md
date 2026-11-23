# P2.10 — Visible listening-session foundation (design gate)

## Goal
Prepare a user-controlled Android microphone session lifecycle for a future offline wake-word detector. This milestone does **not** implement wake-word recognition or unattended listening.

## User-visible lifecycle
- Listening must be explicitly started by the user from the app.
- Explain microphone use and request RECORD_AUDIO permission in context.
- Show a persistent Android foreground notification with a stop action while an eligible listening session is active.
- Provide an in-app stop control as well.
- No boot-time auto-start, stealth mode, or attempt to bypass Android/OEM restrictions.
- Stop promptly on user stop, permission revocation, service failure, audio interruption, or service destruction; release microphone resources.
- A wake event in future work may only bring up a visible interaction; it must not execute consequential tasks without separate confirmation.

## Architecture seam
Use an engine-neutral interface for later detector work, with lifecycle ownership separated from UI:
- start after explicit consent and permission
- stop and release
- callbacks for a candidate wake event and recoverable failure
- no raw audio persistence or upload by default

The chosen engine remains undecided pending custom phrase (“Hey Ad Astra”) support, licensing, Android 11 compatibility, footprint, false-positive/false-negative behavior, and CPU/battery testing.

## Android restrictions and prerequisites
- Microphone foreground services are subject to Android version, foreground-service type/permission, and while-in-use permission restrictions. Verify the applicable rules for the app's target SDK before implementation.
- Android 11 / OEM battery management may stop or restrict service behavior. Do not claim screen-off or background availability until verified on the target Vivo device.
- The user must have an obvious notification and stop control.

## Test gate before detector integration
1. Permission denied and permission granted paths.
2. Start/stop repeatedly; no stuck state.
3. Notification is present while active and stop action works.
4. App/service lifecycle and interruptions release microphone.
5. No audio saved or transmitted.
6. Vivo device test for screen-off restrictions, heat, battery drain, and stability.
7. CI build and unit tests.

## Status
The reconciled implementation provides the visible microphone lifecycle foundation:
explicit start, foreground notification, in-app and notification Stop controls, audio-focus interruption stop,
permission-loss checks, foreground-service cleanup, and engine-neutral detector interfaces.
It does not add wake-word recognition or persist/interpret audio.