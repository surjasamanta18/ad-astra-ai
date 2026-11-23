# P2.10 — Offline wake-word evaluation

## Status
A genuine user-started, foreground-visible offline KWS integration is implemented with
Sherpa-ONNX and an English GigaSpeech Zipformer KWS model. The exact custom phrase is
configured as "Hey Ad Astra". Runtime inference is local and no raw audio is persisted
or uploaded.

## Evidence-backed recommendation

**Selected engine:** Sherpa-ONNX v2.0.3, pinned as a 50 MB Android AAR.
**Selected model:** `sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile`,
an official 3.3M-parameter Zipformer KWS model trained on GigaSpeech XL and exported to
INT8 ONNX for mobile inference. It supports runtime custom keyword phrases and needs no
new retraining for "Hey Ad Astra".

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

## License and platform evidence

- openWakeWord framework code is Apache-2.0.
- openWakeWord's included pretrained models are CC BY-NC-SA 4.0, so they are not a
  defensible default for unrestricted redistribution or commercial use.
- The Android community port identified for evaluation requires Android API 26+, uses
  16 kHz mono PCM and ONNX Runtime, and claims ARM64 support through Android ONNX Runtime.
  It has no API key or network dependency, but no "Hey Ad Astra" model is available.
- A custom openWakeWord ONNX model can be trained, but a trained artifact, its provenance,
  redistribution terms, threshold, false-positive and miss-rate evidence are prerequisites.
- Porcupine supports custom Android keywords but requires a Picovoice AccessKey and account
  credentials at initialization. It therefore does not meet the API-key-free requirement.
- Vosk is Apache-2.0 and offline, but its small Android transcription models are roughly
  40-50 MB and use approximately 300 MB at runtime, making continuous wake detection a
  poor fit for the limited-RAM target. A keyword spotter was not identified with equal
  evidence of smaller model fit.

This project must not bundle unlicensed or uncertain model weights. The existing Android
interface, foreground lifecycle and UI now bundle a reviewable Apache-2.0 engine/model
set. On-device performance and false-trigger rates still require the held-out
recordings and Vivo 1901 measurements listed below.

## PCM and evaluation scaffold

The implementation now provides a pure Kotlin, Android-neutral 16 kHz mono 16-bit PCM
frame reader and evaluation harness. It does not run recognition and must not be
interpreted as a wake-word detector. Captured frames remain bounded to 10 ms slices,
clips are limited to 10 seconds, and no samples are written or uploaded.

The model gate requires both `wake_word/ad_astra.onnx` and
`wake_word/ad_astra.model.json`, but presence alone is insufficient. A model becomes
operational only after the manifest, model SHA-256, license, training-data provenance,
threshold, and independent evaluation report are reviewed and locked in source control.
Until then `AVAILABLE` is never produced and no recognition callback is enabled.

## Explicit clip evaluation

Positive and negative clips are supplied by the evaluator; the app never records them
automatically. Test clips must contain only explicitly authorized recordings. A run
should report:

- false-negative rate = missed positives / positive clips
- false-activation rate = activated negatives / negative clips
- maximum detection latency in milliseconds
- peak working-set memory and CPU/battery observations
- model and runtime versions, ARM64 ABI, Android API, device and test environment

JUnit covers frame format, incomplete and oversized clips, PCM endian splitting,
miss/false-activation metrics, and synthetic detection latency. These tests prove only
the harness mechanics, not detector accuracy.

## Training and license gate

The reproducible path is openWakeWord-compatible ONNX with Apache-2.0 framework code,
but the framework's bundled pretrained weights are CC BY-NC-SA 4.0 and unsuitable as an
automatic redistributable default. A custom model requires:

1. Written license and provenance for every training and augmentation source.
2. Consent documentation for recorded speakers and a reviewable dataset manifest.
3. Repeatable training environment and exported model checksum.
4. Held-out positive and difficult-negative evaluation across speakers, rooms and devices.
5. ARM64 ONNX Runtime dependency license review and pinned runtime/model versions.
6. Vivo 1901 resource, latency, thermal and battery measurements.

No weights are bundled here. No framework/runtime dependency is added until the gate is
approved. A later implementation must bind model loading to the verified manifest and
must retain explicit start/Stop, foreground notification and discard-only behavior on
any initialization failure.