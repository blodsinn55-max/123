# Immortal Snail – Version A

A server-side Fabric mod for Minecraft Java 1.21.1.

## Version A prototype

- Uses a tagged baby armadillo as the snail. No custom client entity or resource pack is required.
- The server controls targeting, navigation, climbing state, lunges, block breaking, and catch-up teleports.
- Uses Minecraft's SpiderNavigation as the movement foundation instead of the previous custom 3D A* pathfinder.
- The tagged snail targets the nearest Survival player.
- The snail can lunge toward a visible target at short range.
- If it remains stuck for long enough and is far behind, it searches for a safe position near the target before teleporting.
- Keeps the limited obstruction breaking behavior from the previous working version.
- Untagged armadillos keep their normal vanilla behavior.

## Install

Put the built JAR in the server's mods folder. The server needs Fabric Loader, Fabric API, and Java 21. Clients should not need this mod.

For singleplayer testing, the mod must also be in the local instance's mods folder because singleplayer runs an integrated server.

## Command

Run `/immortalsnail summon` as a player.

## Note

This is a fresh first prototype of Version A. A successful GitHub build confirms compilation, not in-game behavior. Please test the movement in-game before treating the new AI as finished.
