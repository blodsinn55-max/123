# Immortal Snail

A server-side Fabric mod for Minecraft Java 1.21.1.

## Version 0.6.1

- Adds the /immortalsnail summon command.
- Spawns a baby armadillo with the hidden command tag immortal_snail.
- Only that tagged armadillo is invulnerable and uses the custom ImmortalSnailGoal.
- Targets only players whose game mode is Survival.
- The tagged snail's vanilla movement and target goals are cleared from MobEntity AI before its goal selector ticks. Untagged armadillos keep their normal AI.
- Replaces only the tagged snail's navigation with Minecraft's SpiderNavigation.
- Raises only the tagged snail's follow range to 32 before SpiderNavigation is created and increases its node-search budget slightly.
- Repath checks run twice as often when the target is at least 4 blocks above the snail.
- Uses SpiderNavigation.startMovingTo rather than manually stopping when no complete ground path exists. This preserves SpiderNavigation's built-in fallback: it remembers the target block and uses its move control to continue climbing toward it when ordinary pathfinding cannot return a complete path.
- The snail reports climbing while touching a wall and uses a vertical movement assist; its normal jump controller is disabled.
- Keeps the expanded contact check and vanilla pathfinding.
- Block breaking begins after 1 second without horizontal progress when the path is incomplete, and the block-break cooldown is also 1 second. Block breaking is suppressed while the snail is touching or climbing a wall.
- Suitable obstructions can be broken. Blocks with block entities, fluids, ores, ancient debris, command/structure blocks, portals, bedrock and barriers are excluded.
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

Wall climbing is still an experimental behavior and the model does not rotate to match a spider's climbing pose. Ceiling crawling is not implemented.
