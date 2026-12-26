# Stage 1 — navigation edge-case correction

Base: `stalkermod-1.5.0-stage1-ai-nav-dev.zip`.

## Changes

- Fixed a recovery-counter flaw in `StalkerEntity.monitorNavigationProgress`.
- The previous implementation reset the retry counter whenever navigation reported `isDone()`. A route rejected immediately by pathfinding could therefore clear the counter before three failed recovery attempts were reached.
- Navigation completion is now treated as success only when the stalker is within 1.5 blocks of its current destination.
- A completed/rejected route while still far from the destination contributes to the bounded no-progress recovery window.
- Actual movement resets the retry counter. Reaching the last-known search position also resets it.
- No teleport fallback was added. Boss-mode code and the boss combat loop were not modified in this step.

## Validation

- JSON resources parsed successfully.
- Java brace-balance sanity check passed.
- Source-level check confirms the chase loop calls the destination-aware monitor.
- Forge/GeckoLib compilation and Minecraft runtime tests were not run. Door and corner behavior still requires in-game verification.
