# Background Agent Handoff — implementation boundary

## What this change provides

- A command can be persisted to the local conversation before background work is scheduled.
- A unique WorkManager request owns processing independently of an Activity lifecycle.
- Work waits for a network connection and can be retried after transient failures or process death.
- A notification reports queued, working, completed, or attention-needed status.
- The worker reuses the existing provider/repository path and does not duplicate the user transcript.

## Safety and current scope

This worker currently performs the existing AI chat request only. It does not grant new phone permissions, automate other apps, send messages, make purchases, or execute arbitrary model-generated actions. Those actions still need a separate approved capability and explicit confirmation.

## Not yet connected

The wake-word detector still only reports detection. A later integration must:
1. stop/release passive wake-word audio capture before opening command capture;
2. capture and transcribe one command in a dedicated visible listening session;
3. call `AstraBackgroundAgent.enqueue(context, transcript)`;
4. finish the listening Activity immediately after enqueue succeeds, revealing the previous app;
5. use a notification tap as the fallback when Android blocks an Activity launch from the background.

Do not claim the end-to-end wake-word-to-agent flow is complete until those steps are implemented and tested on Android 11 and a current Android release.

## Platform constraints

Android may block an Activity launch from a background service. The implementation must never rely on an unconditional overlay or hidden full-screen launch. The microphone must remain visibly disclosed while active, and passive wake-word detection must not hold audio focus unnecessarily.
