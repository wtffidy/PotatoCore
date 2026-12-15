package com.tato.potatocraft.fabric.client.sales;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

public final class SalesHudConfigScreen extends Screen {
    private static final int COLOR_TEXT = 0xFFF0F4F7;
    private static final int COLOR_MUTED = 0xFF9AAAB8;
    private static final int COLOR_ACCENT = 0xFF65CDB0;

    private final Screen parent;
    private long resetConfirmUntilMs;

    public SalesHudConfigScreen(Screen parent) {
        super(Component.literal("Spud Ledger Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int leftX = centerX - 205;
        int rightX = centerX + 15;

        this.addRenderableWidget(Button.builder(
            hudToggleLabel(),
            button -> {
                PotatoSalesHud.hudEnabled = !PotatoSalesHud.hudEnabled;
                PotatoSalesHud.saveSettings();
                button.setMessage(hudToggleLabel());
            }
        ).bounds(leftX, 54, 190, 22).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Reset Sold & Earnings"),
            button -> {
                long now = System.currentTimeMillis();
                if (now > this.resetConfirmUntilMs) {
                    this.resetConfirmUntilMs = now + 3_000L;
                    button.setMessage(Component.literal("Click again to confirm"));
                    return;
                }

                PotatoSalesHud.resetStats();
                this.resetConfirmUntilMs = 0L;
                button.setMessage(Component.literal("Totals Reset"));
            }
        ).bounds(rightX, 54, 190, 22).build());

        this.addRenderableWidget(Button.builder(
            anchorLabel(),
            button -> {
                PotatoSalesHud.cycleAnchor();
                button.setMessage(anchorLabel());
            }
        ).bounds(leftX, 84, 190, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("Scale -"), button -> {
            PotatoSalesHud.hudScale = Math.max(0.5F, PotatoSalesHud.hudScale - 0.1F);
            PotatoSalesHud.saveSettings();
        }).bounds(rightX, 84, 90, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("Scale +"), button -> {
            PotatoSalesHud.hudScale = Math.min(2.0F, PotatoSalesHud.hudScale + 0.1F);
            PotatoSalesHud.saveSettings();
        }).bounds(rightX + 100, 84, 90, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("X -"), button -> adjustOffset(true, -5))
            .bounds(leftX, 114, 48, 22).build());
        this.addRenderableWidget(Button.builder(Component.literal("X +"), button -> adjustOffset(true, 5))
            .bounds(leftX + 54, 114, 48, 22).build());
        this.addRenderableWidget(Button.builder(Component.literal("Y -"), button -> adjustOffset(false, -5))
            .bounds(leftX + 108, 114, 48, 22).build());
        this.addRenderableWidget(Button.builder(Component.literal("Y +"), button -> adjustOffset(false, 5))
            .bounds(leftX + 162, 114, 48, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("Done"), button -> this.onClose())
            .bounds(centerX - 100, this.height - 30, 200, 20).build());
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(0, 0, this.width, this.height, 0xD9091119);
        graphics.fill(this.width / 2 - 220, 38, this.width / 2 + 220, this.height - 40, 0xD8172632);
        graphics.fill(this.width / 2 - 220, 38, this.width / 2 + 220, 42, COLOR_ACCENT);
        graphics.outline(this.width / 2 - 220, 38, 440, this.height - 78, 0xFF385264);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        String title = this.title.getString();
        graphics.text(this.font, title, this.width / 2 - this.font.width(title) / 2, 17, COLOR_TEXT, true);

        graphics.text(
            this.font,
            "Total sold: " + PotatoSalesHud.itemsSold + "    Earned: " + String.format(java.util.Locale.US, "$%,.2f", PotatoSalesHud.totalEarned),
            this.width / 2 - 205,
            143,
            COLOR_MUTED,
            true
        );
        graphics.text(this.font, "Anchor: " + PotatoSalesHud.hudAnchor.label(), this.width / 2 - 205, 159, COLOR_MUTED, true);
        graphics.text(this.font, "Scale: " + String.format(java.util.Locale.ROOT, "%.1fx", PotatoSalesHud.hudScale), this.width / 2 + 15, 159, COLOR_MUTED, true);
        graphics.text(this.font, "Offset X: " + PotatoSalesHud.offsetX + "    Offset Y: " + PotatoSalesHud.offsetY,
            this.width / 2 - 205, 175, COLOR_MUTED, true);

        this.renderLivePreview(graphics);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void renderLivePreview(GuiGraphicsExtractor graphics) {
        Minecraft client = this.minecraft;
        if (client == null) {
            return;
        }

        int previewHeight = Math.min(108, Math.max(54, this.height - 190));
        int previewWidth = previewHeight * 16 / 9;
        int px = (this.width - previewWidth) / 2;
        int py = Math.min(195, Math.max(155, this.height - previewHeight - 52));

        graphics.fill(RenderPipelines.GUI, px - 2, py - 2, px + previewWidth + 2, py + previewHeight + 2, 0xFF8B6F47);
        graphics.fill(RenderPipelines.GUI, px, py, px + previewWidth, py + previewHeight, 0xFF141D25);
        graphics.outline(px, py, previewWidth, previewHeight, 0xFF5B7181);

        int realWidth = Math.max(1, graphics.guiWidth());
        int realHeight = Math.max(1, graphics.guiHeight());
        float miniScaleFactor = Math.min((float) previewWidth / realWidth, (float) previewHeight / realHeight);

        int cardWidth = PotatoSalesHud.computeCardWidth(client);
        float anchorX = PotatoSalesHud.getHudAnchorX(realWidth, cardWidth);
        float anchorY = PotatoSalesHud.getHudAnchorY(realHeight);
        float previewX = px + (anchorX + PotatoSalesHud.offsetX) * miniScaleFactor;
        float previewY = py + (anchorY + PotatoSalesHud.offsetY) * miniScaleFactor;
        float previewCardScale = PotatoSalesHud.hudScale * miniScaleFactor;

        graphics.enableScissor(px, py, px + previewWidth, py + previewHeight);
        try {
            PotatoSalesHud.renderPotatoCard(
                graphics,
                client,
                previewX,
                previewY,
                previewCardScale,
                cardWidth,
                false
            );
        } finally {
            graphics.disableScissor();
        }

        graphics.text(this.font, "LIVE SCREEN PREVIEW", px + 6, py + 5, COLOR_MUTED, true);
    }

    private void adjustOffset(boolean horizontal, int amount) {
        if (horizontal) {
            PotatoSalesHud.offsetX = Math.clamp(PotatoSalesHud.offsetX + amount, -200, 200);
        } else {
            PotatoSalesHud.offsetY = Math.clamp(PotatoSalesHud.offsetY + amount, -200, 200);
        }
        PotatoSalesHud.saveSettings();
    }

    private static Component hudToggleLabel() {
        return Component.literal("HUD Visible: " + (PotatoSalesHud.hudEnabled ? "ON" : "OFF"));
    }

    private static Component anchorLabel() {
        return Component.literal("Anchor: " + PotatoSalesHud.hudAnchor.label());
    }

    @Override
    public void onClose() {
        PotatoSalesHud.saveSettings();
        this.minecraft.gui.setScreen(this.parent);
    }
}
