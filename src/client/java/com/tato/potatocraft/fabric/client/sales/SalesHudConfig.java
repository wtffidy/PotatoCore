package com.tato.potatocraft.fabric.client.sales;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class SalesHudConfig {
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("saleshud.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private SalesHudConfig() {
    }

    public static Data load() {
        if (!Files.exists(CONFIG_PATH)) {
            Data defaults = new Data();
            save(defaults);
            return defaults;
        }

        try {
            Data data = GSON.fromJson(Files.readString(CONFIG_PATH, StandardCharsets.UTF_8), Data.class);
            if (data == null) {
                throw new JsonParseException("Configuration file contains no JSON object.");
            }

            data.itemsSold = Math.max(0, data.itemsSold);
            data.totalEarned = Double.isFinite(data.totalEarned) ? Math.max(0.0D, data.totalEarned) : 0.0D;
            if (data.hudAnchor == null || data.hudAnchor.isBlank()) {
                data.hudAnchor = PotatoSalesHud.HudAnchor.TOP_LEFT.name();
            }
            data.hudScale = clamp(data.hudScale, 0.5F, 2.0F);
            data.offsetX = clamp(data.offsetX, -200, 200);
            data.offsetY = clamp(data.offsetY, -200, 200);
            return data;
        } catch (IOException | JsonParseException | IllegalStateException exception) {
            try {
                Files.copy(CONFIG_PATH, CONFIG_PATH.resolveSibling("saleshud.json.corrupt"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException backupException) {
                System.err.println("[Spud Ledger] Could not back up the invalid configuration: " + backupException.getMessage());
            }
            System.err.println("[Spud Ledger] Invalid configuration; defaults restored: " + exception.getMessage());
            Data defaults = new Data();
            save(defaults);
            return defaults;
        }
    }

    public static void save(Data data) {
        if (data == null) {
            return;
        }

        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Path temporaryPath = CONFIG_PATH.resolveSibling("saleshud.json.tmp");
            Files.writeString(temporaryPath, GSON.toJson(data), StandardCharsets.UTF_8);
            try {
                Files.move(temporaryPath, CONFIG_PATH, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporaryPath, CONFIG_PATH, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            System.err.println("[Spud Ledger] Could not save configuration: " + exception.getMessage());
        }
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static float clamp(float value, float minimum, float maximum) {
        if (!Float.isFinite(value)) {
            return minimum;
        }
        return Math.max(minimum, Math.min(maximum, value));
    }

    public static final class Data {
        public int itemsSold;
        public double totalEarned;
        public boolean hudEnabled = true;
        public String hudAnchor = PotatoSalesHud.HudAnchor.TOP_LEFT.name();
        public float hudScale = 0.85F;
        public int offsetX;
        public int offsetY;
    }
}
