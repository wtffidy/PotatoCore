package com.tato.potatocraft.fabric.client.sales;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyBindingHelper;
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
import java.util.Locale;

public final class PotatoSalesHud implements ClientModInitializer {
    public static int itemsSold;
    public static double totalEarned;
    public static boolean hudEnabled = true;
    public static HudAnchor hudAnchor = HudAnchor.TOP_LEFT;
    public static float hudScale = 1.0F;
    public static int offsetX;
    public static int offsetY;

    private static SalesHudConfig.Data configData = new SalesHudConfig.Data();
    private static long lastSaleTimeMs;
    private static final long FLASH_DURATION_MS = 450L;
    private static final int BASE_WIDTH = 166;
    private static final int CARD_HEIGHT = 64;
    private static final int RIGHT_PADDING = 14;
    private static final int ICON_SIZE = 16;
    private static final int SCREEN_MARGIN = 10;

    private static final Identifier HUD_ELEMENT_ID =
        Identifier.fromNamespaceAndPath("potatocraft", "spud_ledger_hud");
    private static final Identifier CARD_SPRITE =
        Identifier.fromNamespaceAndPath("saleshud", "potato_card");
    private static final Identifier COIN_SPRITE =
        Identifier.fromNamespaceAndPath("saleshud", "potato_coin");

    private static final KeyMapping.Category KEY_CATEGORY = KeyMapping.Category.register(
        Identifier.fromNamespaceAndPath("potatocraft", "sales_hud")
    );
    private static final KeyMapping TOGGLE_HUD_KEY = KeyBindingHelper.registerKeyMapping(new KeyMapping(
        "key.potatocraft.sales_hud_toggle",
        InputConstants.Type.KEYBOARD,
        InputConstants.KEY_H,
        KEY_CATEGORY
    ));
    private static final KeyMapping RESET_HUD_KEY = KeyBindingHelper.registerKeyMapping(new KeyMapping(
        "key.potatocraft.sales_hud_reset",
        InputConstants.Type.KEYBOARD,
        InputConstants.UNKNOWN.getValue(),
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
        });

        registerClientCommands();

