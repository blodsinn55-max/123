# Immortal Snail

A server-side Fabric mod for Minecraft Java 1.21.1.

## Version 0.8.0

- Adds the /immortalsnail summon command.
- Spawns a baby armadillo with the hidden command tag immortal_snail.
- Only that tagged armadillo is invulnerable and uses the custom ImmortalSnailGoal.
- Targets only players whose game mode is Survival.
- The tagged snail's vanilla movement and target goals are cleared from MobEntity AI before its goal selector ticks. Untagged armadillos keep their normal AI.
- Replaces only the tagged snail's navigation with Minecraft's SpiderNavigation as a fallback.
- Uses a dedicated 3D A* pathfinder as the primary movement planner instead of relying on SpiderNavigation's direct no-path fallback.
- The planner models supported ground positions and all four wall faces as separate movement states.
- Wall routes can climb vertically, move sideways along a wall, turn around corners, and transition diagonally onto an upper ledge/platform.
- Candidate waypoints are checked against the snail's collision box and actual world support. The search is bounded and limited to avoid unbounded server work.
- The route is recalculated when the target changes block position, the route ends, or the snail stops making progress.
- SpiderNavigation remains available as a fallback if no supported custom route can be found.
- The snail uses a vertical movement assist while following wall and ledge waypoints; its normal jump controller is disabled.
- Keeps the expanded contact check and water movement that follows the current path node.
- Block breaking begins after 1 second without progress when the custom route cannot be found, and the block-break cooldown is also 1 second.
- Suitable obstructions can be broken. Blocks with block entities, fluids, ores, ancient debris, command/structure blocks, portals, bedrock and barriers are excluded.
- No custom name or nametag.

## Install

Put the built JAR in the server's mods folder. The server needs Fabric Loader, Fabric API, and Java 21. Clients should not need this mod.

For singleplayer testing, the mod must also be in the local instance's mods folder because singleplayer runs an integrated server.

## Command

Run /immortalsnail summon as a player.

## Build

Run gradle build with Gradle 8.10.2 and Java 21. The JAR is created in build/libs/.

## Current limitations

Wall climbing is still an experimental behavior. The planner is designed for ordinary solid blocks and supported surfaces; unusual collision shapes, fluids, very complex overhangs, and unloaded terrain can still require the SpiderNavigation fallback. The model does not rotate to match a spider's climbing pose. Ceiling crawling is not implemented.
