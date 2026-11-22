# P2.10 — Offline wake-word foundation evaluation

## Status
Evaluation and integration gate; **wake-word detection is not implemented**. This document prevents the app from claiming an always-on feature before a detector, lifecycle, and device test exist.

## Target constraints
- Android 11 (API 30) on Vivo 1901, ARM64, limited RAM and battery.
- Phrase: "Hey Ad Astra".
- Offline detection, with no audio upload or recording persistence.
- Explicit microphone permission; user starts/stops a clearly visible foreground listening session.
- No covert listening, automatic restart loops, or bypassing OEM/background restrictions.

## Candidate approaches (decision pending)
1. **Porcupine (Picovoice)** — Android SDK supports wake-word detection and custom keyword workflows, but custom phrase/model availability, licensing, account/API-key requirements and redistribution terms must be confirmed. Do not assume free use or put keys in source.
2. **openWakeWord** — open source and model ecosystem, but Android-native integration, model/compute size, runtime compatibility and support for the exact custom phrase require validation. The exact phrase may require model training/creation; do not promise it out of the box.
3. **Android SpeechRecognizer** — not a reliable always-on/offline wake-word solution: recognition services vary, offline availability is device/provider-specific and long-running recognition is not a stable low-power wake-word API.
4. **Custom small model** — only after a dataset, training/evaluation, false-accept/false-reject targets, licensing, model size and ARM performance can be measured. Not the first implementation path.

## Recommendation
Do not add an SDK or model yet. Perform a dependency/model/licensing and Android compatibility gate first, then implement a thin detector interface and an opt-in foreground service around the selected engine. On-device detection should process microphone frames in memory only; no raw audio storage/network transfer.

## Required runtime contract
- UI explicitly starts listening and requests RECORD_AUDIO if missing.
- Foreground service notification is visible and includes a stop action.
- Only one active microphone capture; release promptly on stop, errors, permission revocation, service destruction, and audio-focus interruptions.
- Stop listening on user request; do not auto-restart after reboot or force-stop.
- Detector callbacks only wake the app/bring up a visible interaction; wake phrase alone must not trigger consequential actions.
- Rate-limit wake events and debounce; expose status and errors.
- Treat audio/speech as untrusted input; wake event requires separate command capture and confirmation for consequential operations.
- Respect Android/Vivo background execution limits and show a truthful degraded/unavailable state.

## Acceptance gates
- Dependency and model license reviewed; exact "Hey Ad Astra" capability documented.
- Model/SDK size and CPU/RAM/battery measured on target-class device.
- Unit tests for detector state machine, repeated callbacks, stop/release, permission loss, errors and debouncing.
- CI tests/build/packaging succeed; dependency version pinned.
- Physical-device test on Vivo 1901: permission, foreground notification, start/stop, screen off/lock behavior allowed by OS, heat/battery observation, false triggers, and reboot/force-stop behavior.
- CI is not a substitute for physical-device testing.

## Decision log
Current decision: **evaluation only; no listening service is enabled**.