# Stage 1 — navigation follow-up

Base: `stalkermod-1.5.0-stage1-ai-dev.zip`.

## Changes

- Added progress monitoring during CHASE. An active path with less than 0.2 blocks of movement over 40 ticks is treated as stuck.
- Recovery stops the stale path and allows the normal chase loop to request a fresh path.
- Recovery is bounded to three attempts; if the stalker repeatedly cannot move, the encounter ends cleanly instead of teleporting or destroying arbitrary blocks.
- Reset navigation recovery state on mode changes and when movement resumes.
- Corrected the standing-clearance collision box to test the full registered 0.7 × 3.8 standing volume from the entity's feet. The previous box started 1.05 blocks above the feet and could miss collisions around the lower body.

## Validation limits

- Source-level checks and archive integrity checks only.
- Forge/GeckoLib compilation and in-game pathfinding tests were not run in this environment.
- Door opening still relies on `GroundPathNavigation#setCanOpenDoors(true)` and the registered `OpenDoorGoal`; it must be tested in a real world, including iron doors and modded doors.
