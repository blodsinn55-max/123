# Immortal Snail

A server-side Fabric mod for Minecraft Java 1.21.1.

## Version 0.5.0

- Adds the /immortalsnail summon command.
- Spawns a baby armadillo with the hidden command tag immortal_snail.
- Only that tagged armadillo is invulnerable and uses the custom ImmortalSnailGoal.
- The tagged snail's vanilla armadillo Brain and ordinary goal/target selectors are disabled; all untagged armadillos keep their normal AI.
- Targets only players whose game mode is Survival.
- Uses vanilla navigation/pathfinding on land and in water.
- Uses an expanded contact check so the snail does not stop at the edge of the player's block.
- Follows incomplete/partial paths instead of abandoning them.
- If the path is incomplete and the snail has made no progress for 5 seconds, it checks the block directly between itself and its target and can break one nearby, suitable obstruction.
- Adds prototype wall climbing: when the tagged snail collides with a wall and its target/path is higher, it climbs vertically with gravity disabled until it clears the wall.
- Jumping in place does not count as progress while the snail climbs; actual vertical climbing does.
- Block breaking is limited to blocks with hardness 0–4.5. Blocks with block entities, fluids, ores, ancient debris, command/structure blocks, portals, bedrock and barriers are excluded.
- Only one block can be broken per 30 ticks.
- On physical contact, it kills the target and removes itself.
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

Wall climbing is movement-only and the vanilla armadillo model does not rotate to match a spider's climbing pose. Ceiling crawling is not implemented. The model is still the vanilla baby armadillo.
