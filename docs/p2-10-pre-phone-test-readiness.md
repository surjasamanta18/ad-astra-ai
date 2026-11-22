# P2.10 — Pre-phone-test readiness and remaining gates

## Verified CI baseline
- Offline wake-word evaluation PR #47 merged.
- Visible microphone lifecycle design PR #48 merged.
- PR #49 microphone capture implementation has successful CI on its branch (unit tests, debug APK build, archive/signature verification and artifact upload). It is still draft and based on an older main revision; do not merge without reconciling/re-reviewing it.
- CI success is not physical-device validation.

## What this code currently does
- User explicitly starts a microphone session after permission handling.
- Foreground notification includes a Stop action.
- Captured audio is discarded; no audio persistence, upload or speech/wake-word interpretation.
- This is a microphone lifecycle smoke-test foundation only. It does NOT recognize "Hey Ad Astra".

## Pre-test software gates
- [ ] Rebase/reconcile microphone-session changes with current main (including PR #47/#48 commits).
- [ ] Review Android 11/API 30 behavior and service lifecycle; verify cleanup for stop, errors, permission revocation and service destruction.
- [ ] Verify notification and in-app Stop controls; ensure no auto-start.
- [ ] Run unit tests, debug build, APK archive/signature checks, and artifact upload on the reconciled revision.
- [ ] Inspect CI logs and generated APK artifact; do not mark device-tested.

## Physical test sequence (Vivo 1901 / Android 11)
1. Install the CI APK and launch.
2. Grant microphone permission only when prompted; confirm denied permission leaves capture off.
3. Start the visible session; confirm ongoing notification is visible.
4. Stop via in-app control and separately via notification; confirm notification disappears and mic is released.
5. Check repeated start/stop, app navigation, interruptions, and permission revocation.
6. Check screen-off behavior only within Android/OEM-supported limits; do not disable system security or force background privileges.
7. Observe CPU/RAM, heat, battery drain and app responsiveness during a short session.
8. Record pass/fail and any logs/screenshots before claiming phone validation.

## Wake-word detector blocker
- No detector/model for exact phrase "Hey Ad Astra" is selected or integrated.
- Porcupine custom phrase availability/licensing/key requirements must be confirmed; do not assume free.
- The community openWakeWord Android port's cited pretrained weights carry NC restrictions; a custom phrase model needs independently reviewed licensing and data provenance.
- Do not ship a placeholder, unrelated pretrained phrase, or claim wake detection from the discard-only microphone session.
- Detector integration is a separate gate, with its own CI and device accuracy/false-trigger/performance testing.

## API key/endpoint
Deferred until the foundation gates above are completed. Credentials must not be committed to repository history.
