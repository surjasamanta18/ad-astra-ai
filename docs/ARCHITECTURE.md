# Ad Astra architecture

## Current implementation

- Native Android application built with Kotlin, Jetpack Compose, Room and coroutines.
- AI provider boundary for OpenAI-compatible chat-completions endpoints. Provider configuration and credentials are handled separately from Android UI automation.
- Foreground microphone service with local Sherpa-ONNX wake-word processing, voice-session state and notification actions.
- Opt-in AccessibilityService for bounded screen-text observation and approved UI actions.
- Typed Android action contracts and a central preflight policy.
- Local persistence for chat, tasks, memories and execution-session state.

## Android automation boundary

The current AccessibilityService is not an unrestricted computer-use engine:

- Screen text is collected only when the user explicitly requests a snapshot.
- Password and editable node contents are excluded from the visible-text summary.
- Clicks use an exact visible label and reject ambiguous, editable or password targets.
- Scroll actions are bounded to a visible scrollable container.
- External UI actions require approval before dispatch.
- Screen-change fingerprints are observations only; they do not prove that the requested task succeeded.

The current screen-awareness path returns bounded accessibility text. It does not yet capture screenshot frames, send images to vision models, draw overlays, or provide autonomous end-to-end control.

## Voice and background behavior

- Wake-word audio is processed locally by the on-device detector and is not saved or uploaded as raw audio.
- Microphone use is tied to an explicitly started foreground service and a visible notification.
- Voice session state supports pause, resume, stop and confirmation handling.
- Device/OEM battery restrictions can still interrupt background operation; physical-device qualification is required.

## Security and privacy rules

- Do not commit API credentials, keystores, tokens or private user data.
- Keep provider requests separate from screen observation and action execution.
- Do not capture or transmit screen content unless the user explicitly starts a screen-context session.
- Exclude password/editable content and user-configured sensitive apps before screen context reaches a provider.
- Do not retain screenshots by default.
- Never execute arbitrary shell commands or model-generated code as phone actions.
- Consequential actions must be previewed and individually approved.
- Provide a visible session state and immediate stop control for any future screen-capture or overlay service.

## Freefall-inspired direction

See [FREEFALL_ANDROID_INTEGRATION.md](FREEFALL_ANDROID_INTEGRATION.md) for the repository audit, licensing notes, and staged plan.

Ad Astra will remain a native Kotlin Android application. Freefall is a source of patterns for explicit session lifecycle, screen capture, structured commands, dry-run previews, sensitive-app exclusions and optional overlays. Ad Astra will not depend on Skydive's undocumented WebRTC protocol or embed a second agent runtime by default.

## Planned stages

1. Strengthen action previews and dry-run contracts without adding new permissions.
2. Add an explicitly user-started screen-context session with consent, persistent status, immediate stop and sensitive-app exclusions.
3. Add typed multimodal provider requests with model capability checks, size limits and cancellation.
4. Add only bounded, allowlisted phone actions and optional overlay controls.
5. Qualify on the Vivo 1901 / Android 11 device and measure APK size, RAM, CPU and battery.

No later stage should be treated as implemented until its tests and device checks pass.
