# Ad Astra execution pipeline

## Current verified boundary
- AI chat and plan text are separate from action execution.
- Plans are proposals; model output must never directly invoke Android actions.
- The dispatcher supports a narrow action set. Local-task persistence is proposed in PR #9 and must be verified before merge.
- Device automation and screen observation are not currently implemented.

## Target flow
1. User describes a goal in chat or voice.
2. The configured model returns structured plan data (summary + ordered steps + typed action identifiers), not executable code.
3. Parse and validate the response strictly; reject unknown actions, malformed data, duplicate IDs, empty plans, or oversized fields.
4. Show a plan preview and per-action explanation. Require explicit approval for external, privileged, or sensitive actions.
5. Execute only registered adapters. Each adapter checks its own Android permissions and policy immediately before acting.
6. Record action state/results locally (queued, awaiting approval, running, verifying, completed, failed/cancelled).
7. Verify each result from observable evidence; do not treat an intent launch or model claim as success.
8. Provide stop/cancel and error recovery; never retry consequential actions automatically without a safe idempotency strategy.

## First implementation scope
- Add a typed structured-plan parser and validation tests.
- Connect approved task_manager steps to Room task persistence.
- Add a pending-approval state and UI for actions that need confirmation.
- Keep unsupported adapters unavailable (screen observation, broad app control, calls/messages, file access) until their permissions, risk controls, and tests are implemented.

## Safety and privacy requirements
- No arbitrary shell/code execution from model output.
- No hidden or unattended access to the screen or other apps.
- User-granted Android permissions and clearly disclosed accessibility/screen-capture scopes only.
- Confirmation before sending communications, purchases, deleting data, changing settings, or other consequential actions.
- Protect credentials and minimize retained screen/text data.
- Test unit and integration behavior in CI, then install and verify on the target device; CI alone is not device verification.
