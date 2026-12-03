# PotatoCraft Fabric 26.3

Client-side macro and quality-of-life edition for:

- Minecraft 26.3
- Fabric Loader 0.20.1
- Fabric API 0.167.0+26.3
- Java 25
- Fabric Loom 1.19-SNAPSHOT
- Gradle 9.8.2

This is a separate Fabric project. It does not share Forge classes, metadata, or Gradle dependencies with `../mc-26.3`.

## Build

Run `build.bat` on Windows. It locates or downloads Eclipse Temurin JDK 25, downloads Gradle 9.8.2 if needed, and builds the mod.

The output JAR is in `build/libs/`.

## Current client features

- Independent left- and right-click automation with separate intervals.
- Timed macros for attack, use, jump, movement, sprint, sneak, drop, offhand, and wait actions.
- Macro looping and emergency stop.
- Toggle sprint and sneak.
- Coordinates, direction, automation status, macro status, and durability warning HUD.
- Copy coordinates to clipboard.
- User-configurable Minecraft controls.

## Client-only

The Fabric mod metadata uses the client environment and a client initializer only. There are no blocks, items, entities, recipes, world generation, or server entrypoints. It uses normal client input APIs; it does not bypass server plugin restrictions or server-side validation.

## Configuration

After first launch, edit `config/potatocraft-fabric-client.properties`.

Macro entries are comma-separated `ACTION:MILLISECONDS` values. For example:

    macroSequence=FORWARD:1200,ATTACK:100,WAIT:500,USE:150

Movement, jump, sprint, and sneak actions are held for their duration. Attack, use, drop, and offhand are taps followed by the specified delay. Delays and macro lengths are clamped to safe bounds.
