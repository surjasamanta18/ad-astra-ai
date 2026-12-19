# Ad Astra cross-app voice session

## Current implementation on the Freefall foundations branch

- The existing foreground microphone service remains the owner of the voice-session lifecycle.
- A small, non-touchable Android application overlay can display a visual cursor after the user grants Android overlay permission.
- The cursor is created only after the existing microphone session starts and is removed when that session stops.
- The cursor is hidden while the voice session is paused or stopped.
- Approved accessibility label-click and scroll operations move the visual cursor to the selected target before dispatching the existing Android accessibility action.
- A spoken one-shot screen question (for example, "describe my screen" or "look at my screen and explain the buttons") requests the existing bounded accessibility text summary and sends that text to the configured assistant provider. Editable and password nodes are excluded by the existing accessibility summarizer.
- The screen question is a one-shot request. This change does not start continuous screen capture or continuous screen streaming.

## Existing feature preservation

This work is additive. It does not replace the Room database, provider settings, chat, memory, tasks, activity history, wake-word engine, voice preferences, or existing action confirmation policy.

## Important capability boundary

The cursor is a visual indicator, not an input device. It does not synthesize arbitrary touch events. Existing approved accessibility actions remain the only interaction path, and their current confirmation requirements remain in force.

This is not yet a full Joyride-equivalent autonomous visual agent. Missing capabilities include a robust structured action planner, screen-image understanding, reliable coordinate-based pointer/tap/swipe execution, foreground-app transition handling, and full Android 11/Vivo physical-device qualification. Do not describe those as implemented until separately built and tested.

## Privacy and user control

- Microphone use remains tied to the existing explicit foreground voice session and persistent notification.
- Overlay access is optional and controlled by Android's system setting.
- Screen text is requested only after an explicit spoken screen-understanding command.
- Screen text is bounded and is sent through the user's configured assistant provider for that one request.
- No continuous screen capture, hidden recording, root access, or arbitrary shell execution is introduced.
- The visible notification Stop action remains available.
