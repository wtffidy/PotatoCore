package com.tato.potatocraft.fabric.client;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

public final class ClientConfig {
    private static final Path CONFIG_PATH = Path.of("config", "potatocraft-fabric-client.properties");
    private static final long MAX_CONFIG_FILE_BYTES = 1_048_576L;
    public static final String DEFAULT_GATHERING_TRASH_ITEM_IDS = "minecraft:cobblestone,minecraft:andesite,minecraft:diorite,minecraft:granite,minecraft:tuff,minecraft:cobbled_deepslate,minecraft:netherrack";

    public static int leftClickIntervalMs = 120;
    public static boolean leftClickHoldMode;
    public static int rightClickIntervalMs = 250;
    public static boolean showHud = true;
    public static String lastSettingsTab = "GENERAL";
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
    public static boolean miningAutoDropJunkEnabled = true;
    public static String miningTrashItemIds = DEFAULT_GATHERING_TRASH_ITEM_IDS;
    public static boolean miningAutoLootChestsEnabled = true;
    public static String excavationFilter = "all_safe";
    public static String forestrySelector = "*";
    public static int forestryQuantity = 0;
    public static int forestryExploreRadius = 8192;
    public static boolean forestryAutoDropJunkEnabled = true;
    public static String forestryTrashItemIds = DEFAULT_GATHERING_TRASH_ITEM_IDS;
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
    public static boolean waypointUseHorseEnabled;
    public static int explorationRadius = 256;
    public static boolean threatHandlingEnabled = true;
    public static boolean threatAvoidanceEnabled = true;
    public static boolean threatAutoDefenseEnabled = true;
    public static boolean threatAfkProtectionEnabled = false;
    public static boolean autoClutchEnabled = true;
    public static boolean autoTameEnabled = false;
    public static boolean threatEmergencyRetreatEnabled = true;
    public static int threatDetectionRadius = 12;
    public static float threatRetreatHealth = 12.0f;
    public static boolean autoRespawnEnabled = true;
    public static boolean deathStoneRecoveryEnabled = true;
    public static boolean deathItemPickupEnabled = true;
    public static boolean inventoryAutoDumpEnabled = true;
    public static int inventoryDumpFreeSlots = 3;
    public static boolean serverHomeCommandEnabled;
    public static String serverHomeCommand = "/home home";
    public static String inventoryDumpPoints = "";
    public static boolean inventoryRestockEnabled;
    public static boolean survivalAutoEatEnabled = true;
    public static boolean survivalAutoReturnHomeEnabled = true;
    public static boolean autoTotemEnabled = true;
    public static String inventoryRestockRules = "minecraft:torch=64,minecraft:cooked_beef=32";
    public static boolean cobbleSellEnabled;
    public static int cobbleSellTriggerCount = 4096;
    public static double cobbleSellUnitPrice;
    public static double cobbleSellTriggerValue;
    public static String cobbleSellCommand = "/sellgui";
    public static String cobbleSellAfterAction = "CONTINUE";
    public static boolean shopPurchaseEnabled;
    public static String shopPurchaseCommand = "/shop";
    public static String shopPurchaseSlots = "23,11,13";
    public static String shopPurchaseExpectedNames = "Tools & Combat|Tools|Copper Pick";
    public static int shopPurchaseDurabilityPercent = 15;

    private ClientConfig() {
    }

