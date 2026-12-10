package com.tato.potatocraft.fabric.client.gathering;

import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Field;

/**
 * Detects the optional ClientHarvest client mod without adding it as a hard dependency.
 * PotatoCraft keeps Baritone's native crop harvesting/replanting active for autonomous Farm mode.
 */
public final class ClientHarvestCompatibility {
    private static final String MOD_ID = "clientharvest";
    private static final String ENTRYPOINT_CLASS = "org.clientharvest.HarvestModClient";

    private ClientHarvestCompatibility() {
    }

    /** Returns whether ClientHarvest is present in the active Fabric instance. */
    public static boolean isLoaded() {
        return FabricLoader.getInstance().isModLoaded(MOD_ID);
    }

    /**
     * Reads ClientHarvest's public toggle without linking PotatoCraft against its classes.
     * Returns false when the mod is absent, and true when it is present but its toggle
     * cannot be inspected, so the UI does not incorrectly report it as disabled.
     */
    public static boolean isEnabled() {
        if (!isLoaded()) return false;

        try {
            Class<?> entrypoint = Class.forName(
                ENTRYPOINT_CLASS,
                false,
                ClientHarvestCompatibility.class.getClassLoader()
            );
            Field enabledField = entrypoint.getField("enabled");
            return enabledField.getBoolean(null);
        } catch (ReflectiveOperationException | LinkageError exception) {
            return true;
        }
    }

    /** Returns a compact status label for PotatoCraft's Farming settings. */
    public static String getStatus() {
        if (!isLoaded()) return "not installed";
        return isEnabled() ? "detected / ON" : "detected / OFF";
    }

    /** Adds a short live status suffix without replacing Baritone's own farming behavior. */
    public static String getFarmStatusSuffix() {
        if (!isLoaded()) return "";
        return isEnabled() ? " | ClientHarvest ON (manual clicks)" : " | ClientHarvest OFF";
    }
}
