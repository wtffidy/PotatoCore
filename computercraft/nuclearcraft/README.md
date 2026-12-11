# PotatoCore NuclearCraft ComputerCraft

Remote NuclearCraft: Neoteric fission reactor dashboard and local heat safety watcher using Ender Modems.

## Hardware

### Reactor computer
- Place a ComputerCraft computer against the NuclearCraft reactor controller so it exposes the `nc_fission_reactor` peripheral.
- Attach an Ender Modem to any side of that computer. The program auto-detects a wireless modem; it does not assume top, left, or right. The Ender Modem on top is found automatically.

### Monitor computer
- Attach a second ComputerCraft computer to an Ender Modem.
- Attach a Monitor to that computer.
- The Ender Modem on this computer must be on the same modem channel network as the reactor computer's Ender Modem.

## Install on BOTH computers

Run the following commands in the CraftOS terminal on the reactor computer, then repeat them on the monitor computer:

```text
delete reactor.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/nuclearcraft/reactor.lua reactor.lua
delete safety.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/nuclearcraft/safety.lua safety.lua
delete monitor.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/nuclearcraft/monitor.lua monitor.lua
delete startup.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/nuclearcraft/startup.lua startup.lua
```

Then run this on **both** computers:

```text
startup
```

The same startup file detects the role automatically:
- A computer that sees `nc_fission_reactor` runs the broadcaster and local safety watcher.
- A computer without that reactor peripheral runs the monitor receiver.

Both computers will automatically start the correct program after reboot.

## Default heat limits

| Setting | Heat |
|---|---:|
| Warning | 288,000 (60% of 480,000) |
| Shutdown request | 336,000 (70% of 480,000) |
| Display capacity | 480,000 |

Change the constants near the top of `reactor.lua`, `safety.lua`, and `monitor.lua` together if your reactor has a different capacity or you want different thresholds.

## Network

- Both computers use modem channel `48112`.
- A wireless modem is auto-detected with `peripheral.find("modem", filter)` and `isWireless()`; no side name is hardcoded.
- Ender Modems use the standard modem API and can communicate across dimensions. The monitor computer opens channel 48112 and receives periodic telemetry packets.

## Safety behavior

- The watcher runs on the computer connected directly to the reactor controller, so it does not depend on the remote monitor computer or modem link.
- It checks `getHeatStored()` every 0.1 seconds.
- At 288,000 heat it logs a warning.
- At 336,000 heat it calls `disableReactor()` once and records that a shutdown was requested.
- It never calls `enableReactor()` and never automatically restarts the reactor.
- NuclearCraft's reactivity ramp logic can delay the actual stop after `disableReactor()`. This is not a substitute for an independent redstone shutdown or conservative reactor design. Keep the reactor attended during initial tests and verify that heat generation actually falls.

The monitor shows stored heat from `getHeatStored()`, heat generation from `getHeat()`, and cooling from `getCooling()`. Net heat change is calculated as generation plus cooling because the mod reports cooling as a negative value.
