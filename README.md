# Ad Astra AI
Android-first personal assistant project (Kotlin / Jetpack Compose).

## Implemented stage
- Compose navigation: Home, Chat, Tasks, Memory, Tools, Settings.
- Room database for local messages, tasks and memory notes.
- Local repository CRUD flows.
- Speech-recognition intent launcher with permission request.
- Planning models and a central policy gate (contracts only).

## Not yet implemented
Remote AI provider, tool execution, wake phrase/background operation, Accessibility actions, credential configuration, online research, offline model.

## Build
GitHub Actions builds a debug APK and uploads it as an artifact. Review permissions before enabling automation integrations.

Use the Gradle wrapper locally:
```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```
