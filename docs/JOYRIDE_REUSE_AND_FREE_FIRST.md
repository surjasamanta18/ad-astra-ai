# Joyride reuse and free-first Ad Astra decision

Audit date: 2026-12-19

## Decision

Ad Astra remains free-first and must not require ChatGPT Pro, a Skydive entitlement, or a paid API subscription for its core local features. Joyride is an upstream reference and a source of MIT-licensed Android code; it is not a free AI backend.

Do not transplant Joyride's Skydive authentication/signaling/session stack as a required Ad Astra dependency. Keep any future Skydive integration isolated and optional, and only enable it where the account is eligible and the service officially supports the client.

## Verified Joyride constraints

Repository: https://github.com/fundotinc/joyride

- Joyride is described by its README as an experimental Android port of OpenAI Skydive.
- Its README says access to OpenAI Skydive is required and currently identifies ChatGPT Pro users in supported regions as eligible.
- Its README requires an ARM64 device running Android 13 or later.
- The inspected app Gradle configuration sets minSdk 33, compileSdk 37, targetSdk 37, and ARM64-only ABI filtering.
- Its development instructions require JDK 21, Android SDK 37 / Build Tools 37, and Node 24+.
- During a session, Joyride shares screen content and microphone audio with OpenAI.
- The repository is MIT-licensed. Preserve its copyright and licence notice for any reused code.
- The inspected Skydive signaling source still labels its platform as a macOS evaluation prototype and contains a TODO about switching to Android when Android offers are supported. Treat this as experimental, not a stable public Android API.

Official availability reference: https://openai.com/index/meet-skydive/

## Ad Astra compatibility

Ad Astra's current Android app configuration uses minSdk 26 (Android 8.0), compileSdk 35, targetSdk 35, and Java/Kotlin 17. The target Vivo 1901 runs Android 11 (API 30).

Therefore:
- The unmodified Joyride APK and complete app module are not compatible with the target device.
- Lowering Joyride's minSdk number alone is not a valid compatibility fix; API usage and dependencies must be audited and tested.
- Copying Joyride's entire app would also replace or conflict with Ad Astra's existing app identity, UI, provider architecture, database, wake-word service, and permission flows.
- The existing Ad Astra Freefall-derived HUD/ink source ports are reusable foundations, but are not yet connected to a live overlay lifecycle.

## Free-first product boundary

Keep these as separate capabilities:

1. **Local/device features:** wake-word detection, existing on-device command handling, explicit accessibility actions, overlay rendering, user-controlled stop/pause, and local storage. These should not require a cloud AI subscription.
2. **Bring-your-own-provider AI:** existing OpenAI-compatible, Gemini, and Groq provider settings. Cloud inference may have provider quotas, pricing, or free-tier limits; do not promise unlimited free use.
3. **Optional Skydive mode:** disabled by default, isolated from the default assistant, and never presented as required for Ad Astra. It may require a paid/eligible ChatGPT account and supported service access.

Do not label the whole assistant "fully offline" or "unlimited free": cloud model inference is not local, and this app's current local speech/wake-word components do not constitute a general-purpose local LLM.

## Integration sequence

1. Keep the existing Ad Astra app and Android 11 minimum intact.
2. Complete and test the existing floating HUD/ink overlay lifecycle using Ad Astra-owned models and explicit user permission.
3. Verify voice session start/stop, foreground notification controls, and overlay cleanup.
4. Run unit tests, lint, debug APK build, APK compatibility/signature checks, and upload the verified APK artifact.
5. Test on the Vivo Android 11 device before claiming device qualification.
6. Consider optional Joyride/Skydive-specific code only after a separate compatibility and eligibility review.

## Safety and privacy requirements

- Never start screen or microphone streaming silently.
- Require an explicit user action and Android's system permission for screen capture.
- Keep a visible active-session indicator and a reliable stop control.
- Exclude sensitive contexts before screen content is shared.
- Keep consequential actions confirmation-gated.
- Do not transplant Joyride's remote session or action code without a separate security review.
