package com.tato.potatocraft.fabric.client.sales;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.text.NumberFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class PotatoSalesHud implements ClientModInitializer {
    public static int itemsSold;
    public static double totalEarned;
    public static boolean hudEnabled = true;
    public static HudAnchor hudAnchor = HudAnchor.TOP_RIGHT;
    public static float hudScale = 0.85F;
    public static int offsetX;
    public static int offsetY;

    private static SalesHudConfig.Data configData = new SalesHudConfig.Data();
    private static long lastSaleTimeMs;
    private static double lastSaleAmount;
    private static final long FLASH_DURATION_MS = 450L;
    private static final int DEFAULT_HISTORY_TIMEOUT_SECONDS = 8;
    private static final int BASE_WIDTH = 166;
    private static final int CARD_HEIGHT = 64;
    private static final int RIGHT_PADDING = 14;
    private static final int ICON_SIZE = 16;
    private static final int SCREEN_MARGIN = 12;
    private static final int MAX_VISIBLE_SALES = 4;
    private static final int SALE_ROW_HEIGHT = 18;
    private static final ArrayDeque<SaleLine> RECENT_SALES = new ArrayDeque<>();

    private static final Identifier HUD_ELEMENT_ID =
        Identifier.fromNamespaceAndPath("potatocraft", "spud_ledger_hud");
    private static final Identifier CARD_SPRITE =
        Identifier.fromNamespaceAndPath("saleshud", "potato_card");
    private static final Identifier COIN_SPRITE =
        Identifier.fromNamespaceAndPath("saleshud", "potato_coin");

    private static final KeyMapping.Category KEY_CATEGORY = KeyMapping.Category.register(
        Identifier.fromNamespaceAndPath("potatocraft", "sales_hud")
    );
    private static final KeyMapping TOGGLE_HUD_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
        "key.potatocraft.sales_hud_toggle",
        InputConstants.Type.KEYBOARD,
        InputConstants.KEY_H,
        KEY_CATEGORY
    ));
    private static final KeyMapping RESET_HUD_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
        "key.potatocraft.sales_hud_reset",
        InputConstants.Type.KEYBOARD,
        InputConstants.UNKNOWN.getValue(),
        KEY_CATEGORY
    ));
    private static final KeyMapping OPEN_LAYOUT_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
        "key.potatocraft.sales_hud_layout",
        InputConstants.Type.KEYBOARD,
        InputConstants.UNKNOWN.getValue(),
        KEY_CATEGORY
    ));
    private static final KeyMapping CLEAR_HISTORY_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
        "key.potatocraft.sales_hud_clear_history",
        InputConstants.Type.KEYBOARD,
        InputConstants.KEY_J,
        KEY_CATEGORY
    ));

    @Override
    public void onInitializeClient() {
        configData = SalesHudConfig.load();
        applyConfig(configData);

        InventoryDeltaTracker.register();
        SalesChatListener.register();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (TOGGLE_HUD_KEY.consumeClick()) {
                toggleHud(client);
            }
            while (RESET_HUD_KEY.consumeClick()) {
                resetStats();
                sendActionbarFeedback(client, "§6[Spud Ledger] §eSales totals reset to 0!");
            }
            while (OPEN_LAYOUT_KEY.consumeClick()) {
                if (client.gui.screen() == null) {
                    client.gui.setScreen(new SalesHudConfigScreen(null));
                }
            }
            while (CLEAR_HISTORY_KEY.consumeClick()) {
                clearRecentSales();
                sendActionbarFeedback(client, "§6[Spud Ledger] §eRecent sale list cleared");
            }
            expireRecentSales();
        });

        registerClientCommands();

        HudElementRegistry.addLast(HUD_ELEMENT_ID, this::renderPotatoHud);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> saveStats());
    }

    private static void registerClientCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(ClientCommands.literal("saleshud")
                .then(ClientCommands.literal("toggle")
                    .executes(context -> {
                        toggleHud(Minecraft.getInstance());
                        return 1;
                    }))
                .then(ClientCommands.literal("reset")
                    .executes(context -> {
                        resetStats();
                        context.getSource().sendFeedback(Component.literal("[Spud Ledger] Sales totals reset to 0."));
                        return 1;
                    }))
                .then(ClientCommands.literal("edit")
                    .executes(context -> {
                        Minecraft.getInstance().gui.setScreen(new SalesHudConfigScreen(Minecraft.getInstance().gui.screen()));
                        return 1;
                    }))
                .then(ClientCommands.literal("clear")
                    .executes(context -> {
                        clearRecentSales();
                        context.getSource().sendFeedback(Component.literal("[Spud Ledger] Recent sale list cleared."));
                        return 1;
                    }))
                .then(ClientCommands.literal("add")
                    .then(ClientCommands.argument("quantity", IntegerArgumentType.integer(1))
                        .then(ClientCommands.argument("earnings", DoubleArgumentType.doubleArg(0.01D))
                            .executes(context -> {
                                int quantity = IntegerArgumentType.getInteger(context, "quantity");
                                double earnings = DoubleArgumentType.getDouble(context, "earnings");
                                recordSale(quantity, earnings);
                                context.getSource().sendFeedback(Component.literal(String.format(
                                    Locale.US,
                                    "[Spud Ledger] Recorded +%d sold (+$%,.2f).",
                                    quantity,
                                    earnings
                                )));
                                return 1;
                            })))))
        );
    }

    private static void toggleHud(Minecraft client) {
        hudEnabled = !hudEnabled;
        saveStats();
        sendActionbarFeedback(
            client,
            hudEnabled ? "§6[Spud Ledger] §aHUD enabled" : "§6[Spud Ledger] §cHUD hidden"
        );
    }

    private static void sendActionbarFeedback(Minecraft client, String message) {
        if (client != null && client.player != null) {
            client.gui.hud.setOverlayMessage(Component.literal(message), true);
        }
    }

    /** Records a sale when only the total quantity and earnings are known. */
    public static void recordSale(int quantity, double earnings) {
        recordSale(Map.of(), quantity, earnings);
    }

    /** Records sold item identities and quantities without assigning an aggregate total to one item. */
    public static void recordSale(Map<net.minecraft.world.item.Item, Integer> soldItems, int fallbackQuantity, double earnings) {
        recordSale(soldItems, fallbackQuantity, earnings, Map.of());
    }

    /** Records item-level earnings only when the server explicitly reports a price for that item. */
    public static void recordSale(
        Map<net.minecraft.world.item.Item, Integer> soldItems,
        int fallbackQuantity,
        double earnings,
        Map<net.minecraft.world.item.Item, Double> itemEarnings
    ) {
        if (!Double.isFinite(earnings) || earnings <= 0.0D) return;

        List<SaleLine> saleLines = new ArrayList<>();
        int soldQuantity = 0;
        if (soldItems != null && !soldItems.isEmpty()) {
            List<Map.Entry<net.minecraft.world.item.Item, Integer>> sortedItems = new ArrayList<>(soldItems.entrySet());
            sortedItems.sort(Comparator.comparing(
                (Map.Entry<net.minecraft.world.item.Item, Integer> entry) -> new ItemStack(entry.getKey()).getHoverName().getString(),
                String.CASE_INSENSITIVE_ORDER
            ));
            for (Map.Entry<net.minecraft.world.item.Item, Integer> entry : sortedItems) {
                int quantity = entry.getValue() == null ? 0 : entry.getValue();
                if (entry.getKey() == null || quantity <= 0) continue;
                String itemName = new ItemStack(entry.getKey()).getHoverName().getString();
                Double itemAmount = itemEarnings == null ? null : itemEarnings.get(entry.getKey());
                boolean hasItemAmount = itemAmount != null && Double.isFinite(itemAmount) && itemAmount >= 0.0D;
                saleLines.add(new SaleLine(entry.getKey(), itemName, quantity,
                    hasItemAmount ? itemAmount : 0.0D, hasItemAmount));
                soldQuantity = Math.addExact(soldQuantity, quantity);
            }
        }

        int reportedQuantity = Math.max(0, fallbackQuantity);
        if (saleLines.isEmpty()) {
            soldQuantity = Math.max(1, reportedQuantity);
            saleLines.add(new SaleLine(null, "Unknown item", soldQuantity, earnings, true));
        } else if (reportedQuantity > soldQuantity) {
            saleLines.add(new SaleLine(null, "Unknown item", reportedQuantity - soldQuantity, 0.0D, false));
            soldQuantity = reportedQuantity;
        }

        itemsSold = Math.addExact(itemsSold, soldQuantity);
        totalEarned += earnings;
        RECENT_SALES.clear();
        lastSaleAmount = earnings;
        lastSaleTimeMs = System.currentTimeMillis();
        for (SaleLine saleLine : saleLines) RECENT_SALES.addLast(saleLine);
        while (RECENT_SALES.size() > MAX_VISIBLE_SALES) RECENT_SALES.removeFirst();
        saveStats();
        playSaleSound();
    }

    public static int getHistoryTimeoutSeconds() {
        return configData.historyTimeoutSeconds;
    }

    public static void setHistoryTimeoutSeconds(int seconds) {
        configData.historyTimeoutSeconds = Math.max(0, Math.min(120, seconds));
        saveSettings();
    }

    public static boolean isReceiptAutoFadeEnabled() {
        return configData.autoFade;
    }

    public static void setReceiptAutoFadeEnabled(boolean enabled) {
        configData.autoFade = enabled;
        saveSettings();
    }

    public static int getReceiptHoldSeconds() {
        return configData.receiptHoldSeconds;
    }

    public static void setReceiptHoldSeconds(int seconds) {
        configData.receiptHoldSeconds = Math.max(1, Math.min(30, seconds));
        saveSettings();
    }

    /** Clears only the temporary recent-sale list, preserving lifetime totals. */
    public static void clearRecentSales() {
        RECENT_SALES.clear();
        lastSaleAmount = 0.0D;
        lastSaleTimeMs = 0L;
    }

    private static void expireRecentSales() {
        if (lastSaleTimeMs <= 0L || RECENT_SALES.isEmpty()) {
            return;
        }

        long elapsed = System.currentTimeMillis() - lastSaleTimeMs;
        long timeoutMillis = configData.autoFade
            ? configData.receiptHoldSeconds * 1_000L + configData.receiptFadeMillis
            : configData.historyTimeoutSeconds * 1_000L;
        if (!configData.autoFade && configData.historyTimeoutSeconds == 0) {
            return;
        }
        if (elapsed >= timeoutMillis) {
            clearRecentSales();
        }
    }

    private static int getReceiptAlpha(boolean preview) {
        if (preview || !configData.autoFade || lastSaleTimeMs <= 0L) {
            return 255;
        }

        long elapsed = Math.max(0L, System.currentTimeMillis() - lastSaleTimeMs);
        long fadeStart = configData.receiptHoldSeconds * 1_000L;
        if (elapsed <= fadeStart) {
            return 255;
        }

        float progress = (float) (elapsed - fadeStart) / Math.max(1, configData.receiptFadeMillis);
        return Math.clamp(Math.round((1.0F - progress) * 255.0F), 0, 255);
    }

    private static int withOpacity(int color, int opacity) {
        int originalAlpha = (color >>> 24) & 0xFF;
        int alpha = originalAlpha * Math.clamp(opacity, 0, 255) / 255;
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    private static String receiptHeaderText(boolean preview) {
        double amount = RECENT_SALES.isEmpty() && preview ? 12.50D : lastSaleAmount;
        return "Last Sale  +$" + String.format(Locale.US, "%,.2f", amount);
    }

    /** Resets sales totals without changing HUD visibility or layout settings. */
    public static void resetStats() {
        itemsSold = 0;
        totalEarned = 0.0D;
        saveStats();
    }

    /** Persists the current HUD state and sales totals. */
    public static void saveStats() {
        configData.itemsSold = Math.max(0, itemsSold);
        configData.totalEarned = Double.isFinite(totalEarned) ? Math.max(0.0D, totalEarned) : 0.0D;
        configData.hudEnabled = hudEnabled;
        configData.hudAnchor = hudAnchor.name();
        configData.hudScale = hudScale;
        configData.offsetX = offsetX;
        configData.offsetY = offsetY;
        SalesHudConfig.save(configData);
    }

    /** Saves layout settings changed by the config screen. */
    public static void saveSettings() {
        hudScale = clamp(hudScale, 0.5F, 2.0F);
        offsetX = clamp(offsetX, -4096, 4096);
        offsetY = clamp(offsetY, -4096, 4096);
        sanitizeLayouts();
        configData.layoutVersion = SalesHudConfig.LAYOUT_VERSION;
        configData.historyTimeoutSeconds = Math.max(0, Math.min(120, configData.historyTimeoutSeconds));
        configData.receiptHoldSeconds = Math.max(1, Math.min(30, configData.receiptHoldSeconds));
        configData.receiptFadeMillis = Math.max(200, Math.min(5_000, configData.receiptFadeMillis));
        saveStats();
    }

    /** Returns the editable position and scale settings for one HUD element. */
    public static SalesHudConfig.PartLayout getLayout(HudPart part) {
        return switch (part) {
            case BACKGROUND -> configData.background;
            case HEADER -> configData.header;
            case POTATO_ICON -> configData.potatoIcon;
            case SOLD_TEXT -> configData.soldText;
            case COIN_ICON -> configData.coinIcon;
            case MONEY_TEXT -> configData.moneyText;
            case SALE_HISTORY_BACKGROUND -> configData.saleHistoryBackground;
            case SALE_ITEM_ICON -> configData.saleItemIcon;
            case SALE_LINE_TEXT -> configData.saleLineText;
            case WHOLE_HUD -> null;
        };
    }

    /** Resets element positions, scales, and the overall HUD placement without resetting sales. */
    public static void resetLayout() {
        configData.background = SalesHudConfig.PartLayout.background();
        configData.header = SalesHudConfig.PartLayout.header();
        configData.potatoIcon = SalesHudConfig.PartLayout.potatoIcon();
        configData.soldText = SalesHudConfig.PartLayout.soldText();
        configData.coinIcon = SalesHudConfig.PartLayout.coinIcon();
        configData.moneyText = SalesHudConfig.PartLayout.moneyText();
        configData.saleHistoryBackground = SalesHudConfig.PartLayout.saleHistoryBackground();
        configData.saleItemIcon = SalesHudConfig.PartLayout.saleItemIcon();
        configData.saleLineText = SalesHudConfig.PartLayout.saleLineText();
        hudAnchor = HudAnchor.TOP_RIGHT;
        hudScale = 0.85F;
        offsetX = 0;
        offsetY = 0;
        saveSettings();
    }

    /** Computes the base screen position used by all independently positioned HUD elements. */
    public static float getHudOriginX(int screenWidth, int cardWidth) {
        float backgroundScale = hudScale * configData.background.scale;
        float anchorX = switch (hudAnchor) {
            case TOP_LEFT, BOTTOM_LEFT -> SCREEN_MARGIN;
            case TOP_RIGHT, BOTTOM_RIGHT -> screenWidth - (cardWidth * backgroundScale) - SCREEN_MARGIN;
        };
        return anchorX + offsetX;
    }

    public static float getHudOriginY(int screenHeight) {
        float backgroundScale = hudScale * configData.background.scale;
        float anchorY = switch (hudAnchor) {
            case TOP_LEFT, TOP_RIGHT -> SCREEN_MARGIN;
            case BOTTOM_LEFT, BOTTOM_RIGHT -> screenHeight - (CARD_HEIGHT * backgroundScale) - SCREEN_MARGIN;
        };
        int historyHeight = getHistoryRowCount(true) > 0
            ? Math.round((getHistoryRowCount(true) * SALE_ROW_HEIGHT + 6) * configData.saleHistoryBackground.scale)
            : 0;
        if (hudAnchor == HudAnchor.BOTTOM_LEFT || hudAnchor == HudAnchor.BOTTOM_RIGHT) {
            anchorY -= historyHeight * hudScale;
        }
        return anchorY + offsetY;
    }

    /** Returns the bounds of a component in real GUI coordinates for preview hit-testing. */
    public static PartBounds getPartBounds(Minecraft client, HudPart part, float originX, float originY, int cardWidth) {
        if (part == HudPart.WHOLE_HUD) {
            SalesHudConfig.PartLayout background = configData.background;
            float scale = hudScale * background.scale;
            float historyHeight = (getHistoryRowCount(true) * SALE_ROW_HEIGHT + 6)
                * hudScale * configData.saleHistoryBackground.scale;
            return new PartBounds(originX + background.x * hudScale, originY + background.y * hudScale,
                cardWidth * scale, CARD_HEIGHT * scale + historyHeight);
        }

        SalesHudConfig.PartLayout layout = getLayout(part);
        Component text = switch (part) {
            case HEADER -> headerText();
            case SOLD_TEXT -> soldText();
            case MONEY_TEXT -> moneyText();
            case SALE_LINE_TEXT -> Component.literal(getPreviewSaleLineText());
            default -> null;
        };
        float scale = hudScale * layout.scale;
        float width = switch (part) {
            case BACKGROUND, SALE_HISTORY_BACKGROUND -> cardWidth * scale;
            case HEADER, SOLD_TEXT, MONEY_TEXT, SALE_LINE_TEXT -> client.font.width(text) * scale;
            case POTATO_ICON, COIN_ICON, SALE_ITEM_ICON -> ICON_SIZE * scale;
            case WHOLE_HUD -> cardWidth * scale;
        };
        float height = switch (part) {
            case BACKGROUND -> CARD_HEIGHT * scale;
            case SALE_HISTORY_BACKGROUND -> Math.max(SALE_ROW_HEIGHT, getHistoryRowCount(true) * SALE_ROW_HEIGHT + 6) * scale;
            case HEADER, SOLD_TEXT, MONEY_TEXT, SALE_LINE_TEXT -> client.font.lineHeight * scale;
            case POTATO_ICON, COIN_ICON, SALE_ITEM_ICON -> ICON_SIZE * scale;
            case WHOLE_HUD -> CARD_HEIGHT * scale;
        };
        return new PartBounds(originX + layout.x * hudScale, originY + layout.y * hudScale,
            Math.max(1.0F, width), Math.max(1.0F, height));
    }

    public static int computeCardWidth(Minecraft client) {
        Component header = headerText();
        Component soldText = soldText();
        Component moneyText = moneyText();

        int textLeftOffset = 33;
        int receiptWidth = client.font.width(Component.literal(receiptHeaderText(true))) + 12;
        int maxTextWidth = Math.max(
            receiptWidth,
            Math.max(
                client.font.width(header) - (textLeftOffset - 14),
                Math.max(
                    Math.max(client.font.width(soldText), client.font.width(moneyText)),
                    getSaleLines(true).stream().mapToInt(line -> client.font.width(saleLineText(line))).max().orElse(0) - 30
                )
            )
        );
        return Math.max(BASE_WIDTH, textLeftOffset + maxTextWidth + RIGHT_PADDING);
    }

    /**
     * Draws the background and each label/icon as an independent, positionable and resizable element.
     * The live HUD and config preview deliberately share this exact renderer.
     */
    public static void renderPotatoCard(
        GuiGraphicsExtractor graphics,
        Minecraft client,
        float originX,
        float originY,
        int cardWidth,
        boolean showFlash,
        HudPart highlightedPart
    ) {
        drawBackground(graphics, originX, originY, cardWidth, showFlash);
        drawTextPart(graphics, client, HudPart.HEADER, headerText(), originX, originY);
        drawItemPart(graphics, HudPart.POTATO_ICON, Items.POTATO, originX, originY);
        drawTextPart(graphics, client, HudPart.SOLD_TEXT, soldText(), originX, originY);
        drawSpritePart(graphics, HudPart.COIN_ICON, COIN_SPRITE, originX, originY);
        drawTextPart(graphics, client, HudPart.MONEY_TEXT, moneyText(), originX, originY);
        drawSalesHistory(graphics, client, originX, originY, cardWidth, !showFlash);

        if (highlightedPart != null) {
            PartBounds bounds = getPartBounds(client, highlightedPart, originX, originY, cardWidth);
            graphics.outline(
                Math.round(bounds.x()),
                Math.round(bounds.y()),
                Math.max(1, Math.round(bounds.width())),
                Math.max(1, Math.round(bounds.height())),
                0xFF55E6C1
            );
        }
    }

    private static void drawBackground(
        GuiGraphicsExtractor graphics,
        float originX,
        float originY,
        int cardWidth,
        boolean showFlash
    ) {
        SalesHudConfig.PartLayout layout = configData.background;
        float scale = hudScale * layout.scale;
        float drawX = originX + layout.x * hudScale;
        float drawY = originY + layout.y * hudScale;

        graphics.pose().pushMatrix();
        graphics.pose().translate(drawX, drawY);
        graphics.pose().scale(scale, scale);
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, CARD_SPRITE, 0, 0, cardWidth, CARD_HEIGHT);
        if (showFlash) {
            renderGoldenFlashBorder(graphics, 0, 0, cardWidth, CARD_HEIGHT);
        }
        graphics.pose().popMatrix();
    }

    private static void drawTextPart(
        GuiGraphicsExtractor graphics,
        Minecraft client,
        HudPart part,
        Component text,
        float originX,
        float originY
    ) {
        SalesHudConfig.PartLayout layout = getLayout(part);
        graphics.pose().pushMatrix();
        graphics.pose().translate(originX + layout.x * hudScale, originY + layout.y * hudScale);
        graphics.pose().scale(hudScale * layout.scale, hudScale * layout.scale);
        graphics.text(client.font, text, 0, 0, 0xFFFFFFFF, true);
        graphics.pose().popMatrix();
    }

    private static void drawItemPart(
        GuiGraphicsExtractor graphics,
        HudPart part,
        net.minecraft.world.item.Item item,
        float originX,
        float originY
    ) {
        SalesHudConfig.PartLayout layout = getLayout(part);
        graphics.pose().pushMatrix();
        graphics.pose().translate(originX + layout.x * hudScale, originY + layout.y * hudScale);
        graphics.pose().scale(hudScale * layout.scale, hudScale * layout.scale);
        graphics.item(new ItemStack(item), 0, 0);
        graphics.pose().popMatrix();
    }

    private static void drawSpritePart(
        GuiGraphicsExtractor graphics,
        HudPart part,
        Identifier sprite,
        float originX,
        float originY
    ) {
        SalesHudConfig.PartLayout layout = getLayout(part);
        graphics.pose().pushMatrix();
        graphics.pose().translate(originX + layout.x * hudScale, originY + layout.y * hudScale);
        graphics.pose().scale(hudScale * layout.scale, hudScale * layout.scale);
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, 0, 0, ICON_SIZE, ICON_SIZE);
        graphics.pose().popMatrix();
    }

    private static void drawSalesHistory(GuiGraphicsExtractor graphics, Minecraft client, float originX, float originY, int cardWidth, boolean preview) {
        List<SaleLine> lines = getSaleLines(preview);
        if (lines.isEmpty()) return;

        int opacity = getReceiptAlpha(preview);
        SalesHudConfig.PartLayout background = configData.saleHistoryBackground;
        float backgroundScale = hudScale * background.scale;
        int backgroundX = Math.round(originX + background.x * hudScale);
        int backgroundY = Math.round(originY + background.y * hudScale);
        int backgroundWidth = Math.round(cardWidth * backgroundScale);
        int rowCount = lines.size() + 1;
        int backgroundHeight = Math.round((rowCount * SALE_ROW_HEIGHT + 6) * backgroundScale);
        graphics.fill(RenderPipelines.GUI, backgroundX, backgroundY, backgroundX + backgroundWidth, backgroundY + backgroundHeight,
            withOpacity(0xC5121A22, opacity));
        graphics.outline(backgroundX, backgroundY, backgroundWidth, backgroundHeight, withOpacity(0xFF72512F, opacity));
        graphics.pose().pushMatrix();
        graphics.pose().translate(backgroundX, backgroundY);
        graphics.pose().scale(backgroundScale, backgroundScale);
        graphics.text(client.font, Component.literal(receiptHeaderText(preview)), 6, 3,
            withOpacity(0xFFFFD36B, opacity), true);
        graphics.pose().popMatrix();

        SalesHudConfig.PartLayout iconLayout = configData.saleItemIcon;
        graphics.pose().pushMatrix();
        graphics.pose().translate(originX + iconLayout.x * hudScale, originY + iconLayout.y * hudScale);
        graphics.pose().scale(hudScale * iconLayout.scale, hudScale * iconLayout.scale);
        for (int index = 0; index < lines.size(); index++) {
            SaleLine line = lines.get(lines.size() - 1 - index);
            if (line.item() == null) continue;
            int rowY = index * SALE_ROW_HEIGHT;
            graphics.item(new ItemStack(line.item()), 0, rowY);
            int dimAlpha = 255 - opacity;
            if (dimAlpha > 0) {
                graphics.fill(RenderPipelines.GUI, 0, rowY, ICON_SIZE, rowY + ICON_SIZE, dimAlpha << 24);
            }
        }
        graphics.pose().popMatrix();

        SalesHudConfig.PartLayout textLayout = configData.saleLineText;
        graphics.pose().pushMatrix();
        graphics.pose().translate(originX + textLayout.x * hudScale, originY + textLayout.y * hudScale);
        graphics.pose().scale(hudScale * textLayout.scale, hudScale * textLayout.scale);
        for (int index = 0; index < lines.size(); index++) {
            SaleLine line = lines.get(lines.size() - 1 - index);
            graphics.text(client.font, Component.literal(saleLineText(line)), 0, index * SALE_ROW_HEIGHT,
                withOpacity(0xFFFFFFFF, opacity), true);
        }
        graphics.pose().popMatrix();
    }

    private static List<SaleLine> getSaleLines(boolean preview) {
        List<SaleLine> lines = new ArrayList<>(RECENT_SALES);
        if (lines.isEmpty() && preview) lines.add(new SaleLine(Items.POTATO, "Potato", 64, 12.50D, true));
        return lines;
    }

    private static int getHistoryRowCount(boolean preview) {
        List<SaleLine> lines = getSaleLines(preview);
        return lines.isEmpty() ? 0 : lines.size() + 1;
    }

    private static String getPreviewSaleLineText() {
        List<SaleLine> lines = getSaleLines(true);
        return lines.isEmpty() ? "Potato x64 sold for $12.50" : saleLineText(lines.get(lines.size() - 1));
    }

    private static String saleLineText(SaleLine line) {
        String text = line.itemName() + " x" + NumberFormat.getIntegerInstance(Locale.US).format(line.quantity());
        return line.showAmount() ? text + " sold for " + String.format(Locale.US, "$%,.2f", line.amount()) : text;
    }

    private void renderPotatoHud(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (!hudEnabled) {
            return;
        }

        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return;
        }

        int cardWidth = computeCardWidth(client);
        float originX = getHudOriginX(graphics.guiWidth(), cardWidth);
        float originY = getHudOriginY(graphics.guiHeight());
        renderPotatoCard(graphics, client, originX, originY, cardWidth, true, null);
    }

    public static void cycleAnchor() {
        HudAnchor[] anchors = HudAnchor.values();
        hudAnchor = anchors[(hudAnchor.ordinal() + 1) % anchors.length];
        saveSettings();
    }

    private static Component headerText() {
        return Component.literal("§6§lSPUD LEDGER");
    }

    private static Component soldText() {
        String formattedItems = NumberFormat.getIntegerInstance(Locale.US).format(itemsSold);
        return Component.literal("§eSold: §f§l" + formattedItems);
    }

    private static Component moneyText() {
        String formattedMoney = String.format(Locale.US, "%,.2f", totalEarned);
        return Component.literal("§eMade: §a§l$" + formattedMoney);
    }

    private static void playSaleSound() {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return;
        }

        client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.15F, 0.22F));
        client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.VILLAGER_AMBIENT, 1.25F, 0.14F));
    }

    private static void renderGoldenFlashBorder(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
        long elapsed = System.currentTimeMillis() - lastSaleTimeMs;
        if (elapsed < 0L || elapsed >= FLASH_DURATION_MS) {
            return;
        }

        float progress = 1.0F - ((float) elapsed / (float) FLASH_DURATION_MS);
        float eased = progress * progress;
        int alpha = Math.clamp((int) (eased * 220.0F), 0, 255);
        int goldColor = (alpha << 24) | 0x00FFD84D;
        int thickness = 2;

        graphics.fill(RenderPipelines.GUI, x, y, x + width, y + thickness, goldColor);
        graphics.fill(RenderPipelines.GUI, x, y + height - thickness, x + width, y + height, goldColor);
        graphics.fill(RenderPipelines.GUI, x, y + thickness, x + thickness, y + height - thickness, goldColor);
        graphics.fill(RenderPipelines.GUI, x + width - thickness, y + thickness, x + width, y + height - thickness, goldColor);
    }

    private static void applyConfig(SalesHudConfig.Data data) {
        itemsSold = Math.max(0, data.itemsSold);
        totalEarned = Double.isFinite(data.totalEarned) ? Math.max(0.0D, data.totalEarned) : 0.0D;
        hudEnabled = data.hudEnabled;
        hudScale = clamp(data.hudScale, 0.5F, 2.0F);
        offsetX = clamp(data.offsetX, -4096, 4096);
        offsetY = clamp(data.offsetY, -4096, 4096);

        configData.background = data.background;
        configData.header = data.header;
        configData.potatoIcon = data.potatoIcon;
        configData.soldText = data.soldText;
        configData.coinIcon = data.coinIcon;
        configData.moneyText = data.moneyText;
        configData.saleHistoryBackground = data.saleHistoryBackground;
        configData.saleItemIcon = data.saleItemIcon;
        configData.saleLineText = data.saleLineText;

        try {
            hudAnchor = HudAnchor.valueOf(data.hudAnchor);
        } catch (IllegalArgumentException | NullPointerException exception) {
            hudAnchor = HudAnchor.TOP_RIGHT;
        }
        sanitizeLayouts();
    }

    private static void sanitizeLayouts() {
        sanitize(configData.background);
        sanitize(configData.header);
        sanitize(configData.potatoIcon);
        sanitize(configData.soldText);
        sanitize(configData.coinIcon);
        sanitize(configData.moneyText);
        sanitize(configData.saleHistoryBackground);
        sanitize(configData.saleItemIcon);
        sanitize(configData.saleLineText);
    }

    private static void sanitize(SalesHudConfig.PartLayout layout) {
        if (layout == null) {
            return;
        }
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

    public enum HudAnchor {
        TOP_LEFT("Top Left"),
        TOP_RIGHT("Top Right"),
        BOTTOM_LEFT("Bottom Left"),
        BOTTOM_RIGHT("Bottom Right");

        private final String label;

        HudAnchor(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum HudPart {
        WHOLE_HUD("Whole HUD"),
        BACKGROUND("Card background"),
        HEADER("Header text"),
        POTATO_ICON("Potato icon"),
        SOLD_TEXT("Sold count"),
        COIN_ICON("Coin icon"),
        MONEY_TEXT("Earnings text"),
        SALE_HISTORY_BACKGROUND("Recent sales background"),
        SALE_ITEM_ICON("Sold item icon"),
        SALE_LINE_TEXT("Sold item details");

        private final String label;

        HudPart(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public HudPart next() {
            HudPart[] parts = values();
            return parts[(ordinal() + 1) % parts.length];
        }
    }

    private record SaleLine(net.minecraft.world.item.Item item, String itemName, int quantity, double amount, boolean showAmount) {
    }

    public record PartBounds(float x, float y, float width, float height) {
        public boolean contains(double pointX, double pointY) {
            return pointX >= x && pointX <= x + width && pointY >= y && pointY <= y + height;
        }
    }
}
