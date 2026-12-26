# Stage 1 — Stalker AI (development)

Base: `stalkermod-1.5.0-dev-source.zip`.

## Changes in `StalkerEntity.java`

- Added short-term memory of the last position where the stalker had line of sight to its target.
- During CHASE, the stalker now follows the last observed position when the player breaks line of sight, rather than continuously pathing to the player's hidden live position.
- The stalker abandons the chase after 100 consecutive ticks without seeing the target (about 5 seconds at 20 TPS).
- Repathing is throttled to every 10 ticks rather than recalculating every 5 ticks.
- Crawling direction is based on the actual pursuit destination.
- Block smashing, heartbeat/darkness effects, and the finishing hit now require line of sight, preventing those chase actions through walls.
- Switching modes clears stale navigation and pursuit-memory counters.
- A creative-mode victim is no longer retained as a CHASE target.

## Validation

- Source diff checked against 1.5.0: only `StalkerEntity.java` changed for this stage, plus this changelog.
- JSON resources are checked separately during archive validation.
- No Gradle executable or Gradle wrapper is available in this environment, so Forge compilation and in-game tests were not run.
- This is a development source archive, not a release JAR.

## In-game cases still required

1. Break line of sight behind a wall/corner and verify the stalker searches the last seen position.
2. Stay hidden longer than 5 seconds and verify it gives up cleanly.
3. Verify it does not damage, apply darkness, or break blocks through walls.
4. Test doors, low ceilings/crawl transitions, multiplayer, and boss mode to ensure the CHASE changes do not affect other modes.
