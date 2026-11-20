# Ad Astra architecture

## Layers
- Compose Android UI
- Local Room database and repository
- Agent planning contracts and central policy
- Tool adapters (future, registered and permission-gated)
- Optional online AI provider (not connected yet)

## Safety and permissions
- Plans should be previewed before executing consequential steps.
- Tool adapters must check AgentPolicy and permission state.
- Accessibility/UI automation is intentionally not enabled by this stage.
- API credentials must not be committed; future credential storage will use Android secure storage.
- Memory entries are local and user-deletable in the prototype.

## Current limitation
This release is a local prototype: there is no live LLM, remote backend, browser tool, autonomous phone control, or wake-word service.

## Independent implementation review

### Platform
- `minSdk 26` supports Android 8 and newer; Android 11 (API 30) is not blocked by a higher minimum SDK.
- Java and Kotlin targets are set to JVM 17. Gradle 8.9 with AGP 8.7.3 is the intended build toolchain.
- Microphone access is runtime-gated, TTS is local to Android, and the app disables cleartext network traffic. No Accessibility, Device Admin, notification-listener, or phone-control capability is declared.

### Data and privacy
- Chat, tasks, and memories remain in a local Room database. They are not encrypted by Room; Android OS security and full-disk/file-based encryption protect data only as allowed by device settings and app boundaries.
- Data should be treated as sensitive on a shared or compromised device. A future encrypted store or Android Keystore-backed design should be added before storing credentials or secrets.
- API credentials must remain outside source control and should use the Android Keystore or a backend-held secret, not local plaintext settings.

### Agent boundaries
- `AgentPolicy` is an explicit allow/deny boundary, but it is contract-only until real tool adapters exist.
- Unknown tools and malformed plans are rejected. Consequential tools require explicit approval in the current policy.
- File, web, and Android automation adapters must enforce least privilege, preview changes, time out requests, and be revocable from Settings before activation.

### Speech and background work
- Speech recognition uses the Android runtime permission and a system recognizer intent. It depends on an available recognizer and network availability may vary by provider.
- TTS is initialized by Android and should be feature-detected rather than assumed.
- Wake-word and continuous background listening are not implemented because Android 11 background limits, microphone privacy, battery use, OEM restrictions, and Foreground Service constraints require a dedicated, tested design.
- This prototype must not claim always-on listening or autonomous phone control.

### Online/offline roadmap
1. Keep local Room and UI behavior fully functional offline.
2. Add a provider abstraction and opt-in settings, with credentials held securely and no secrets in APK resources or source.
3. Add server-issued streaming responses or a narrowly scoped provider adapter, with request limits and cancellation.
4. Add read-only local tools first; require per-action approval for writes or external side effects.
5. Add persisted task state, bounded retries, and user-visible verification for agent steps.
6. Add offline model support only after memory, storage, and model-size budgets are measured on a representative device.
