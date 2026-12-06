package com.tato.potatocraft.fabric.client;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

public final class ClientConfig {
    private static final Path CONFIG_PATH = Path.of("config", "potatocraft-fabric-client.properties");

    public static int leftClickIntervalMs = 120;
    public static int rightClickIntervalMs = 250;
    public static boolean showHud = true;
    public static boolean warnLowDurability = true;
    public static int durabilityWarningPercent = 15;
    public static boolean loopMacro = true;
    public static String macroSequence = "ATTACK:150,WAIT:350,USE:150,WAIT:500";
    public static boolean autoToolSwitchEnabled = true;
    public static String autoToolPickaxePriority = "stone,iron,diamond,netherite,gold,wood";
    public static boolean zoomEnabled = true;
    public static float zoomMultiplier = 0.25f;
    public static String miningSelector = "#minecraft:ores";
    public static int miningQuantity = 64;
    public static boolean miningPrecisionMode = true;
    public static String excavationFilter = "all_safe";
    public static String forestrySelector = "*";
    public static int forestryQuantity = 64;
    public static int farmRange = 32;
    public static boolean farmReplantCrops = true;
    public static boolean farmReplantNetherWart = false;
    public static boolean farmAutoRefillEnabled = true;
    public static boolean farmWaitForGrowthEnabled = true;
    public static boolean farmUseBoneMealEnabled = true;
    public static boolean farmUseCocoaBeansEnabled = false;
    public static String farmPickupFilter = "DEFAULT";
    public static String itemPickupFilter = "*";
    public static String builderSchematicPath = "";
    public static String builderRotation = "NONE";
    public static boolean builderOriginSet;
    public static int builderOriginX;
    public static int builderOriginY;
    public static int builderOriginZ;
    public static String builderOriginDimension = "";
    public static boolean builderAutoCraftEnabled = true;
    public static boolean builderAutoEatEnabled = true;
    public static int autoEatStartHunger = 14;
    public static String waypointName = "Home";
    public static String waypointTarget = "Home";
    public static String waypointRoute = "";
    public static int explorationRadius = 256;
    public static boolean threatHandlingEnabled = true;
    public static boolean threatAvoidanceEnabled = true;
    public static boolean threatAutoDefenseEnabled = true;
    public static boolean threatAfkProtectionEnabled = false;
    public static boolean autoClutchEnabled = false;
    public static boolean autoTameEnabled = false;
    public static boolean threatEmergencyRetreatEnabled = true;
    public static int threatDetectionRadius = 12;
    public static float threatRetreatHealth = 12.0f;
    public static boolean autoRespawnEnabled = true;
    public static boolean deathStoneRecoveryEnabled = true;
    public static boolean deathItemPickupEnabled = true;
    public static boolean inventoryAutoDumpEnabled = true;
    public static int inventoryDumpFreeSlots = 3;
    public static String inventoryDumpPoints = "";
    public static boolean inventoryRestockEnabled;
    public static boolean survivalAutoEatEnabled = true;
    public static boolean survivalAutoReturnHomeEnabled = true;
    public static boolean autoTotemEnabled = true;
    public static String inventoryRestockRules = "minecraft:torch=64,minecraft:cooked_beef=32";

    private ClientConfig() {
    }

