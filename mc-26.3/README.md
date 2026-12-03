# PotatoCraft 26.3

A client-side-only Minecraft utility mod targeting:

- Minecraft 26.3
- Minecraft Forge 66.1.9
- Java 25
- ForgeGradle 7
- Gradle 9.9.2

This project is intentionally isolated from the original PotatoCore 1.20.1 / Forge 47.4.28 build. It has its own Gradle project, source tree, resource metadata, launcher build script, and CI workflow.

## Build on Windows

Run:

    build.bat

The script locates an installed Java 25 JDK or downloads Eclipse Temurin 25, then downloads Gradle 9.9.2 when it is not already installed. The resulting mod JAR is written to:

    build\libs\PotatoCraft-26.3-0.1.0.jar

To build manually with Java 25 and Gradle 9.9.2:

    gradle clean build --no-daemon

## Client-only policy

PotatoCraft does not register blocks, items, entities, recipes, dimensions, world generation, or server-side gameplay systems. It runs its automation through vanilla client key mappings and normal client input handling. The Forge dependency is marked client-side in mods.toml.

Client automation is not a way around server rules. Server plugins can still reject, rate-limit, or detect automated actions. Use the macro and click rates permitted by the server.

## Current features

- Independent left- and right-click automation with configurable intervals.
- Editable action-sequence macros with timed movement and jump holds, timed sprint and sneak, and attack, use, drop, and offhand taps.
- Macro looping and a global emergency stop.
- Toggle sprint and toggle sneak.
- HUD with coordinates, facing direction, active automation state, macro state, and low-durability warnings.
- Copy coordinates to the system clipboard.
- A local properties file for click rates, HUD visibility, durability warnings, and macro sequences.

## Configuration

After the first launch, edit:

    config\potatocraft-client.properties

Macro sequences use comma-separated ACTION:MILLISECONDS entries. Example:

    macroSequence=ATTACK:150,WAIT:350,USE:150,WAIT:500

Supported actions are ATTACK, USE, JUMP, FORWARD, BACK, LEFT, RIGHT, SPRINT, SNEAK, DROP, OFFHAND, and WAIT. JUMP, movement, sprint, and sneak are held for the requested duration; ATTACK, USE, DROP, and OFFHAND are tapped, then wait for the requested duration. Delays are clamped to safe bounds. The emergency-stop key immediately disables click automation and stops a running macro.

Key mappings are configurable in Minecraft's Controls menu under the PotatoCraft category.

## Planned modules

The 26.3 edition is intended to grow beyond this initial slice. Follow-up modules include a profile editor, macro recording, inventory helpers, auto-fishing, auto-tool selection, richer HUD widgets, potion timers, and per-server profiles. These will be added only when their client APIs and interactions can be verified against Forge 66.1.9.
