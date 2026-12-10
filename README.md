# Immortal Snail

A server-side Fabric mod for Minecraft Java 1.21.1.

## Version 0.6.0

- Adds the /immortalsnail summon command.
- Spawns a baby armadillo with the hidden command tag immortal_snail.
- Only that tagged armadillo is invulnerable and uses the custom ImmortalSnailGoal.
- Targets only players whose game mode is Survival.
- The tagged snail's vanilla movement and target goals are cleared from MobEntity AI before its goal selector ticks. Untagged armadillos keep their normal AI.
- Replaces only the tagged snail's navigation with Minecraft's SpiderNavigation and reports climbing while touching a wall.
- Disables the normal jump controller for the tagged snail, so pathfinding attempts to jump are replaced by the wall-climb movement assist.
- Keeps the expanded contact check and vanilla pathfinding.
- Block breaking now begins after 1 second without horizontal progress when the path is incomplete, and the block-break cooldown is also 1 second.
- When a suitable obstruction directly blocks the snail's way, it can break one nearby block. Blocks with block entities, fluids, ores, ancient debris, command/structure blocks, portals, bedrock and barriers are excluded.
- Improved water movement follows the current path node.
- No custom name or nametag.
- No client-side entrypoint; intended to run on the server.

## Install

Put the built JAR in the server's mods folder. The server needs Fabric Loader, Fabric API, and Java 21. Clients should not need this mod.

For singleplayer testing, the mod must also be in the local instance's mods folder because singleplayer runs an integrated server.

## Command

Run /immortalsnail summon as a player.

## Build

Run gradle build with Gradle 8.10.2 and Java 21. The JAR is created in build/libs/.

## Current limitations

Wall climbing is an experimental first pass; the model does not rotate to match a spider's climbing pose. Ceiling crawling is not implemented.
