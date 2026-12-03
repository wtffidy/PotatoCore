package com.tato.potatocraft.client;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class ClientConfig {
    private static final Path CONFIG_PATH = Path.of("config", "potatocraft-client.properties");

    public static int leftClickIntervalMs = 120;
    public static int rightClickIntervalMs = 250;
    public static float zoomFactor = 4.0F;
    public static boolean showHud = true;
    public static boolean warnLowDurability = true;
    public static int durabilityWarningPercent = 15;
    public static boolean loopMacro = true;
    public static String macroSequence = "ATTACK:150,WAIT:350,USE:150,WAIT:500";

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
            zoomFactor = clamp(parseFloat(properties, "zoomFactor", zoomFactor), 2.0F, 10.0F);
            showHud = Boolean.parseBoolean(properties.getProperty("showHud", Boolean.toString(showHud)));
            warnLowDurability = Boolean.parseBoolean(properties.getProperty("warnLowDurability", Boolean.toString(warnLowDurability)));
            durabilityWarningPercent = clamp(parseInt(properties, "durabilityWarningPercent", durabilityWarningPercent), 1, 100);
            loopMacro = Boolean.parseBoolean(properties.getProperty("loopMacro", Boolean.toString(loopMacro)));
            macroSequence = properties.getProperty("macroSequence", macroSequence).trim();

            if (macroSequence.isEmpty()) {
                macroSequence = "ATTACK:150,WAIT:350";
            }
        } catch (IOException exception) {
            System.err.println("[PotatoCraft] Could not load client configuration: " + exception.getMessage());
        }

        save();
    }

    public static void save() {
        Properties properties = new Properties();
        properties.setProperty("leftClickIntervalMs", Integer.toString(clamp(leftClickIntervalMs, 50, 5000)));
        properties.setProperty("rightClickIntervalMs", Integer.toString(clamp(rightClickIntervalMs, 50, 5000)));
        properties.setProperty("zoomFactor", Float.toString(clamp(zoomFactor, 2.0F, 10.0F)));
        properties.setProperty("showHud", Boolean.toString(showHud));
        properties.setProperty("warnLowDurability", Boolean.toString(warnLowDurability));
        properties.setProperty("durabilityWarningPercent", Integer.toString(clamp(durabilityWarningPercent, 1, 100)));
        properties.setProperty("loopMacro", Boolean.toString(loopMacro));
        properties.setProperty("macroSequence", macroSequence);

        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (Writer writer = Files.newBufferedWriter(CONFIG_PATH)) {
                properties.store(writer, "PotatoCraft 26.3 client configuration");
            }
        } catch (IOException exception) {
            System.err.println("[PotatoCraft] Could not save client configuration: " + exception.getMessage());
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
            return Float.parseFloat(properties.getProperty(key, Float.toString(fallback)).trim());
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
