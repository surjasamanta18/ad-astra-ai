# Durable task execution and recovery (PR #27 design)

## Goal
Persist the approved local-task execution state so the UI can report progress after process death or app restart. This is a reliability milestone, not unrestricted automation.

## Data model proposal
Add a Room entity for execution sessions:
- Stable session ID and plan summary
- Creation/update timestamps
- Overall state: awaiting approval, running, completed, failed, cancelled, interrupted
- Approved flag and timestamp (approval is never inferred)
- Step ordinal, stable step ID, title, status, detail, timestamps
- Failure detail, kept concise and sanitized

Keep task execution history separate from user-facing task CRUD. Avoid storing secrets or screen contents.

## Execution lifecycle
1. Parse and validate the bounded plan.
2. Persist a session and all steps as pending.
3. Require explicit approval; persist approval and its timestamp.
4. Mark one step running before invoking its fixed action.
5. Persist completion/failure immediately after the action returns.
6. Stop on first failure; mark remaining steps skipped.
7. Propagate coroutine cancellation. On next startup, mark previously running sessions interrupted, not completed.
8. Offer explicit resume only for safe, idempotent steps. Local task creation must avoid duplicates via a stable step/action idempotency key.

## Safety and integrity
- Only fixed, allow-listed action kinds; no model-generated executable code.
- Permission and approval checks remain in the execution path.
- Never treat a UI fingerprint or a stored record as proof that a real-world action succeeded.
- No silent auto-resume after process death.
- Keep deletion and retention controls available to the user.

## Implementation sequence
- Room schema migration and repository queries.
- Persistence-aware executor with step transition validation.
- UI progress/history and interrupted-state display.
- Unit tests for transitions, failure, cancellation, migration, and idempotency.
- CI build/test; then manual install and validation on the target Android device.

## Acceptance criteria
- A session and step records survive app restart.
- State changes are persisted before and after action execution.
- Failure halts subsequent steps and is recorded.
- Cancellation is not converted into success.
- Interrupted sessions are visibly marked interrupted.
- Resume is explicit and limited to verified idempotent actions.
- CI passes. Device testing is reported separately.