        HudElementRegistry.addLast(HUD_ELEMENT_ID, this::renderPotatoHud);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> saveStats());
    }

    private static void registerClientCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(ClientCommandManager.literal("saleshud")
                .then(ClientCommandManager.literal("toggle")
                    .executes(context -> {
                        toggleHud(Minecraft.getInstance());
                        return 1;
                    }))
                .then(ClientCommandManager.literal("reset")
                    .executes(context -> {
                        resetStats();
                        context.getSource().sendFeedback(Component.literal("[Spud Ledger] Sales totals reset to 0."));
                        return 1;
                    }))
                .then(ClientCommandManager.literal("add")
                    .then(ClientCommandManager.argument("quantity", IntegerArgumentType.integer(1))
                        .then(ClientCommandManager.argument("earnings", DoubleArgumentType.doubleArg(0.01D))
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
            client.player.displayClientMessage(Component.literal(message), true);
        }
    }

    /** Records a completed sale and persists its quantity and earnings. */
    public static void recordSale(int quantity, double earnings) {
        if (quantity <= 0 || !Double.isFinite(earnings) || earnings <= 0.0D) {
            return;
        }

        itemsSold = Math.addExact(itemsSold, quantity);
        totalEarned += earnings;
        lastSaleTimeMs = System.currentTimeMillis();

        saveStats();
        playSaleSound();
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
        offsetX = clamp(offsetX, -200, 200);
        offsetY = clamp(offsetY, -200, 200);
        saveStats();
    }

    public static int computeCardWidth(Minecraft client) {
        String formattedItems = NumberFormat.getIntegerInstance(Locale.US).format(itemsSold);
        String formattedMoney = String.format(Locale.US, "%,.2f", totalEarned);

        Component header = Component.literal("§6§lSPUD LEDGER");
        Component soldText = Component.literal("§eSold: §f§l" + formattedItems);
        Component moneyText = Component.literal("§eMade: §a§l$" + formattedMoney);

        int textLeftOffset = 33;
        int maxTextWidth = Math.max(
            client.font.width(header) - (textLeftOffset - 14),
            Math.max(client.font.width(soldText), client.font.width(moneyText))
        );
        return Math.max(BASE_WIDTH, textLeftOffset + maxTextWidth + RIGHT_PADDING);
    }

    /**
     * Draws the card at an arbitrary position and scale. The live HUD and config preview
     * deliberately share this method so the preview cannot drift from the real renderer.
     */
    public static void renderPotatoCard(
        GuiGraphicsExtractor graphics,
        Minecraft client,
        float drawX,
        float drawY,
        float scale,
        int cardWidth,
        boolean showFlash
    ) {
        String formattedItems = NumberFormat.getIntegerInstance(Locale.US).format(itemsSold);
        String formattedMoney = String.format(Locale.US, "%,.2f", totalEarned);

        Component header = Component.literal("§6§lSPUD LEDGER");
        Component soldText = Component.literal("§eSold: §f§l" + formattedItems);
        Component moneyText = Component.literal("§eMade: §a§l$" + formattedMoney);
        int textLeftOffset = 33;

        graphics.pose().pushMatrix();
        graphics.pose().translate(drawX, drawY);
        graphics.pose().scale(scale, scale);

        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, CARD_SPRITE, 0, 0, cardWidth, CARD_HEIGHT);
        if (showFlash) {
            renderGoldenFlashBorder(graphics, 0, 0, cardWidth, CARD_HEIGHT);
        }

        graphics.text(client.font, header, 14, 7, 0xFFFFFFFF, true);
        graphics.item(new ItemStack(Items.POTATO), 12, 22);
        graphics.text(client.font, soldText, textLeftOffset, 26, 0xFFFFFFFF, true);
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, COIN_SPRITE, 12, 41, ICON_SIZE, ICON_SIZE);
        graphics.text(client.font, moneyText, textLeftOffset, 45, 0xFFFFFFFF, true);

        graphics.pose().popMatrix();
    }

    private void renderPotatoHud(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (!hudEnabled) {
            return;
        }

        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.options.hideGui) {
            return;
        }

        int cardWidth = computeCardWidth(client);
        float drawX = getHudAnchorX(graphics.guiWidth(), cardWidth) + offsetX;
        float drawY = getHudAnchorY(graphics.guiHeight()) + offsetY;

        renderPotatoCard(graphics, client, drawX, drawY, hudScale, cardWidth, true);
    }

    public static float getHudAnchorX(int screenWidth, int cardWidth) {
        return switch (hudAnchor) {
            case TOP_LEFT, BOTTOM_LEFT -> SCREEN_MARGIN;
            case TOP_RIGHT, BOTTOM_RIGHT -> screenWidth - (cardWidth * hudScale) - SCREEN_MARGIN;
        };
    }

    public static float getHudAnchorY(int screenHeight) {
        return switch (hudAnchor) {
            case TOP_LEFT, TOP_RIGHT -> SCREEN_MARGIN;
            case BOTTOM_LEFT, BOTTOM_RIGHT -> screenHeight - (CARD_HEIGHT * hudScale) - SCREEN_MARGIN;
        };
    }

    public static int getCardHeight() {
        return CARD_HEIGHT;
    }

    public static void cycleAnchor() {
        HudAnchor[] anchors = HudAnchor.values();
        hudAnchor = anchors[(hudAnchor.ordinal() + 1) % anchors.length];
        saveSettings();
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
        offsetX = clamp(data.offsetX, -200, 200);
        offsetY = clamp(data.offsetY, -200, 200);
        try {
            hudAnchor = HudAnchor.valueOf(data.hudAnchor);
        } catch (IllegalArgumentException | NullPointerException exception) {
            hudAnchor = HudAnchor.TOP_LEFT;
        }
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static float clamp(float value, float minimum, float maximum) {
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
}
