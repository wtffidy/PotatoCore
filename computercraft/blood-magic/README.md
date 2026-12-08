# PotatoCore Blood Magic Altar Monitor

Live Blood Magic altar telemetry for Project Infinity 0.1, using Advanced Peripherals Block Reader and CC:Tweaked Ender Modems.

## Hardware

### Altar computer
- Move the altar computer to a position **beside the Blood Altar**. It no longer sits directly underneath.
- Place a **Bloodstone Brick or Large Bloodstone Brick directly underneath the Blood Altar**. This enables Blood Magic's orb comparator mode.
- Place a comparator beside the altar with its **rear/input side facing the altar**. Run the comparator output with redstone dust to an unused side of the altar computer.
- The transmitter reads that redstone input using `redstone.getAnalogInput`. The default input side is `back`; change `orbComparatorSide` near the top of `blood_tx.lua` if your dust line enters another computer side.
- Keep the Ender Modem on a different side from the comparator's redstone input. It is auto-discovered.
- The Block Reader must face the Blood Altar and be connected to the computer through a wired modem network.
- The transmitter automatically discovers the Block Reader, including the `blockReader` and `block_reader` peripheral names.

The computer can be placed wherever the wired peripheral network reaches it. The Block Reader's reading face must point at the altar; it cannot occupy the top face already used by the altar.

### Remote monitor computer
- Monitor is expected on the **BACK**, but the script auto-discovers it if moved.
- Ender Modem is expected on the **LEFT**, but the script auto-discovers it if moved.
- Monitor text scale is set to 1.5 only when the monitor exposes `setTextScale`. Otherwise, its existing scale is preserved. This avoids the previous nil-method crash.

## Install transmitter

Run on the altar computer:

```text
delete blood_tx.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/blood-magic/blood_tx.lua blood_tx.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/blood-magic/startup_tx.lua startup.lua
startup.lua
```

## Install monitor

Run on the monitor computer:

```text
delete blood_rx.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/blood-magic/blood_rx.lua blood_rx.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/blood-magic/startup_rx.lua startup.lua
startup.lua
```

The startup launchers automatically run the correct program after reboot.

## Dashboard

- Stored Life Essence and altar capacity, with a red capacity bar.
- Altar tier and active / crafting / standby state.
- Current input item and stack count.
- Recipe LP progress, with a cyan progress bar.
- Progress-decay warning when progress drops during the same active recipe.
- LP consumption and drain rates.
- Charging Rune buffer and maximum buffer.
- Blood Orb type, base capacity, binding status, and an estimated Soul Network fill percentage.
- Reader retry / connection status.

### Blood Orb gauge accuracy
Blood Magic does not store the Soul Network's exact LP total in the altar inventory. The altar's built-in comparator output exposes a 0-15 redstone level based on the bound orb's capacity. The monitor converts each comparator band to a midpoint estimate, so the percentage and LP value are **approximate**, not an exact readout. The gauge updates with the altar telemetry.

Blood Magic's comparator uses the orb's base capacity. If the altar has Orb Capacity Runes, the Soul Network can hold more than that base capacity while the comparator still saturates at its base-capacity threshold. In that case, the monitor labels the reading `BASE CAP` and the percentage should not be treated as the true percentage of the rune-boosted capacity.

The dashboard uses cached blit rendering to avoid flashing. It does not clear and repaint the whole monitor every update.

## Network

The transmitter broadcasts on `potatocore_blood_altar_v1` every 0.5 seconds. The receiver times out stale readings after 6 seconds. The transmitter holds the last valid sample for up to 15 seconds during temporary Block Reader dropouts.

The Block Reader reads the altar's block-entity data only; it does not modify the altar. The comparator is read-only as well.

## Diagnostic probe

If the transmitter reports missing altar data:

```text
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/blood-magic/blood_probe.lua blood_probe.lua
blood_probe.lua
```

The probe writes the full Block Reader response to `blood_altar_data.txt`.
