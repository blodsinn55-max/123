# Immortal Snail

A server-side Fabric mod for Minecraft Java 1.21.1.

## Version 0.3.0

- Adds the /immortalsnail summon command.
- Spawns a baby armadillo with the hidden command tag immortal_snail.
- Only that tagged armadillo is invulnerable and uses Minecraft's normal navigation/pathfinding on land.
- Targets only players whose game mode is Survival.
- Improved water movement: the snail actively swims toward its target instead of trying to sink to the floor.
- When navigation cannot find a complete path, the snail checks directly ahead and breaks one nearby, suitable obstruction.
- Block breaking is limited to blocks with hardness 0–4.5. Blocks with block entities, fluids, ores, ancient debris, command/structure blocks, portals, bedrock and barriers are excluded.
- Only one block is broken per 30 ticks.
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

This is an early prototype. It does not climb walls or crawl on ceilings. The model is still the vanilla baby armadillo. Block breaking is deliberately restricted to nearby obstructions with low hardness.
