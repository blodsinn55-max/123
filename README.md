# Immortal Snail – Version A

A server-side Fabric mod for Minecraft Java 1.21.1.

## Version A prototype

- Uses a tagged baby armadillo as the snail. No custom client entity or resource pack is required.
- The server controls targeting, surface navigation, climbing state, block breaking, and catch-up teleports.
- Uses a custom 3D A* surface graph for floors, walls, and ceilings.
- A* nodes require a solid supporting block and enough collision-free space for the armadillo.
- Surface transitions are checked between waypoints so the pathfinder cannot simply cut through solid corners.
- The tagged snail targets the nearest eligible Survival player and rechecks the nearest player every 10 ticks.
- When it catches a player, that player is killed, but the snail remains alive and immediately selects the next nearest eligible player.
- The snail can switch targets during a chase if another eligible player becomes closer.
- If it remains stuck for long enough and is far behind, it searches for a safe position near the target before teleporting.
- Untagged armadillos keep their normal vanilla behavior.

## Install

Put the built JAR in the server's mods folder. The server needs Fabric Loader, Fabric API, and Java 21. Clients should not need this mod.

For singleplayer testing, the mod must also be in the local instance's mods folder because singleplayer runs an integrated server.

## Command

Run `/immortalsnail summon` as a player.

## Test status

A successful GitHub Actions build confirms compilation, not in-game behavior. Test wall climbing, corners, ceilings, water exits, and narrow passages in-game before treating the AI as finished.