    public static void load() {
        Properties properties = new Properties();

        try {
            if (Files.exists(CONFIG_PATH)) {
                try (Reader reader = Files.newBufferedReader(CONFIG_PATH)) {
                    properties.load(reader);
                }
            }
        } catch (IOException | IllegalArgumentException exception) {
            properties.clear();
            try {
                if (Files.exists(CONFIG_PATH)) {
                    Path backupPath = CONFIG_PATH.resolveSibling(CONFIG_PATH.getFileName() + ".corrupt");
                    Files.copy(CONFIG_PATH, backupPath, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException backupException) {
                System.err.println("[PotatoCraft Fabric] Could not preserve the invalid configuration: " + backupException.getMessage());
            }
            System.err.println("[PotatoCraft Fabric] Invalid configuration was backed up and defaults will be restored: " + exception.getMessage());
        }

            leftClickIntervalMs = clamp(parseInt(properties, "leftClickIntervalMs", leftClickIntervalMs), 50, 5000);
            rightClickIntervalMs = clamp(parseInt(properties, "rightClickIntervalMs", rightClickIntervalMs), 50, 5000);
            showHud = parseBoolean(properties, "showHud", showHud);
            warnLowDurability = parseBoolean(properties, "warnLowDurability", warnLowDurability);
            durabilityWarningPercent = clamp(parseInt(properties, "durabilityWarningPercent", durabilityWarningPercent), 1, 100);
            loopMacro = parseBoolean(properties, "loopMacro", loopMacro);
            macroSequence = properties.getProperty("macroSequence", macroSequence).trim();
            autoToolSwitchEnabled = parseBoolean(properties, "autoToolSwitchEnabled", autoToolSwitchEnabled);
            autoToolPickaxePriority = properties.getProperty("autoToolPickaxePriority", autoToolPickaxePriority).trim();
            zoomEnabled = parseBoolean(properties, "zoomEnabled", zoomEnabled);
            zoomMultiplier = clamp(parseFloat(properties, "zoomMultiplier", zoomMultiplier), 0.05f, 1.0f);
            miningSelector = properties.getProperty("miningSelector", miningSelector).trim();
            miningQuantity = clamp(parseInt(properties, "miningQuantity", miningQuantity), 0, 100000);
            miningPrecisionMode = parseBoolean(properties, "miningPrecisionMode", miningPrecisionMode);
            excavationFilter = properties.getProperty("excavationFilter", excavationFilter).trim().toLowerCase(java.util.Locale.ROOT);
            if (!excavationFilter.equals("stone") && !excavationFilter.equals("soil") && !excavationFilter.equals("all_safe")) {
                excavationFilter = "stone";
            }
            forestrySelector = properties.getProperty("forestrySelector", forestrySelector).trim();
            forestryQuantity = clamp(parseInt(properties, "forestryQuantity", forestryQuantity), 0, 100000);
            farmRange = clamp(parseInt(properties, "farmRange", farmRange), 8, 256);
            farmReplantCrops = parseBoolean(properties, "farmReplantCrops", farmReplantCrops);
            farmReplantNetherWart = parseBoolean(properties, "farmReplantNetherWart", farmReplantNetherWart);
            farmAutoRefillEnabled = parseBoolean(properties, "farmAutoRefillEnabled", farmAutoRefillEnabled);
            farmWaitForGrowthEnabled = parseBoolean(properties, "farmWaitForGrowthEnabled", farmWaitForGrowthEnabled);
            farmUseBoneMealEnabled = parseBoolean(properties, "farmUseBoneMealEnabled", farmUseBoneMealEnabled);
            farmUseCocoaBeansEnabled = parseBoolean(properties, "farmUseCocoaBeansEnabled", farmUseCocoaBeansEnabled);
            farmPickupFilter = properties.getProperty("farmPickupFilter", farmPickupFilter).trim();
            if (farmPickupFilter.isEmpty()) farmPickupFilter = "DEFAULT";
            itemPickupFilter = properties.getProperty("itemPickupFilter", itemPickupFilter).trim();
            if (itemPickupFilter.isEmpty()) itemPickupFilter = "*";
            builderSchematicPath = properties.getProperty("builderSchematicPath", builderSchematicPath).trim();
            builderRotation = properties.getProperty("builderRotation", builderRotation).trim().toUpperCase(java.util.Locale.ROOT);
            if (!java.util.Set.of("NONE", "CLOCKWISE_90", "CLOCKWISE_180", "COUNTERCLOCKWISE_90").contains(builderRotation)) builderRotation = "NONE";
            builderOriginSet = parseBoolean(properties, "builderOriginSet", builderOriginSet);
            builderOriginX = parseInt(properties, "builderOriginX", builderOriginX);
            builderOriginY = parseInt(properties, "builderOriginY", builderOriginY);
            builderOriginZ = parseInt(properties, "builderOriginZ", builderOriginZ);
            builderOriginDimension = properties.getProperty("builderOriginDimension", builderOriginDimension).trim();
            builderAutoCraftEnabled = parseBoolean(properties, "builderAutoCraftEnabled", builderAutoCraftEnabled);
            builderAutoEatEnabled = parseBoolean(properties, "builderAutoEatEnabled", builderAutoEatEnabled);
            autoEatStartHunger = clamp(parseInt(properties, "autoEatStartHunger", autoEatStartHunger), 6, 17);
            waypointName = properties.getProperty("waypointName", waypointName).trim();
            waypointTarget = properties.getProperty("waypointTarget", waypointTarget).trim();
            waypointRoute = properties.getProperty("waypointRoute", waypointRoute).trim();
            explorationRadius = clamp(parseInt(properties, "explorationRadius", explorationRadius), 32, 2048);
            threatHandlingEnabled = parseBoolean(properties, "threatHandlingEnabled", threatHandlingEnabled);
            threatAvoidanceEnabled = parseBoolean(properties, "threatAvoidanceEnabled", threatAvoidanceEnabled);
            threatAutoDefenseEnabled = parseBoolean(properties, "threatAutoDefenseEnabled", threatAutoDefenseEnabled);
            threatAfkProtectionEnabled = parseBoolean(properties, "threatAfkProtectionEnabled", threatAfkProtectionEnabled);
            autoClutchEnabled = parseBoolean(properties, "autoClutchEnabled", autoClutchEnabled);
            autoTameEnabled = parseBoolean(properties, "autoTameEnabled", autoTameEnabled);
            threatEmergencyRetreatEnabled = parseBoolean(properties, "threatEmergencyRetreatEnabled", threatEmergencyRetreatEnabled);
            threatDetectionRadius = clamp(parseInt(properties, "threatDetectionRadius", threatDetectionRadius), 4, 32);
            threatRetreatHealth = clamp(parseFloat(properties, "threatRetreatHealth", threatRetreatHealth), 2.0f, 36.0f);
            autoRespawnEnabled = parseBoolean(properties, "autoRespawnEnabled", autoRespawnEnabled);
            deathStoneRecoveryEnabled = parseBoolean(properties, "deathStoneRecoveryEnabled", deathStoneRecoveryEnabled);
            deathItemPickupEnabled = parseBoolean(properties, "deathItemPickupEnabled", deathItemPickupEnabled);
            inventoryAutoDumpEnabled = parseBoolean(properties, "inventoryAutoDumpEnabled", inventoryAutoDumpEnabled);
            inventoryDumpFreeSlots = clamp(parseInt(properties, "inventoryDumpFreeSlots", inventoryDumpFreeSlots), 1, 12);
            inventoryDumpPoints = properties.getProperty("inventoryDumpPoints", inventoryDumpPoints).trim();
            inventoryRestockEnabled = parseBoolean(properties, "inventoryRestockEnabled", inventoryRestockEnabled);
            inventoryRestockRules = properties.getProperty("inventoryRestockRules", inventoryRestockRules).trim();
            survivalAutoEatEnabled = parseBoolean(properties, "survivalAutoEatEnabled", survivalAutoEatEnabled);
            survivalAutoReturnHomeEnabled = parseBoolean(properties, "survivalAutoReturnHomeEnabled", survivalAutoReturnHomeEnabled);
            autoTotemEnabled = parseBoolean(properties, "autoTotemEnabled", autoTotemEnabled);

            if (macroSequence.isEmpty()) {
                macroSequence = "ATTACK:150,WAIT:350";
            }
        save();
    }

    public static void save() {
        Properties properties = new Properties();
        properties.setProperty("leftClickIntervalMs", Integer.toString(clamp(leftClickIntervalMs, 50, 5000)));
        properties.setProperty("rightClickIntervalMs", Integer.toString(clamp(rightClickIntervalMs, 50, 5000)));
        properties.setProperty("showHud", Boolean.toString(showHud));
        properties.setProperty("warnLowDurability", Boolean.toString(warnLowDurability));
        properties.setProperty("durabilityWarningPercent", Integer.toString(clamp(durabilityWarningPercent, 1, 100)));
        properties.setProperty("loopMacro", Boolean.toString(loopMacro));
        properties.setProperty("macroSequence", macroSequence);
        properties.setProperty("autoToolSwitchEnabled", Boolean.toString(autoToolSwitchEnabled));
        properties.setProperty("autoToolPickaxePriority", autoToolPickaxePriority);
        properties.setProperty("zoomEnabled", Boolean.toString(zoomEnabled));
        properties.setProperty("zoomMultiplier", Float.toString(clamp(zoomMultiplier, 0.05f, 1.0f)));
        properties.setProperty("miningSelector", miningSelector);
        properties.setProperty("miningQuantity", Integer.toString(clamp(miningQuantity, 0, 100000)));
        properties.setProperty("miningPrecisionMode", Boolean.toString(miningPrecisionMode));
        properties.setProperty("excavationFilter", excavationFilter);
        properties.setProperty("forestrySelector", forestrySelector);
        properties.setProperty("forestryQuantity", Integer.toString(clamp(forestryQuantity, 0, 100000)));
        properties.setProperty("farmRange", Integer.toString(clamp(farmRange, 8, 256)));
        properties.setProperty("farmReplantCrops", Boolean.toString(farmReplantCrops));
        properties.setProperty("farmReplantNetherWart", Boolean.toString(farmReplantNetherWart));
        properties.setProperty("farmAutoRefillEnabled", Boolean.toString(farmAutoRefillEnabled));
        properties.setProperty("farmWaitForGrowthEnabled", Boolean.toString(farmWaitForGrowthEnabled));
        properties.setProperty("farmUseBoneMealEnabled", Boolean.toString(farmUseBoneMealEnabled));
        properties.setProperty("farmUseCocoaBeansEnabled", Boolean.toString(farmUseCocoaBeansEnabled));
        properties.setProperty("farmPickupFilter", farmPickupFilter);
        properties.setProperty("itemPickupFilter", itemPickupFilter);
        properties.setProperty("builderSchematicPath", builderSchematicPath);
        properties.setProperty("builderRotation", builderRotation);
        properties.setProperty("builderOriginSet", Boolean.toString(builderOriginSet));
        properties.setProperty("builderOriginX", Integer.toString(builderOriginX));
        properties.setProperty("builderOriginY", Integer.toString(builderOriginY));
        properties.setProperty("builderOriginZ", Integer.toString(builderOriginZ));
        properties.setProperty("builderOriginDimension", builderOriginDimension);
        properties.setProperty("builderAutoCraftEnabled", Boolean.toString(builderAutoCraftEnabled));
        properties.setProperty("builderAutoEatEnabled", Boolean.toString(builderAutoEatEnabled));
        properties.setProperty("autoEatStartHunger", Integer.toString(clamp(autoEatStartHunger, 6, 17)));
        properties.setProperty("waypointName", waypointName);
        properties.setProperty("waypointTarget", waypointTarget);
        properties.setProperty("waypointRoute", waypointRoute);
        properties.setProperty("explorationRadius", Integer.toString(clamp(explorationRadius, 32, 2048)));
        properties.setProperty("threatHandlingEnabled", Boolean.toString(threatHandlingEnabled));
        properties.setProperty("threatAvoidanceEnabled", Boolean.toString(threatAvoidanceEnabled));
        properties.setProperty("threatAutoDefenseEnabled", Boolean.toString(threatAutoDefenseEnabled));
        properties.setProperty("threatAfkProtectionEnabled", Boolean.toString(threatAfkProtectionEnabled));
        properties.setProperty("autoClutchEnabled", Boolean.toString(autoClutchEnabled));
        properties.setProperty("autoTameEnabled", Boolean.toString(autoTameEnabled));
        properties.setProperty("threatEmergencyRetreatEnabled", Boolean.toString(threatEmergencyRetreatEnabled));
        properties.setProperty("threatDetectionRadius", Integer.toString(clamp(threatDetectionRadius, 4, 32)));
        properties.setProperty("threatRetreatHealth", Float.toString(clamp(threatRetreatHealth, 2.0f, 36.0f)));
        properties.setProperty("autoRespawnEnabled", Boolean.toString(autoRespawnEnabled));
        properties.setProperty("deathStoneRecoveryEnabled", Boolean.toString(deathStoneRecoveryEnabled));
        properties.setProperty("deathItemPickupEnabled", Boolean.toString(deathItemPickupEnabled));
        properties.setProperty("inventoryAutoDumpEnabled", Boolean.toString(inventoryAutoDumpEnabled));
        properties.setProperty("inventoryDumpFreeSlots", Integer.toString(clamp(inventoryDumpFreeSlots, 1, 12)));
        properties.setProperty("inventoryDumpPoints", inventoryDumpPoints);
        properties.setProperty("inventoryRestockEnabled", Boolean.toString(inventoryRestockEnabled));
        properties.setProperty("inventoryRestockRules", inventoryRestockRules);
        properties.setProperty("survivalAutoEatEnabled", Boolean.toString(survivalAutoEatEnabled));
        properties.setProperty("survivalAutoReturnHomeEnabled", Boolean.toString(survivalAutoReturnHomeEnabled));
        properties.setProperty("autoTotemEnabled", Boolean.toString(autoTotemEnabled));

        Path temporaryPath = null;
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            temporaryPath = Files.createTempFile(CONFIG_PATH.getParent(), CONFIG_PATH.getFileName().toString(), ".tmp");
            try (Writer writer = Files.newBufferedWriter(temporaryPath)) {
                properties.store(writer, "PotatoCraft Fabric 26.3 client configuration");
            }

            try {
                Files.move(temporaryPath, CONFIG_PATH, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporaryPath, CONFIG_PATH, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            if (temporaryPath != null) {
                try {
                    Files.deleteIfExists(temporaryPath);
                } catch (IOException cleanupException) {
                    System.err.println("[PotatoCraft Fabric] Could not clean up temporary configuration: " + cleanupException.getMessage());
                }
            }
            System.err.println("[PotatoCraft Fabric] Could not save configuration: " + exception.getMessage());
        }
    }

    private static boolean parseBoolean(Properties properties, String key, boolean fallback) {
        String value = properties.getProperty(key);
        if (value == null) {
            return fallback;
        }

        if ("true".equalsIgnoreCase(value.trim())) {
            return true;
        }
        if ("false".equalsIgnoreCase(value.trim())) {
            return false;
        }
        return fallback;
    }

    private static int parseInt(Properties properties, String key, int fallback) {
        try {
            return Integer.parseInt(properties.getProperty(key, Integer.toString(fallback)).trim());
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private static float parseFloat(Properties properties, String key, float fallback) {
        try {
            float value = Float.parseFloat(properties.getProperty(key, Float.toString(fallback)).trim());
            return Float.isFinite(value) ? value : fallback;
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static float clamp(float value, float minimum, float maximum) {
        return Float.isFinite(value) ? Math.max(minimum, Math.min(maximum, value)) : minimum;
    }
}