    public static void load() {
        Properties properties = new Properties();

        try {
            if (Files.exists(CONFIG_PATH)) {
                long configSize = Files.size(CONFIG_PATH);
                if (configSize > MAX_CONFIG_FILE_BYTES) {
                    throw new IOException("Configuration file exceeds the 1 MiB safety limit.");
                }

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
        lastSettingsTab = readString(properties, "lastSettingsTab", lastSettingsTab, 32).toUpperCase(java.util.Locale.ROOT);
        leftClickHoldMode = parseBoolean(properties, "leftClickHoldMode", leftClickHoldMode);
        rightClickIntervalMs = clamp(parseInt(properties, "rightClickIntervalMs", rightClickIntervalMs), 50, 5000);
        showHud = parseBoolean(properties, "showHud", showHud);
        warnLowDurability = parseBoolean(properties, "warnLowDurability", warnLowDurability);
        durabilityWarningPercent = clamp(parseInt(properties, "durabilityWarningPercent", durabilityWarningPercent), 1, 100);
        loopMacro = parseBoolean(properties, "loopMacro", loopMacro);
        macroSequence = readString(properties, "macroSequence", macroSequence, 4096);
        autoToolSwitchEnabled = parseBoolean(properties, "autoToolSwitchEnabled", autoToolSwitchEnabled);
        autoToolPickaxePriority = readString(properties, "autoToolPickaxePriority", autoToolPickaxePriority, 256);
        zoomEnabled = parseBoolean(properties, "zoomEnabled", zoomEnabled);
        zoomMultiplier = clamp(parseFloat(properties, "zoomMultiplier", zoomMultiplier), 0.05f, 1.0f);
        miningSelector = readString(properties, "miningSelector", miningSelector, 512);
        miningQuantity = clamp(parseInt(properties, "miningQuantity", miningQuantity), 0, 100000);
        miningPrecisionMode = parseBoolean(properties, "miningPrecisionMode", miningPrecisionMode);
        miningAutoDropJunkEnabled = parseBoolean(properties, "miningAutoDropJunkEnabled", miningAutoDropJunkEnabled);
        miningTrashItemIds = readString(properties, "miningTrashItemIds", miningTrashItemIds, 1024);
        miningAutoLootChestsEnabled = parseBoolean(properties, "miningAutoLootChestsEnabled", miningAutoLootChestsEnabled);
        excavationFilter = readString(properties, "excavationFilter", excavationFilter, 32).toLowerCase(java.util.Locale.ROOT);
        if (!excavationFilter.equals("stone") && !excavationFilter.equals("soil") && !excavationFilter.equals("all_safe")) {
            excavationFilter = "stone";
        }
        forestrySelector = readString(properties, "forestrySelector", forestrySelector, 512);
        forestryQuantity = clamp(parseInt(properties, "forestryQuantity", forestryQuantity), 0, 100000);
        forestryExploreRadius = clamp(parseInt(properties, "forestryExploreRadius", forestryExploreRadius), 1024, 65536);
        forestryAutoDropJunkEnabled = parseBoolean(properties, "forestryAutoDropJunkEnabled", forestryAutoDropJunkEnabled);
        forestryTrashItemIds = readString(properties, "forestryTrashItemIds", forestryTrashItemIds, 1024);
        farmRange = clamp(parseInt(properties, "farmRange", farmRange), 8, 256);
        farmReplantCrops = parseBoolean(properties, "farmReplantCrops", farmReplantCrops);
        farmReplantNetherWart = parseBoolean(properties, "farmReplantNetherWart", farmReplantNetherWart);
        farmAutoRefillEnabled = parseBoolean(properties, "farmAutoRefillEnabled", farmAutoRefillEnabled);
        farmWaitForGrowthEnabled = parseBoolean(properties, "farmWaitForGrowthEnabled", farmWaitForGrowthEnabled);
        farmUseBoneMealEnabled = parseBoolean(properties, "farmUseBoneMealEnabled", farmUseBoneMealEnabled);
        farmUseCocoaBeansEnabled = parseBoolean(properties, "farmUseCocoaBeansEnabled", farmUseCocoaBeansEnabled);
        farmPickupFilter = readString(properties, "farmPickupFilter", farmPickupFilter, 512);
        if (farmPickupFilter.isEmpty()) farmPickupFilter = "DEFAULT";
        itemPickupFilter = readString(properties, "itemPickupFilter", itemPickupFilter, 512);
        if (itemPickupFilter.isEmpty()) itemPickupFilter = "*";
        builderSchematicPath = readString(properties, "builderSchematicPath", builderSchematicPath, 2048);
        builderRotation = readString(properties, "builderRotation", builderRotation, 32).toUpperCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("NONE", "CLOCKWISE_90", "CLOCKWISE_180", "COUNTERCLOCKWISE_90").contains(builderRotation)) builderRotation = "NONE";
        builderOriginSet = parseBoolean(properties, "builderOriginSet", builderOriginSet);
        builderOriginX = parseInt(properties, "builderOriginX", builderOriginX);
        builderOriginY = parseInt(properties, "builderOriginY", builderOriginY);
        builderOriginZ = parseInt(properties, "builderOriginZ", builderOriginZ);
        builderOriginDimension = readString(properties, "builderOriginDimension", builderOriginDimension, 128);
        builderAutoCraftEnabled = parseBoolean(properties, "builderAutoCraftEnabled", builderAutoCraftEnabled);
        builderAutoEatEnabled = parseBoolean(properties, "builderAutoEatEnabled", builderAutoEatEnabled);
        autoEatStartHunger = clamp(parseInt(properties, "autoEatStartHunger", autoEatStartHunger), 6, 17);
        waypointName = readString(properties, "waypointName", waypointName, 64);
        waypointTarget = readString(properties, "waypointTarget", waypointTarget, 256);
        waypointRoute = readString(properties, "waypointRoute", waypointRoute, 4096);
        waypointUseHorseEnabled = parseBoolean(properties, "waypointUseHorseEnabled", waypointUseHorseEnabled);
        explorationRadius = clamp(parseInt(properties, "explorationRadius", explorationRadius), 32, 2048);
        threatHandlingEnabled = parseBoolean(properties, "threatHandlingEnabled", threatHandlingEnabled);
        threatAvoidanceEnabled = parseBoolean(properties, "threatAvoidanceEnabled", threatAvoidanceEnabled);
        threatAutoDefenseEnabled = parseBoolean(properties, "threatAutoDefenseEnabled", threatAutoDefenseEnabled);
        threatAfkProtectionEnabled = parseBoolean(properties, "threatAfkProtectionEnabled", threatAfkProtectionEnabled);
        autoClutchEnabled = parseBoolean(properties, "autoClutchEnabled", autoClutchEnabled);
        boolean autoClutchSettingsMigrated = parseBoolean(properties, "autoClutchSettingsMigrated", false);
        if (!autoClutchSettingsMigrated) {
            // The clutch previously defaulted OFF, so existing installations would
            // otherwise silently keep the feature disabled after upgrading.
            autoClutchEnabled = true;
        }
        autoTameEnabled = parseBoolean(properties, "autoTameEnabled", autoTameEnabled);
        threatEmergencyRetreatEnabled = parseBoolean(properties, "threatEmergencyRetreatEnabled", threatEmergencyRetreatEnabled);
        threatDetectionRadius = clamp(parseInt(properties, "threatDetectionRadius", threatDetectionRadius), 4, 32);
        threatRetreatHealth = clamp(parseFloat(properties, "threatRetreatHealth", threatRetreatHealth), 2.0f, 36.0f);
        autoRespawnEnabled = parseBoolean(properties, "autoRespawnEnabled", autoRespawnEnabled);
        deathStoneRecoveryEnabled = parseBoolean(properties, "deathStoneRecoveryEnabled", deathStoneRecoveryEnabled);
        deathItemPickupEnabled = parseBoolean(properties, "deathItemPickupEnabled", deathItemPickupEnabled);
        inventoryAutoDumpEnabled = parseBoolean(properties, "inventoryAutoDumpEnabled", inventoryAutoDumpEnabled);
        inventoryDumpFreeSlots = clamp(parseInt(properties, "inventoryDumpFreeSlots", inventoryDumpFreeSlots), 1, 12);
        inventoryDumpPoints = readString(properties, "inventoryDumpPoints", inventoryDumpPoints, 8192);
        inventoryRestockEnabled = parseBoolean(properties, "inventoryRestockEnabled", inventoryRestockEnabled);
        inventoryRestockRules = readString(properties, "inventoryRestockRules", inventoryRestockRules, 4096);
        cobbleSellEnabled = parseBoolean(properties, "cobbleSellEnabled", cobbleSellEnabled);
        cobbleSellTriggerCount = clamp(parseInt(properties, "cobbleSellTriggerCount", cobbleSellTriggerCount), 0, 1000000);
        cobbleSellUnitPrice = clamp(parseDouble(properties, "cobbleSellUnitPrice", cobbleSellUnitPrice), 0.0D, 100000000.0D);
        cobbleSellTriggerValue = clamp(parseDouble(properties, "cobbleSellTriggerValue", cobbleSellTriggerValue), 0.0D, 100000000.0D);
        cobbleSellCommand = readString(properties, "cobbleSellCommand", cobbleSellCommand, 128);
        cobbleSellAfterAction = readString(properties, "cobbleSellAfterAction", cobbleSellAfterAction, 16).toUpperCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("STOP", "HOME", "CONTINUE").contains(cobbleSellAfterAction)) cobbleSellAfterAction = "CONTINUE";
        shopPurchaseEnabled = parseBoolean(properties, "shopPurchaseEnabled", shopPurchaseEnabled);
        shopPurchaseCommand = readString(properties, "shopPurchaseCommand", shopPurchaseCommand, 128);
        shopPurchaseSlots = readString(properties, "shopPurchaseSlots", shopPurchaseSlots, 128);
        shopPurchaseExpectedNames = readString(properties, "shopPurchaseExpectedNames", shopPurchaseExpectedNames, 512);
        shopPurchaseDurabilityPercent = clamp(parseInt(properties, "shopPurchaseDurabilityPercent", shopPurchaseDurabilityPercent), 1, 100);
        survivalAutoEatEnabled = parseBoolean(properties, "survivalAutoEatEnabled", survivalAutoEatEnabled);
        survivalAutoReturnHomeEnabled = parseBoolean(properties, "survivalAutoReturnHomeEnabled", survivalAutoReturnHomeEnabled);
        serverHomeCommandEnabled = parseBoolean(properties, "serverHomeCommandEnabled", serverHomeCommandEnabled);
        serverHomeCommand = readString(properties, "serverHomeCommand", serverHomeCommand, 128);
        autoTotemEnabled = parseBoolean(properties, "autoTotemEnabled", autoTotemEnabled);

        if (macroSequence.isEmpty()) {
            macroSequence = "ATTACK:150,WAIT:350";
        }
        save();
    }

