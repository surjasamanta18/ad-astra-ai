# Background Agent Handoff

## Implemented flow

1. The visible microphone foreground service detects the local wake phrase.
2. It posts a tappable command-capture notification and attempts to open the private voice-command Activity.
3. If Android permits the Activity launch, the listening UI opens over the previous app. If Android blocks it, the user can tap the notification to open the same UI.
4. The wake-word service stops and releases its recorder; the command Activity then starts Android speech recognition using the persisted English, Hindi, or Bengali selection.
5. The user can speak or type a command. A stable request ID and transcript are saved together to a local Room outbox and chat before WorkManager is enqueued.
6. After enqueue succeeds, the command Activity finishes, revealing the app that was underneath.
7. WorkManager processes the outbox request independently of the Activity, saves one assistant response, and posts a status notification.
8. When command capture exits, passive listening is restarted only if the user left it enabled and microphone permission is still granted. Pending outbox rows are rescheduled when Ad Astra next opens.

## Reliability and privacy boundaries

- WorkManager owns queued work, so Activity destruction does not cancel it. Requests require network connectivity and transient provider/worker failures are retried with a bounded attempt count.
- A stable request ID makes transcript persistence idempotent. The Room outbox and unique WorkManager name let a failed enqueue be retried without inserting another chat message; pending rows are recovered on app startup.
- Speech recognition receives the selected Android locale. The default maps Hindi and Bengali system languages to their Indian locales and otherwise selects English. Speech services can still lack a selected locale; the Activity reports this and keeps typed entry available.
- The service is sticky while the explicit listening preference remains enabled; process recreation may resume the foreground session. Permission revocation clears the preference, and explicit Stop always disables re-arming.
- Passive wake-word detection no longer requests audio focus, so it does not intentionally duck or pause music/media apps.
- The microphone foreground-service notification remains visible while passive detection is active. Command capture is a separate, short-lived session.
- If notifications are disabled, Android may suppress the fallback notification. If background Activity launch is blocked, the user may need to open the notification or launch Ad Astra manually.

## Current agent capability limit

The background worker currently runs the existing AI chat/provider request. It does **not** execute arbitrary phone actions or model-generated plans. Creating local tasks or using accessibility/device actions remains governed by the existing explicit approval and permission checks. Sensitive actions such as messaging, purchases, account changes, and settings changes must not be silently executed.

## Device validation still required

Test wake detection and handoff while YouTube/another app is foregrounded; verify media playback is not ducked, the old recorder is released before speech recognition begins, finishing the voice Activity returns to the previous app, the worker continues after the Activity is closed or the process is recreated, and notifications reflect success/failure. Test on Android 11 and a current Android release because background Activity launch and notification behaviour are OS-controlled.

Unit tests cover locale mapping, recorder-release ordering, rapid duplicate wake callbacks, re-arm policy, duplicate outbox scheduling, queue recovery, and retry limits. They do not prove that a device speech provider supports all three locales or validate real microphone/media behavior; those checks still require physical-device testing.
