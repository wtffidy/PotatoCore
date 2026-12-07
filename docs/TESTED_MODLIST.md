# Tested modlist: Minecraft 26.3 Fabric

This is the reference mod-folder snapshot supplied on **December 7, 2026**. Filenames are recorded as provided so future compatibility checks can compare against the same baseline.

It is a test-profile record, not an installer lockfile. The PotatoCraft installer manages only PotatoCraft and Fabric API; it does not install, remove, or update the other entries here.

## Reference files

```text
AdvancedCoreInfo-fabric-26.3-1.6.0.jar
AdvancedLootinfo-fabric-26.3-2.6.0.jar
balm-fabric-26.3-26.3.0.4.jar
chatpatches-8.0.0+26.3-fabric.jar
Chunky-Fabric-1.5.66.jar
cloth-config-26.3.158.jar
Controlling-fabric-26.3-26.3.4.jar
craftingtweaks-fabric-26.3-26.3.0.2.jar
durabilitytooltip-1.2.0a-fabric-mc26.3.jar
entityculling-fabric-1.12.2-mc26.3.jar
fabric-api-0.169.0-26.3.jar
finally useful_stonecutter-1.1.jar
flowing_fluids-1.0.8-26.3-fabric.jar
ImmediatelyFast-Fabric-1.17.1+26.3.jar
Jade-mc26.3-Fabric-26.3.5.jar
jei-26.3-fabric-31.25.0.136.jar
jeioptimizations-1.0.5-26.3-fabric.jar
journeymap-fabric-26.3-6.0.11.jar
justenoughbreeding-fabric-26.3-3.4.1.jar
JustEnoughProfessions-fabric-26.3-130.0.jar
JustEnoughResources-Fabric-26.3-1.11.0.64.jar
litematica-fabric-26.3-0.29.1.jar
malilib-fabric-26.3-0.30.2.jar
mezz_config_gui-26.3-fabric-mc26.3-0.6.6.jar
mezz_config-26.3-fabric-0.7.1.jar
modmenu-21.0.2.jar
Mouse Tweaks-fabric-mc26.3-2.31.jar
NBTac-FABRIC-26.3-2.1.jar
physics-mod-3.2.7-mc-26.3-fabric.jar
placeholder-api-3.1.0-beta.1+26.2.jar
Potato Craft-Fabric-26.3.jar
punchy-3.2b-fabric-26.3.jar
quantified api-omni-2.2.4.jar
Searchables-fabric-26.3-1.0.3.jar
smoothswapping-0.9.11-26.3-fabric.jar
sodium-fabric-0.9.3-mc26.3.jar
spark-1.10.187-fabric.jar
supermartijn642configlib-1.1.8a-fabric-mc26.3.jar
torohealth-continued-fabric-26.3-1.5.2.jar
yet_another_config_lib_v3-3.9.7+26.3-fabric.jar
```

## Integration pins used by PotatoCraft

| Component | Version |
| --- | --- |
| Minecraft | 26.3 |
| Fabric Loader | 0.20.1 |
| Fabric API | 0.169.0+26.3 |
| Java | 25 |
| JEI compile/test integration | 31.25.0.136 |

## Explicit pack choices

- **Legacy JAR filename:** the provided profile uses `Potato Craft-Fabric-26.3.jar` (with a space). Both installers now remove this old name and prior versioned PotatoCraft JARs before copying the replacement, preventing duplicate mod IDs.
- **Mouse Tweaks retained:** `Mouse Tweaks-fabric-mc26.3-2.31.jar`.
- **More Mouse Tweaks excluded:** `moremousetweaks-fabric-2.104.0+26.3.jar` is not part of this profile.
- **Sodium:** the recorded version is 0.9.3, not the older 0.9.2 previously pinned by the installer.
- **No Iris or shader packs** appear in this snapshot. The PotatoCraft installer therefore no longer adds them.
- **Placeholder API caution:** the recorded filename advertises `26.2`, while this profile targets 26.3. It is listed because it was present in the supplied snapshot, not as a claim that its 26.2 build is guaranteed compatible with 26.3. Watch for a loader warning or runtime issue and replace it with a 26.3 build if necessary.

When the installed profile changes, update this file and the Gradle/metadata integration pins together. Do not infer compatibility solely from a filename; the actual launch and CI build remain the validation points.
