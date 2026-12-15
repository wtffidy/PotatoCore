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
    public static final int LAYOUT_VERSION = 4;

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

            if (data.layoutVersion < 3) {
                // Older versions pinned the entire card to the top-left by default.
                // Migrate that default to the opposite corner to avoid covering the vanilla HUD.
                data.hudAnchor = PotatoSalesHud.HudAnchor.TOP_RIGHT.name();
                data.hudScale = Math.min(data.hudScale, 0.85F);
                data.offsetX = 0;
                data.offsetY = 0;
                data.layoutVersion = 3;
            }

            if (data.layoutVersion < 4) {
                // Reserve one receipt row for the new batch-total header without
                // overriding layouts the user has already moved manually.
                if (isDefaultLayout(data.saleItemIcon, 8.0F, 72.0F, 0.80F)) data.saleItemIcon.y = 90.0F;
                if (isDefaultLayout(data.saleLineText, 30.0F, 72.0F, 0.80F)) data.saleLineText.y = 90.0F;
                data.layoutVersion = 4;
            }

            if (data.hudAnchor == null || data.hudAnchor.isBlank()) {
                data.hudAnchor = PotatoSalesHud.HudAnchor.TOP_RIGHT.name();
            }
            data.hudScale = clamp(data.hudScale, 0.5F, 2.0F);
            data.offsetX = clamp(data.offsetX, -4096, 4096);
            data.offsetY = clamp(data.offsetY, -4096, 4096);
            data.historyTimeoutSeconds = clamp(data.historyTimeoutSeconds, 0, 120);
            data.receiptHoldSeconds = clamp(data.receiptHoldSeconds, 1, 30);
            data.receiptFadeMillis = clamp(data.receiptFadeMillis, 200, 5_000);
            data.background = data.background == null ? PartLayout.background() : data.background;
            data.header = data.header == null ? PartLayout.header() : data.header;
            data.potatoIcon = data.potatoIcon == null ? PartLayout.potatoIcon() : data.potatoIcon;
            data.soldText = data.soldText == null ? PartLayout.soldText() : data.soldText;
            data.coinIcon = data.coinIcon == null ? PartLayout.coinIcon() : data.coinIcon;
            data.moneyText = data.moneyText == null ? PartLayout.moneyText() : data.moneyText;
            data.saleHistoryBackground = data.saleHistoryBackground == null ? PartLayout.saleHistoryBackground() : data.saleHistoryBackground;
            data.saleItemIcon = data.saleItemIcon == null ? PartLayout.saleItemIcon() : data.saleItemIcon;
            data.saleLineText = data.saleLineText == null ? PartLayout.saleLineText() : data.saleLineText;
            sanitize(data.background);
            sanitize(data.header);
            sanitize(data.potatoIcon);
            sanitize(data.soldText);
            sanitize(data.coinIcon);
            sanitize(data.moneyText);
            sanitize(data.saleHistoryBackground);
            sanitize(data.saleItemIcon);
            sanitize(data.saleLineText);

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

    private static boolean isDefaultLayout(PartLayout layout, float x, float y, float scale) {
        return layout != null
            && Math.abs(layout.x - x) < 0.01F
            && Math.abs(layout.y - y) < 0.01F
            && Math.abs(layout.scale - scale) < 0.01F;
    }

    private static void sanitize(PartLayout layout) {
        layout.x = clamp(layout.x, -4096.0F, 4096.0F);
        layout.y = clamp(layout.y, -4096.0F, 4096.0F);
        layout.scale = clamp(layout.scale, 0.25F, 3.0F);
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
        public String hudAnchor = PotatoSalesHud.HudAnchor.TOP_RIGHT.name();
        public float hudScale = 0.85F;
        public int offsetX;
        public int offsetY;
        public int layoutVersion = LAYOUT_VERSION;
        public int historyTimeoutSeconds = 8;
        public boolean autoFade = true;
        public int receiptHoldSeconds = 5;
        public int receiptFadeMillis = 1_200;

        public PartLayout background = PartLayout.background();
        public PartLayout header = PartLayout.header();
        public PartLayout potatoIcon = PartLayout.potatoIcon();
        public PartLayout soldText = PartLayout.soldText();
        public PartLayout coinIcon = PartLayout.coinIcon();
        public PartLayout moneyText = PartLayout.moneyText();
        public PartLayout saleHistoryBackground = PartLayout.saleHistoryBackground();
        public PartLayout saleItemIcon = PartLayout.saleItemIcon();
        public PartLayout saleLineText = PartLayout.saleLineText();
    }

    public static final class PartLayout {
        public float x;
        public float y;
        public float scale = 1.0F;

        public PartLayout() {
        }

        public PartLayout(float x, float y, float scale) {
            this.x = x;
            this.y = y;
            this.scale = scale;
        }

        public static PartLayout background() {
            return new PartLayout(0.0F, 0.0F, 1.0F);
        }

        public static PartLayout header() {
            return new PartLayout(14.0F, 7.0F, 1.0F);
        }

        public static PartLayout potatoIcon() {
            return new PartLayout(12.0F, 22.0F, 1.0F);
        }

        public static PartLayout soldText() {
            return new PartLayout(33.0F, 26.0F, 1.0F);
        }

        public static PartLayout coinIcon() {
            return new PartLayout(12.0F, 41.0F, 1.0F);
        }

        public static PartLayout moneyText() {
            return new PartLayout(33.0F, 45.0F, 1.0F);
        }

        public static PartLayout saleHistoryBackground() {
            return new PartLayout(0.0F, 68.0F, 0.90F);
        }

        public static PartLayout saleItemIcon() {
            return new PartLayout(8.0F, 90.0F, 0.80F);
        }

        public static PartLayout saleLineText() {
            return new PartLayout(30.0F, 90.0F, 0.80F);
        }
    }
}
