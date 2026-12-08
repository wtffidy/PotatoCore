# PotatoCore Dual Blood Magic Altar Monitor

Live telemetry for two Blood Magic altars in Project Infinity 0.1 (Blood Magic 3.3.8-50), using Advanced Peripherals Block Readers and CC:Tweaked Ender Modems. The receiver keeps each transmitter's telemetry and rate history separate by computer ID.

## Hardware

Each altar has its own transmitter computer. The Block Reader does **not** need a dedicated computer.

### Each altar computer

- Bloodstone Brick or Large Bloodstone Brick directly underneath the Blood Altar for orb comparator mode.
- Comparator beside the altar, with its rear/input side facing the altar.
- Comparator output wired to the computer's redstone input configured as `orbComparatorSide` in `blood_tx.lua` (default `back`).
- Block Reader facing the Blood Altar and connected to the altar computer through the wired modem network.
- Ender Modem attached directly to the altar computer for wireless telemetry.

The transmitter specifically selects a wireless modem, so it will not accidentally open the wired modem used by the Block Reader network.

### Remote monitor computer

- Ender Modem and monitor connected to the monitor computer. Both are auto-discovered.
- Default monitor text scale is 1.5. If the display is too small, lower `textScale` in `blood_rx.lua` to `1.0` or `0.5`.

## Install on BOTH altar computers

Run these commands on each altar transmitter computer:

```text
delete blood_tx.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/blood-magic/blood_tx.lua blood_tx.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/blood-magic/startup_tx.lua startup.lua
edit blood_tx.lua
```

In the config near the top, set `altarLabel` differently on each computer:

- Orb-charging altar: `altarLabel = "ORB / CHARGING"`
- Crafting altar: `altarLabel = "CRAFTING"`

Save and exit the editor, then run `startup.lua`.

You can skip the label edit. The fallback name is `ALTAR <computer ID>`, so both transmitters are still identified separately.

## Install on the monitor computer

Run these commands on the monitor computer:

```text
delete blood_rx.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/blood-magic/blood_rx.lua blood_rx.lua
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/blood-magic/startup_rx.lua startup.lua
startup.lua
```

The startup launchers run the correct program after reboot. The monitor uses side-by-side panels on displays at least 56x18 characters, or stacked panels on displays at least 32x27 characters.

## Dashboard

Each altar panel shows stored altar LP and capacity, tier/activity/status, input item and stack count, recipe progress, independent net altar LP change per second, orb type/binding/comparator estimate, charging-rune buffer, LP consumption, and drain rate.

**Important:** `NET ALTAR LP` is the observed change in that altar's stored LP. It is not a direct measurement of Well of Suffering generation. The Well's output can differ from the altar's net change because of other LP transfers and costs. The orb gauge is an estimate from Blood Magic's 0-15 comparator signal, not an exact Soul Network readout. Orb Capacity Runes can make the comparator saturate at the orb's base capacity.

## Network and troubleshooting

Both transmitters broadcast on `potatocore_blood_altar_v1` every 0.5 seconds. The monitor keeps a separate five-second sample window for each computer ID and marks a transmitter link lost after six seconds without packets. Each transmitter holds its last valid altar sample for up to 15 seconds during Block Reader dropouts, then broadcasts a reader-offline state every two seconds.

If a transmitter cannot read altar data, run this on that altar computer:

```text
wget https://raw.githubusercontent.com/wtffidy/PotatoCore/main/computercraft/blood-magic/blood_probe.lua blood_probe.lua
blood_probe.lua
```

The probe saves the full Block Reader response to `blood_altar_data.txt`.
