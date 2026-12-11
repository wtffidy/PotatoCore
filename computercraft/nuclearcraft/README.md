# PotatoCore NuclearCraft ComputerCraft

Remote NuclearCraft: Neoteric fission reactor dashboard with wireless touchscreen controls and a local heat safety watcher.

## Hardware

### Reactor computer
- Place the ComputerCraft computer directly against the **front of the reactor controller**.
- The computer's **back face** must touch the controller. The scripts output redstone on the computer's `back` side to control the reactor.
- Attach an Ender Modem to the computer's **top**. The program auto-detects a wireless modem and does not hardcode a side.
- The computer sees the controller as the `nc_fission_reactor` peripheral.

### Monitor computer
- Attach a second ComputerCraft computer to an Ender Modem.
- Attach a **touch-enabled Monitor** to that computer.
- The Ender Modems must be able to communicate with each other.

## Install on BOTH computers

Run these commands in the CraftOS terminal on the reactor computer, then repeat them on the monitor computer:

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

The shared startup file detects the role automatically:
- The computer attached to the reactor runs telemetry, remote redstone control, and the local safety watcher.
- The monitor computer runs the touchscreen dashboard and sends START/STOP commands over the Ender Modem.

## Monitor controls

- Touch **START REACTOR** to enable the computer's back-side redstone output and clear NuclearCraft's force-shutdown latch.
- Touch **STOP REACTOR** to disable the output and request NuclearCraft shutdown.
- The monitor's **CONTROL STATE** is recalculated from live redstone, FE/t, and steam output on every telemetry update. It never leaves a stale START REQUESTED or STOP REQUESTED message on screen.
- SIGNAL ON / IDLE means the start signal is present but no positive FE/t or steam output is currently being reported; it does not claim the reactor is generating.
- GENERATING POWER and GENERATING STEAM require the corresponding live output rate to be greater than zero.
- START is rejected if stored heat is at or above 288,000 or the reactor is not formed.
- STOP remains available at all times.
- The computer starts with its back-side output OFF. After installation or reboot, use START on the monitor when ready.

## Channels and thresholds

- Telemetry channel: `48112`.
- Remote command channel: `48113`.
- Warning threshold: 60% of the controller's actual heat capacity.
- Emergency shutdown threshold: 70% of the controller's actual heat capacity.
- The controller's `getMaxHeatCapacity()` value is used dynamically, so larger reactors receive proportionally larger thresholds.

To change the limits, update `WARNING_PERCENT` and `SHUTDOWN_PERCENT` near the top of `reactor.lua` and `safety.lua`. The monitor receives the resulting values automatically.

## Safety behavior

- The safety watcher runs locally beside the controller and does not depend on the remote monitor or wireless link.
- It checks `getHeatStored()` every 0.1 seconds.
- At 70% of the actual reactor heat capacity it switches the computer's back-side redstone output OFF and calls `disableReactor()`.
- It never automatically restarts the reactor. After heat falls below the warning threshold, the watcher re-arms for a future trip.
- NuclearCraft's reactivity ramp logic can delay the actual stop after a shutdown request. Confirm that heat generation actually falls. This is not a substitute for conservative reactor design, independent safety measures, or attending the reactor during initial testing.


## Cooldown display

The monitor shows theoretical net heat per tick (`getHeat()` minus `getCooling()`), the measured stored-heat trend in heat units per second, and estimates how long until it falls below the 60% safe-start threshold. This uses actual heat-storage samples rather than theoretical fuel heat generation, because the reactor can continue changing reactivity during shutdown.

NuclearCraft's `getCooling()` returns a positive cooling amount per tick. The reactor subtracts this amount from stored heat. The dashboard displays it as cooling capacity and does not add it to heat generation.

The estimate is only meaningful after several telemetry updates and while the measured heat trend is falling. It is a projection, not a guarantee.