    public static void save() {
        normalizeStringSettings();
        Properties properties = new Properties();
        properties.setProperty("leftClickIntervalMs", Integer.toString(clamp(leftClickIntervalMs, 50, 5000)));
        properties.setProperty("leftClickHoldMode", Boolean.toString(leftClickHoldMode));
        properties.setProperty("rightClickIntervalMs", Integer.toString(clamp(rightClickIntervalMs, 50, 5000)));
        properties.setProperty("showHud", Boolean.toString(showHud));
        properties.setProperty("lastSettingsTab", lastSettingsTab);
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
        properties.setProperty("miningAutoDropJunkEnabled", Boolean.toString(miningAutoDropJunkEnabled));
        properties.setProperty("miningTrashItemIds", miningTrashItemIds);
        properties.setProperty("miningAutoLootChestsEnabled", Boolean.toString(miningAutoLootChestsEnabled));
        properties.setProperty("excavationFilter", excavationFilter);
        properties.setProperty("forestrySelector", forestrySelector);
        properties.setProperty("forestryQuantity", Integer.toString(clamp(forestryQuantity, 0, 100000)));
        properties.setProperty("forestryExploreRadius", Integer.toString(clamp(forestryExploreRadius, 1024, 65536)));
        properties.setProperty("forestryAutoDropJunkEnabled", Boolean.toString(forestryAutoDropJunkEnabled));
        properties.setProperty("forestryTrashItemIds", forestryTrashItemIds);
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
        properties.setProperty("waypointUseHorseEnabled", Boolean.toString(waypointUseHorseEnabled));
        properties.setProperty("explorationRadius", Integer.toString(clamp(explorationRadius, 32, 2048)));
        properties.setProperty("threatHandlingEnabled", Boolean.toString(threatHandlingEnabled));
        properties.setProperty("threatAvoidanceEnabled", Boolean.toString(threatAvoidanceEnabled));
        properties.setProperty("threatAutoDefenseEnabled", Boolean.toString(threatAutoDefenseEnabled));
        properties.setProperty("threatAfkProtectionEnabled", Boolean.toString(threatAfkProtectionEnabled));
        properties.setProperty("autoClutchEnabled", Boolean.toString(autoClutchEnabled));
        properties.setProperty("autoClutchSettingsMigrated", "true");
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
        properties.setProperty("cobbleSellEnabled", Boolean.toString(cobbleSellEnabled));
        properties.setProperty("cobbleSellTriggerCount", Integer.toString(clamp(cobbleSellTriggerCount, 0, 1000000)));
        properties.setProperty("cobbleSellUnitPrice", Double.toString(clamp(cobbleSellUnitPrice, 0.0D, 100000000.0D)));
        properties.setProperty("cobbleSellTriggerValue", Double.toString(clamp(cobbleSellTriggerValue, 0.0D, 100000000.0D)));
        properties.setProperty("cobbleSellCommand", cobbleSellCommand);
        properties.setProperty("cobbleSellAfterAction", cobbleSellAfterAction);
        properties.setProperty("shopPurchaseEnabled", Boolean.toString(shopPurchaseEnabled));
        properties.setProperty("shopPurchaseCommand", shopPurchaseCommand);
        properties.setProperty("shopPurchaseSlots", shopPurchaseSlots);
        properties.setProperty("shopPurchaseExpectedNames", shopPurchaseExpectedNames);
        properties.setProperty("shopPurchaseDurabilityPercent", Integer.toString(clamp(shopPurchaseDurabilityPercent, 1, 100)));
        properties.setProperty("survivalAutoEatEnabled", Boolean.toString(survivalAutoEatEnabled));
        properties.setProperty("survivalAutoReturnHomeEnabled", Boolean.toString(survivalAutoReturnHomeEnabled));
        properties.setProperty("serverHomeCommandEnabled", Boolean.toString(serverHomeCommandEnabled));
        properties.setProperty("serverHomeCommand", serverHomeCommand);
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

    private static void normalizeStringSettings() {
        macroSequence = sanitizeString(macroSequence, "ATTACK:150,WAIT:350,USE:150,WAIT:500", 4096);
        if (macroSequence.isEmpty()) macroSequence = "ATTACK:150,WAIT:350";

        autoToolPickaxePriority = sanitizeString(autoToolPickaxePriority, "stone,iron,diamond,netherite,gold,wood", 256);
        miningSelector = sanitizeString(miningSelector, "#minecraft:ores", 512);
        excavationFilter = sanitizeString(excavationFilter, "all_safe", 32).toLowerCase(java.util.Locale.ROOT);
        if (!excavationFilter.equals("stone") && !excavationFilter.equals("soil") && !excavationFilter.equals("all_safe")) {
            excavationFilter = "stone";
        }

        forestrySelector = sanitizeString(forestrySelector, "*", 512);
        farmPickupFilter = sanitizeString(farmPickupFilter, "DEFAULT", 512);
        if (farmPickupFilter.isEmpty()) farmPickupFilter = "DEFAULT";
        itemPickupFilter = sanitizeString(itemPickupFilter, "*", 512);
        if (itemPickupFilter.isEmpty()) itemPickupFilter = "*";

        builderSchematicPath = sanitizeString(builderSchematicPath, "", 2048);
        builderRotation = sanitizeString(builderRotation, "NONE", 32).toUpperCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("NONE", "CLOCKWISE_90", "CLOCKWISE_180", "COUNTERCLOCKWISE_90").contains(builderRotation)) {
            builderRotation = "NONE";
        }
        builderOriginDimension = sanitizeString(builderOriginDimension, "", 128);
        waypointName = sanitizeString(waypointName, "Home", 64);
        waypointTarget = sanitizeString(waypointTarget, "Home", 256);
        waypointRoute = sanitizeString(waypointRoute, "", 4096);
        inventoryDumpPoints = sanitizeString(inventoryDumpPoints, "", 8192);
        serverHomeCommand = sanitizeString(serverHomeCommand, "/home home", 128);
        if (serverHomeCommand.contains("\n") || serverHomeCommand.contains("\r")) serverHomeCommand = "/home home";
        inventoryRestockRules = sanitizeString(inventoryRestockRules, "minecraft:torch=64,minecraft:cooked_beef=32", 4096);
        cobbleSellCommand = sanitizeString(cobbleSellCommand, "/sellgui", 128);
        if (cobbleSellCommand.isEmpty() || cobbleSellCommand.contains("\\n") || cobbleSellCommand.contains("\\r")) {
            cobbleSellCommand = "/sellgui";
        }
        cobbleSellAfterAction = sanitizeString(cobbleSellAfterAction, "CONTINUE", 16).toUpperCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("STOP", "HOME", "CONTINUE").contains(cobbleSellAfterAction)) cobbleSellAfterAction = "CONTINUE";
        shopPurchaseCommand = sanitizeString(shopPurchaseCommand, "/shop", 128);
        if (shopPurchaseCommand.isEmpty() || shopPurchaseCommand.contains("\n") || shopPurchaseCommand.contains("\r")) shopPurchaseCommand = "/shop";
        shopPurchaseSlots = sanitizeString(shopPurchaseSlots, "23,11,13", 128);
        shopPurchaseExpectedNames = sanitizeString(shopPurchaseExpectedNames, "Tools & Combat|Tools|Copper Pick", 512);
    }

    private static String readString(Properties properties, String key, String fallback, int maximumLength) {
        return sanitizeString(properties.getProperty(key), fallback, maximumLength);
    }

    private static String sanitizeString(String value, String fallback, int maximumLength) {
        String safeFallback = fallback == null ? "" : fallback.trim();
        if (safeFallback.length() > maximumLength) {
            safeFallback = safeFallback.substring(0, maximumLength);
        }

        if (value == null) return safeFallback;
        String normalized = value.trim();
        return normalized.length() > maximumLength ? safeFallback : normalized;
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

    private static double parseDouble(Properties properties, String key, double fallback) {
        try {
            double value = Double.parseDouble(properties.getProperty(key, Double.toString(fallback)).trim());
            return Double.isFinite(value) ? value : fallback;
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

    private static double clamp(double value, double minimum, double maximum) {
        return Double.isFinite(value) ? Math.max(minimum, Math.min(maximum, value)) : minimum;
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static float clamp(float value, float minimum, float maximum) {
        return Float.isFinite(value) ? Math.max(minimum, Math.min(maximum, value)) : minimum;
    }
}
