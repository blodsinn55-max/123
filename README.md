# Immortal Snail

A server-side Fabric mod for Minecraft Java 1.21.1.

## Version 0.2.0 prototype

- Adds the /immortalsnail summon command.
- Spawns a baby armadillo with the hidden command tag immortal_snail.
- Only that tagged armadillo is invulnerable and uses Minecraft's normal navigation/pathfinding.
- Targets only players whose game mode is Survival.
- Sinks downward while touching water, so it does not remain trapped on the surface.
- Chase speed reduced from 1.15 to 0.85.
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

This is an early prototype. It does not break blocks, climb walls, or crawl on ceilings. The model is still the vanilla baby armadillo.
