# STALKER: The Watcher 1.5.0 — audit notes

## Scope reviewed

All eight Java source files were read: `StalkerEntity`, `Ritual`, `Haunting`, `ClientSetup`, `StalkerMod`, `Jumpscare`, `SealItem`, and `HutFeature`. Resource JSON files were parsed for syntax validity.

## Changes made

- `Haunting`: added a two-minute per-player cooldown after a successful appearance; clear transient ambience/footstep/knock state on logout, death, dimension change and server stop; avoid checking unloaded chunks for tree/watch spawn candidates; validate full four-block standing clearance and entity collision; return spawn success accurately so failed spawns are not reported as successful.
- `HutFeature`: added a preflight check that rejects placements which would overwrite block entities or solid terrain/player builds in the cabin's interior volume. Leaves and replaceable plants may be cleared.
- `Jumpscare`: added a common-config toggle and a client-side trigger cooldown to avoid repeated full-screen flashes.
- `SealItem`: returns a client-side success result without running server logic; invalid server contexts return `PASS`.
- `Ritual`: throttle repeated boss spawn searches, require candidate chunks to be loaded, and validate world-border/collision conditions. Restart behavior remains a safe abort with seal refund, not fight resumption.
- `StalkerMod`, `mods.toml`, `build.gradle`: version bumped to 1.5.0 and `jumpscare` config option added.
- README and CI workflow updated; CI validates JSON resources after the Gradle build.

## Architecture decisions

- `SynchedEntityData` is the correct vanilla mechanism for synchronizing entity mode/flags. A custom packet channel is not automatically necessary; add one only for client-only events that cannot be represented by entity data or ordinary synced sounds.
- `SavedData` exists in `Ritual`. The current persistence strategy stores banishment and ritual center, then aborts/refunds if the server restarts mid-fight. It deliberately does not claim to resume a boss entity that is not saved.
- `ClientSetup` was reviewed. The current model's bone names (`arm_r`, `forearm_r`, `hand_r`) match the renderer's WINDOW-mode selection, so no behavior change was justified there.
- `StalkerEntity` was reviewed; its mode/stun/crawl values use `SynchedEntityData`. Existing gameplay code still requires in-game validation.

## Validation status

- ZIP extraction: passed.
- All resource JSON: parsed successfully.
- Java delimiter sanity check: balanced braces and parentheses in all source files.
- Gradle compile: NOT RUN. The environment has no Gradle installation and the source archive has no Gradle wrapper.
- Client/server runtime, multiplayer, worldgen and gameplay tests: NOT RUN.

This is a development source archive, not a verified release JAR. Build with JDK 17 and Gradle 8.8, then test in a disposable world before using it in an existing save.
