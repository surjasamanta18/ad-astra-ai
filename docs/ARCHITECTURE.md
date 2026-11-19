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
