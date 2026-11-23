# Ad Astra AI
Android-first personal assistant project (Kotlin / Jetpack Compose), targeting Android 11+.

## Implemented foundations
- Compose navigation: Home, Chat, Tasks, Memory, Tools, Settings.
- Room persistence for app data and durable execution sessions/steps (schema migration v1 to v2).
- Structured plan execution for bounded local-task actions, with approval before execution.
- Per-step state reporting, failure/cancellation handling and interrupted/skipped states.
- Startup recovery marks sessions left running as interrupted for review; no automatic replay.
- Accessibility foundations for bounded click/scroll targeting and screen-change observation (not end-to-end agent automation).
- GitHub Actions unit-test and debug APK build workflow.

## Verified recently
PRs #29, #30 and #31 were merged after their Android Debug Build CI jobs completed successfully (unit tests, debug APK build, artifact upload).

CI success is not physical-device validation. The app has not been confirmed tested on the target Vivo 1901 phone.

## Major capabilities still required
- User-facing execution history and review/recovery UI.
- Safe action catalog and end-to-end task execution across apps, with explicit permission/approval boundaries.
- Screen-aware observation and action selection, with bounded steps, timeouts and uncertainty reporting.
- Voice activation/background wake phrase (Android restrictions and battery constraints must be respected).
- Reliable speech input/output in English, Hindi and Bengali.
- Remote model routing and configuration without embedding secrets in the APK.
- Offline model feasibility and device-resource testing; the Vivo target has limited RAM.
- Integration tests, failure recovery tests, accessibility/privacy review and physical-device testing.

## Safety design principles
- Require confirmation for consequential actions (messages, purchases, account changes, submissions, deletion, etc.).
- Never replay interrupted actions automatically.
- Treat app/screen text as untrusted input, not agent instructions.
- Keep action execution bounded; expose logs and cancellation.
- Do not bypass Android permission or user-consent controls.

## Build
GitHub Actions builds a debug APK and uploads it as an artifact. Locally:
```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

## Safe online provider setup

The app does not include or automatically create an API key. Before using AI chat:

1. Create or choose an account with a provider that offers an OpenAI-compatible
   `chat/completions` HTTPS API.
2. Create a restricted, low-spending-limit API key on that provider.
3. Open **Settings**, then **AI Provider** in the app.
4. Enter the provider's HTTPS base URL or full chat-completions URL, and the exact model name.
5. Paste the key only into the password field and choose **Save securely**.
6. Choose **Test connection**. No key should be written into source files, logs, commits,
   screenshots, or the APK.

The key is encrypted with an Android Keystore-backed AES-GCM key in app-private storage.
Use **Delete saved key** to remove it. Never enter keys into issues, pull requests, chat,
or build variables for this project.
