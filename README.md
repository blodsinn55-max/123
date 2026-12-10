# Immortal Snail

A server-side Fabric mod for Minecraft Java 1.21.1.

## Current prototype
- Adds the /immortalsnail summon command.
- Spawns a baby armadillo with the hidden command tag immortal_snail.
- Only that tagged armadillo is invulnerable and uses Minecraft's normal navigation/pathfinding to chase the nearest player.
- On physical contact, it kills the player and removes itself.
- No custom name or nametag.
- No client-side entrypoint; intended to run on the server.

## Install
Put the built JAR in the server's mods folder. The server needs Fabric Loader, Fabric API, and Java 21. Clients should not need this mod.

## Command
Run /immortalsnail summon as a player.

## Build
Run gradle build with Gradle 8.10.2 and Java 21. The JAR is created in build/libs/.

## Current limitations
This is an early prototype. It does not break blocks, and the model is still the vanilla baby armadillo.
