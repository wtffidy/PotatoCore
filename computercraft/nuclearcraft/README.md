# PotatoCore NuclearCraft ComputerCraft

Remote NuclearCraft: Neoteric fission reactor dashboard with wireless touchscreen controls and a local heat safety watcher.

## Hardware

### Reactor computer
- Place the ComputerCraft computer directly against the **Fission Reactor Controller** so it can see the `nc_fission_reactor` peripheral.
- Attach an Ender Modem to the computer's **top**.
- The program auto-detects whether this peripheral exposes both `enableReactor()` and `disableReactor()`.
- If both methods exist, the computer uses the NuclearCraft API and needs no redstone control cable.
- If either method is missing, run redstone dust from the computer's **left** output side to a dedicated Fission Reactor Port, then sneak-right-click that port with an empty hand until its action-bar mode reads **Switch / Activation switch**.
- Keep the coolant/item/fluid ports separate from the Switch-mode control port.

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

## Monitor pages

The touchscreen now has two pages:
- **Overview:** live heat, measured heat trend, safe-start estimate, multiplier, RF/steam output, fuel and depletion.
- **Core / Radiation diagnostics:** multiblock formation, recipe state, fuel-cell/moderator/heat-sink counts, optional irradiation metrics, control interface and telemetry age.

On shorter monitors the same pages automatically use a compact layout so the primary heat, output, fuel, structure and radiation-API status remain visible without scrolling.

Touch the page-selector row to switch pages. The START and STOP controls remain available on both pages. The control row is labelled **CONTROL REQUEST** because the current ComputerCraft API does not expose an authoritative enabled-state getter.

Radiation values are deliberately not fabricated. The current 1.20.1 NuclearCraft ComputerCraft peripheral does not expose player contamination or chunk radiation, so those rows identify the limitation rather than showing misleading zeroes. Irradiator/flux rows also show N/A unless the installed peripheral build exposes optional getters for them.

## Monitor controls

- Touch **START REACTOR** and **STOP REACTOR** to control the reactor through its paired API methods when available, or through the redstone Switch-port fallback when they are not.
- The monitor's **CONTROL STATE** is recalculated from live reactor telemetry, optional enable/redstone status methods, and actual FE/steam output. It never preserves a stale command acknowledgement.
- **START SIGNAL / IDLE** means the Switch signal is being sent, but output is not yet detected. **ZERO HEAT MULTIPLIER** means the reported multiplier is zero and no output is being produced.
- START is rejected if stored heat is at or above 60% of actual capacity or the reactor is not formed.
- STOP remains available at all times.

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
- At 70% of the actual reactor heat capacity it calls the paired NuclearCraft disable method when available, or switches the computer's left-side output OFF for the Switch-mode port fallback.
- It never automatically restarts the reactor. After heat falls below the warning threshold, the watcher re-arms for a future manual START.
- Verify that the shutdown actually removes generation. This is not a substitute for conservative reactor design, independent safety measures, or attending the reactor during initial testing.



## Heat multiplier and overcooling

The reactor's heat multiplier is affected by the relationship between fuel heat generation and total cooling. More cooling is not always better: if cooling dwarfs heat generation, the multiplier can fall to zero, stopping useful FE output and fuel progress. Check the controller's heat multiplier alongside H/t and cooling/t before adding active heat sinks.

In the dashboard, **ZERO HEAT MULTIPLIER** means the peripheral reports a multiplier of zero while no FE or steam output is being produced. Reduce excessive active cooling or increase the fuel's heat generation carefully, then verify the multiplier becomes positive before leaving the reactor unattended.
## Cooldown display

The monitor shows theoretical net heat per tick (`getHeat()` minus `getCooling()`), the measured stored-heat trend in heat units per second, and estimates how long until it falls below the 60% safe-start threshold. This uses actual heat-storage samples rather than theoretical fuel heat generation, because the reactor can continue changing reactivity during shutdown.

NuclearCraft's `getCooling()` returns a positive cooling amount per tick. The reactor subtracts this amount from stored heat. The dashboard displays it as cooling capacity and does not add it to heat generation.

The estimate is only meaningful after several telemetry updates and while the measured heat trend is falling. It is a projection, not a guarantee.
