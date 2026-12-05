package com.tato.potatocraft.fabric.client;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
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

            leftClickIntervalMs = clamp(parseInt(properties, "leftClickIntervalMs", leftClickIntervalMs), 50, 5000);
            rightClickIntervalMs = clamp(parseInt(properties, "rightClickIntervalMs", rightClickIntervalMs), 50, 5000);
            showHud = Boolean.parseBoolean(properties.getProperty("showHud", Boolean.toString(showHud)));
            warnLowDurability = Boolean.parseBoolean(properties.getProperty("warnLowDurability", Boolean.toString(warnLowDurability)));
            durabilityWarningPercent = clamp(parseInt(properties, "durabilityWarningPercent", durabilityWarningPercent), 1, 100);
            loopMacro = Boolean.parseBoolean(properties.getProperty("loopMacro", Boolean.toString(loopMacro)));
            macroSequence = properties.getProperty("macroSequence", macroSequence).trim();
            autoToolSwitchEnabled = Boolean.parseBoolean(properties.getProperty("autoToolSwitchEnabled", Boolean.toString(autoToolSwitchEnabled)));
            autoToolPickaxePriority = properties.getProperty("autoToolPickaxePriority", autoToolPickaxePriority).trim();
            zoomEnabled = Boolean.parseBoolean(properties.getProperty("zoomEnabled", Boolean.toString(zoomEnabled)));
            zoomMultiplier = clamp(parseFloat(properties, "zoomMultiplier", zoomMultiplier), 0.05f, 1.0f);
            miningSelector = properties.getProperty("miningSelector", miningSelector).trim();
            miningQuantity = clamp(parseInt(properties, "miningQuantity", miningQuantity), 0, 100000);
            miningPrecisionMode = Boolean.parseBoolean(properties.getProperty("miningPrecisionMode", Boolean.toString(miningPrecisionMode)));
            excavationFilter = properties.getProperty("excavationFilter", excavationFilter).trim().toLowerCase(java.util.Locale.ROOT);
            if (!excavationFilter.equals("stone") && !excavationFilter.equals("soil") && !excavationFilter.equals("all_safe")) {
                excavationFilter = "stone";
            }
            forestrySelector = properties.getProperty("forestrySelector", forestrySelector).trim();
            forestryQuantity = clamp(parseInt(properties, "forestryQuantity", forestryQuantity), 0, 100000);
            farmRange = clamp(parseInt(properties, "farmRange", farmRange), 8, 256);
            farmReplantCrops = Boolean.parseBoolean(properties.getProperty("farmReplantCrops", Boolean.toString(farmReplantCrops)));
            farmReplantNetherWart = Boolean.parseBoolean(properties.getProperty("farmReplantNetherWart", Boolean.toString(farmReplantNetherWart)));
            farmAutoRefillEnabled = Boolean.parseBoolean(properties.getProperty("farmAutoRefillEnabled", Boolean.toString(farmAutoRefillEnabled)));
            farmWaitForGrowthEnabled = Boolean.parseBoolean(properties.getProperty("farmWaitForGrowthEnabled", Boolean.toString(farmWaitForGrowthEnabled)));
            farmUseBoneMealEnabled = Boolean.parseBoolean(properties.getProperty("farmUseBoneMealEnabled", Boolean.toString(farmUseBoneMealEnabled)));
            farmUseCocoaBeansEnabled = Boolean.parseBoolean(properties.getProperty("farmUseCocoaBeansEnabled", Boolean.toString(farmUseCocoaBeansEnabled)));
            farmPickupFilter = properties.getProperty("farmPickupFilter", farmPickupFilter).trim();
            if (farmPickupFilter.isEmpty()) farmPickupFilter = "DEFAULT";
            itemPickupFilter = properties.getProperty("itemPickupFilter", itemPickupFilter).trim();
            if (itemPickupFilter.isEmpty()) itemPickupFilter = "*";
            builderSchematicPath = properties.getProperty("builderSchematicPath", builderSchematicPath).trim();
            builderRotation = properties.getProperty("builderRotation", builderRotation).trim().toUpperCase(java.util.Locale.ROOT);
            if (!java.util.Set.of("NONE", "CLOCKWISE_90", "CLOCKWISE_180", "COUNTERCLOCKWISE_90").contains(builderRotation)) builderRotation = "NONE";
            builderOriginSet = Boolean.parseBoolean(properties.getProperty("builderOriginSet", Boolean.toString(builderOriginSet)));
            builderOriginX = parseInt(properties, "builderOriginX", builderOriginX);
            builderOriginY = parseInt(properties, "builderOriginY", builderOriginY);
            builderOriginZ = parseInt(properties, "builderOriginZ", builderOriginZ);
            builderOriginDimension = properties.getProperty("builderOriginDimension", builderOriginDimension).trim();
            builderAutoCraftEnabled = Boolean.parseBoolean(properties.getProperty("builderAutoCraftEnabled", Boolean.toString(builderAutoCraftEnabled)));
            builderAutoEatEnabled = Boolean.parseBoolean(properties.getProperty("builderAutoEatEnabled", Boolean.toString(builderAutoEatEnabled)));
            autoEatStartHunger = clamp(parseInt(properties, "autoEatStartHunger", autoEatStartHunger), 6, 17);
            waypointName = properties.getProperty("waypointName", waypointName).trim();
            waypointTarget = properties.getProperty("waypointTarget", waypointTarget).trim();
            waypointRoute = properties.getProperty("waypointRoute", waypointRoute).trim();
            explorationRadius = clamp(parseInt(properties, "explorationRadius", explorationRadius), 32, 2048);
            threatHandlingEnabled = Boolean.parseBoolean(properties.getProperty("threatHandlingEnabled", Boolean.toString(threatHandlingEnabled)));
            threatAvoidanceEnabled = Boolean.parseBoolean(properties.getProperty("threatAvoidanceEnabled", Boolean.toString(threatAvoidanceEnabled)));
            threatAutoDefenseEnabled = Boolean.parseBoolean(properties.getProperty("threatAutoDefenseEnabled", Boolean.toString(threatAutoDefenseEnabled)));
            threatAfkProtectionEnabled = Boolean.parseBoolean(properties.getProperty("threatAfkProtectionEnabled", Boolean.toString(threatAfkProtectionEnabled)));
            autoClutchEnabled = Boolean.parseBoolean(properties.getProperty("autoClutchEnabled", Boolean.toString(autoClutchEnabled)));
            autoTameEnabled = Boolean.parseBoolean(properties.getProperty("autoTameEnabled", Boolean.toString(autoTameEnabled)));
            threatEmergencyRetreatEnabled = Boolean.parseBoolean(properties.getProperty("threatEmergencyRetreatEnabled", Boolean.toString(threatEmergencyRetreatEnabled)));
            threatDetectionRadius = clamp(parseInt(properties, "threatDetectionRadius", threatDetectionRadius), 4, 32);
            threatRetreatHealth = clamp(parseFloat(properties, "threatRetreatHealth", threatRetreatHealth), 2.0f, 36.0f);
            autoRespawnEnabled = Boolean.parseBoolean(properties.getProperty("autoRespawnEnabled", Boolean.toString(autoRespawnEnabled)));
            deathStoneRecoveryEnabled = Boolean.parseBoolean(properties.getProperty("deathStoneRecoveryEnabled", Boolean.toString(deathStoneRecoveryEnabled)));
            deathItemPickupEnabled = Boolean.parseBoolean(properties.getProperty("deathItemPickupEnabled", Boolean.toString(deathItemPickupEnabled)));
            inventoryAutoDumpEnabled = Boolean.parseBoolean(properties.getProperty("inventoryAutoDumpEnabled", Boolean.toString(inventoryAutoDumpEnabled)));
            inventoryDumpFreeSlots = clamp(parseInt(properties, "inventoryDumpFreeSlots", inventoryDumpFreeSlots), 1, 12);
            inventoryDumpPoints = properties.getProperty("inventoryDumpPoints", inventoryDumpPoints).trim();
            inventoryRestockEnabled = Boolean.parseBoolean(properties.getProperty("inventoryRestockEnabled", Boolean.toString(inventoryRestockEnabled)));
            inventoryRestockRules = properties.getProperty("inventoryRestockRules", inventoryRestockRules).trim();
            survivalAutoEatEnabled = Boolean.parseBoolean(properties.getProperty("survivalAutoEatEnabled", Boolean.toString(survivalAutoEatEnabled)));
            survivalAutoReturnHomeEnabled = Boolean.parseBoolean(properties.getProperty("survivalAutoReturnHomeEnabled", Boolean.toString(survivalAutoReturnHomeEnabled)));
            autoTotemEnabled = Boolean.parseBoolean(properties.getProperty("autoTotemEnabled", Boolean.toString(autoTotemEnabled)));

            if (macroSequence.isEmpty()) {
                macroSequence = "ATTACK:150,WAIT:350";
            }
        } catch (IOException exception) {
            System.err.println("[PotatoCraft Fabric] Could not load configuration: " + exception.getMessage());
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

        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (Writer writer = Files.newBufferedWriter(CONFIG_PATH)) {
                properties.store(writer, "PotatoCraft Fabric 26.3 client configuration");
            }
        } catch (IOException exception) {
            System.err.println("[PotatoCraft Fabric] Could not save configuration: " + exception.getMessage());
        }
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
        return Math.max(minimum, Math.min(maximum, value));
    }
}
