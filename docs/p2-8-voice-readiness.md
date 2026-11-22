# P2.8 — Background voice readiness

## Goal
Prepare a privacy-first voice entry point for Ad Astra on Android 11+ without claiming unsupported always-on wake-word behavior.

## Platform reality
- Android's built-in SpeechRecognizer is designed for user-triggered recognition and may depend on an installed recognition provider and network availability.
- Continuous wake-word detection is a different subsystem: it requires a deliberately activated listening mode, clear microphone disclosure, foreground-service lifecycle handling, and device/OEM validation.
- A foreground service does not guarantee that Vivo's power-management policy will keep a process alive.
- Do not attempt to bypass Android permission prompts, mic indicators, OEM battery controls, or background-start restrictions.

## Staged implementation
1. Capability check: detect speech recognition availability; distinguish this from wake-word availability.
2. Explicit activation: user starts a listening session; visibly indicate state and provide an immediate stop control.
3. Foreground lifecycle: after permissions and service design, run ongoing listening with an explanatory notification.
4. Recognition adapter: isolate recognition behind an interface; report provider/language failures.
5. Wake phrase research: evaluate lightweight offline engines, footprint, false activations, battery drain and Vivo compatibility.
6. Commands: wake phrase must only open a command-confirmation flow; it must not authorize consequential actions.

## Privacy requirements
- Listening must be opt-in and user-visible.
- No microphone capture before permission and explicit start.
- Persistent indicator and stop action are required for ongoing listening.
- Avoid saving raw audio; use recognized text only when the user chooses to submit it.
- No automatic phone actions from a wake phrase alone; preview and approval are required.
- Never claim listening or wake phrase is active unless the service reports it.

## Validation matrix
- Android 11: permission behavior, recognition-provider availability, screen-off lifecycle, battery use and service-stop behavior.
- Vivo 1901: OEM restrictions and restart behavior must be physically tested.
- English, Hindi and Bengali recognition vary by provider; capability must be reported per language.
- Unit tests cover state transitions and permission gating.

## P2.9 session-status slice
The chat UI reports the voice-input launch, provider-return, cancellation, and recognition-failure states. Recognized text is placed in the editable composer for user review; it is not automatically sent. This remains a provider-launched, user-triggered session and is not continuous listening or wake-word detection.

## Scope
This slice does not implement microphone capture inside Ad Astra, a foreground listening service, or the Hey Ad Astra wake phrase.
