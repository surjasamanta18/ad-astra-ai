# P2.10 — Offline wake-word evaluation

## Status
Reconciliation slice. A discard-only, user-started microphone foreground service is implemented.
**Wake detection is not implemented.** No engine or model is bundled.

## Target
- Android 11 / API 30, ARM64, Vivo 1901 with limited RAM.
- Wake phrase: "Hey Ad Astra".
- Offline detection; raw audio must not be saved or uploaded.
- User-initiated listening only, with microphone permission and a visible foreground notification/stop control.

## Evidence-based candidates
1. **Porcupine (Picovoice):** Android SDK and custom keyword training are documented, but an AccessKey is required. Custom phrase generation and use are subject to licensing; do not assume it is free. Avoid introducing a credential dependency before the user has a secure configuration path.
2. **openWakeWord Android port:** A community Kotlin/ONNX Android port documents built-in "Hey Jarvis", "Alexa", and "Hey Mycroft" models and custom ONNX models. The port's built-in pretrained weights are identified as CC BY-NC-SA 4.0, which limits use; exact "Hey Ad Astra" would require a custom model and its dataset/model licensing must be separately reviewed. This is a candidate for research/prototyping, not an automatic production choice.
3. **Android SpeechRecognizer:** Not a reliable continuous, low-power wake detector; provider availability and offline support vary.
4. **Custom model:** Requires data, training/evaluation, model licensing, accuracy targets, and device performance tests. Not currently practical to assume without those inputs.

## Recommendation
Do not commit a detector dependency or model until custom-phrase capability, licenses, and device fit are verified.
The implemented Android seam is engine-neutral, but no ASR/recognition result is used for wake detection.

## Runtime safety requirements
- Explicit permission and user-started session.
- Visible foreground notification with stop action.
- One microphone capture at a time; promptly release audio on stop, failure, permission revocation, service destruction, or interruptions.
- Do not auto-start on reboot or force-stop.
- Wake event should start a visible command interaction, not execute consequential actions by itself.
- Debounce/rate-limit detections, expose status/errors, respect Android/Vivo background limits.

## Acceptance gates
- License/custom phrase capability verified.
- Model and SDK footprint, CPU/RAM and battery assessed.
- Unit tests for start/stop, repeated callbacks, errors, permission loss and debounce.
- CI build/test/package success.
- Physical Vivo 1901 test for permissions, notification, start/stop, OS-allowed screen-off behavior, false activations, heat/battery and OEM restrictions. CI is not device validation.

## Decision
**No wake-word capability is claimed.** The active implementation captures and discards audio.