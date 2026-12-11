# PotatoCore NuclearCraft ComputerCraft

ComputerCraft monitor and independent heat watcher for the NuclearCraft: Neoteric solid fission reactor peripheral.

## Hardware

- One ComputerCraft computer.
- A monitor attached directly or through a wired modem network.
- The reactor exposed to the computer as peripheral type `nc_fission_reactor`.
- Keep the computer and reactor chunk-loaded. The watcher cannot protect an unloaded reactor or a computer that is off.

## Install

Run these commands on the ComputerCraft computer. They download the programs into the computer root so the startup file can launch them:

```text
delete reactor.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/nuclearcraft/reactor.lua reactor.lua
delete safety.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/nuclearcraft/safety.lua safety.lua
delete startup.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/nuclearcraft/startup.lua startup.lua
```

Then run:

```text
startup
```

The programs start automatically after a computer reboot. To run them manually without rebooting, use `startup`.

## Default heat limits

| Setting | Heat |
|---|---:|
| Warning | 288,000 (60% of 480,000) |
| Shutdown request | 336,000 (70% of 480,000) |
| Display capacity | 480,000 |

Edit the matching constants near the top of **both** `reactor.lua` and `safety.lua` if your reactor has a different capacity or you want different thresholds.

## Safety behavior

- The safety watcher checks `getHeatStored()` every 0.1 seconds.
- At the warning threshold it writes a warning to `nuclearcraft_safety.log`.
- At the shutdown threshold it calls `disableReactor()` once and records that a shutdown was requested.
- It never calls `enableReactor()` and never automatically restarts the reactor.
- NuclearCraft's reactivity ramp logic can delay the actual stop after `disableReactor()`. Watch the monitor and confirm heat generation/reactivity falls. This is not a substitute for an independent redstone shutdown, conservative reactor design, or remaining nearby during initial testing.

The monitor reports stored heat from `getHeatStored()`, heat generation from `getHeat()`, and cooling from `getCooling()`. Net heat change is calculated as generation plus the cooling value (the mod reports cooling as a negative value).
