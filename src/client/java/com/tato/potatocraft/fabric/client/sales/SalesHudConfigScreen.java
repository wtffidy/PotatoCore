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
    private static final int PREVIEW_MAX_WIDTH = 320;
    private static final int PREVIEW_MAX_HEIGHT = 180;

    private final Screen parent;
    private PotatoSalesHud.HudPart selectedPart = PotatoSalesHud.HudPart.WHOLE_HUD;
    private long resetConfirmUntilMs;
    private boolean draggingPreview;
    private double lastMouseX;
    private double lastMouseY;
    private PreviewBounds previewBounds;

    public SalesHudConfigScreen(Screen parent) {
        super(Component.literal("Spud Ledger Layout"));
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
        ).bounds(leftX, 48, 190, 22).build());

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
        ).bounds(rightX, 48, 190, 22).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Anchor: " + anchorLabel()),
            button -> {
                PotatoSalesHud.cycleAnchor();
                button.setMessage(Component.literal("Anchor: " + anchorLabel()));
            }
        ).bounds(leftX, 76, 190, 22).build());

        this.addRenderableWidget(Button.builder(
            Component.literal("Edit: " + this.selectedPart.label()),
            button -> {
                this.selectedPart = this.selectedPart.next();
                button.setMessage(Component.literal("Edit: " + this.selectedPart.label()));
            }
        ).bounds(rightX, 76, 190, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("X -"), button -> nudge(true, -3))
            .bounds(leftX, 104, 44, 22).build());
        this.addRenderableWidget(Button.builder(Component.literal("X +"), button -> nudge(true, 3))
            .bounds(leftX + 48, 104, 44, 22).build());
        this.addRenderableWidget(Button.builder(Component.literal("Y -"), button -> nudge(false, -3))
            .bounds(leftX + 96, 104, 44, 22).build());
        this.addRenderableWidget(Button.builder(Component.literal("Y +"), button -> nudge(false, 3))
            .bounds(leftX + 144, 104, 44, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("Size -"), button -> resize(-0.1F))
            .bounds(rightX, 104, 90, 22).build());
        this.addRenderableWidget(Button.builder(Component.literal("Size +"), button -> resize(0.1F))
            .bounds(rightX + 100, 104, 90, 22).build());

        this.addRenderableWidget(Button.builder(timeoutLabel(), button -> {
            int current = PotatoSalesHud.getHistoryTimeoutSeconds();
            int next = current <= 5 ? 10 : current <= 10 ? 20 : current <= 20 ? 0 : 5;
            PotatoSalesHud.setHistoryTimeoutSeconds(next);
            button.setMessage(timeoutLabel());
        }).bounds(leftX, 134, 190, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("Clear recent sales"), button -> {
            PotatoSalesHud.clearRecentSales();
        }).bounds(rightX, 134, 190, 22).build());

        this.addRenderableWidget(Button.builder(autoFadeLabel(), button -> {
            PotatoSalesHud.setReceiptAutoFadeEnabled(!PotatoSalesHud.isReceiptAutoFadeEnabled());
            button.setMessage(autoFadeLabel());
        }).bounds(leftX, 162, 190, 22).build());

        this.addRenderableWidget(Button.builder(receiptHoldLabel(), button -> {
            int hold = PotatoSalesHud.getReceiptHoldSeconds();
            PotatoSalesHud.setReceiptHoldSeconds(hold >= 10 ? 3 : hold + 1);
            button.setMessage(receiptHoldLabel());
        }).bounds(rightX, 162, 190, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("Reset layout"), button -> {
            PotatoSalesHud.resetLayout();
            this.selectedPart = PotatoSalesHud.HudPart.WHOLE_HUD;
            this.rebuildWidgets();
        }).bounds(centerX - 90, 190, 180, 22).build());

        this.addRenderableWidget(Button.builder(Component.literal("Done"), button -> this.onClose())
            .bounds(centerX - 100, this.height - 30, 200, 20).build());
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(0, 0, this.width, this.height, 0xE9091119);
        graphics.fill(this.width / 2 - 220, 34, this.width / 2 + 220, this.height - 40, 0xE8172632);
        graphics.fill(this.width / 2 - 220, 34, this.width / 2 + 220, 38, COLOR_ACCENT);
        graphics.outline(this.width / 2 - 220, 34, 440, this.height - 74, 0xFF385264);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        String title = this.title.getString();
        graphics.text(this.font, title, this.width / 2 - this.font.width(title) / 2, 13, COLOR_TEXT, true);

        graphics.text(
            this.font,
            "Sold: " + PotatoSalesHud.itemsSold + "    Earned: " + String.format(java.util.Locale.US, "$%,.2f", PotatoSalesHud.totalEarned),
            this.width / 2 - 205,
            218,
            COLOR_MUTED,
            true
        );
        graphics.text(
            this.font,
            "Editing: " + this.selectedPart.label() + "   |   Drag in preview to move; Size +/- resizes.",
            this.width / 2 - 205,
            234,
            COLOR_TEXT,
            true
        );

        this.renderLivePreview(graphics, mouseX, mouseY);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void renderLivePreview(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        Minecraft client = this.minecraft;
        if (client == null) {
            return;
        }

        int previewWidth = Math.min(PREVIEW_MAX_WIDTH, this.width - 64);
        int previewHeight = previewWidth * 9 / 16;
        if (previewHeight > PREVIEW_MAX_HEIGHT) {
            previewHeight = PREVIEW_MAX_HEIGHT;
            previewWidth = previewHeight * 16 / 9;
        }
        previewWidth = Math.max(160, previewWidth);
        previewHeight = previewWidth * 9 / 16;

        int px = (this.width - previewWidth) / 2;
        int py = Math.min(235, Math.max(220, this.height - previewHeight - 48));
        this.previewBounds = new PreviewBounds(px, py, previewWidth, previewHeight);

        graphics.fill(RenderPipelines.GUI, px - 2, py - 2, px + previewWidth + 2, py + previewHeight + 2, 0xFF8B6F47);
        graphics.fill(RenderPipelines.GUI, px, py, px + previewWidth, py + previewHeight, 0xFF101820);
        graphics.outline(px, py, previewWidth, previewHeight, 0xFF5B7181);

        int realWidth = Math.max(1, graphics.guiWidth());
        int realHeight = Math.max(1, graphics.guiHeight());
        float previewScale = Math.min((float) previewWidth / realWidth, (float) previewHeight / realHeight);
        int cardWidth = PotatoSalesHud.computeCardWidth(client);
        float originX = PotatoSalesHud.getHudOriginX(realWidth, cardWidth);
        float originY = PotatoSalesHud.getHudOriginY(realHeight);

        graphics.enableScissor(px, py, px + previewWidth, py + previewHeight);
        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate(px, py);
            graphics.pose().scale(previewScale, previewScale);
            PotatoSalesHud.renderPotatoCard(
                graphics,
                client,
                originX,
                originY,
                cardWidth,
                false,
                this.selectedPart
            );
        } finally {
            graphics.pose().popMatrix();
            graphics.disableScissor();
        }

        graphics.text(this.font, "LIVE SCREEN PREVIEW", px + 7, py + 6, COLOR_MUTED, true);
        graphics.text(this.font, "Click a part to select it, then drag it.", px + 7, py + previewHeight - 15, COLOR_MUTED, true);
    }

    private static Component timeoutLabel() {
        int seconds = PotatoSalesHud.getHistoryTimeoutSeconds();
        return Component.literal("Sale list timeout: " + (seconds == 0 ? "Never" : seconds + "s"));
    }

    private void nudge(boolean horizontal, int amount) {
        if (this.selectedPart == PotatoSalesHud.HudPart.WHOLE_HUD) {
            if (horizontal) {
                PotatoSalesHud.offsetX += amount;
            } else {
                PotatoSalesHud.offsetY += amount;
            }
        } else {
            SalesHudConfig.PartLayout layout = PotatoSalesHud.getLayout(this.selectedPart);
            if (layout != null) {
                if (horizontal) {
                    layout.x += amount;
                } else {
                    layout.y += amount;
                }
            }
        }
        PotatoSalesHud.saveSettings();
    }

    private void resize(float amount) {
        if (this.selectedPart == PotatoSalesHud.HudPart.WHOLE_HUD) {
            PotatoSalesHud.hudScale = Math.clamp(PotatoSalesHud.hudScale + amount, 0.5F, 2.0F);
        } else {
            SalesHudConfig.PartLayout layout = PotatoSalesHud.getLayout(this.selectedPart);
            if (layout != null) {
                layout.scale = Math.clamp(layout.scale + amount, 0.25F, 3.0F);
            }
        }
        PotatoSalesHud.saveSettings();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x();
        double mouseY = event.y();
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
            && this.previewBounds != null && this.previewBounds.contains(mouseX, mouseY)) {
            if (this.minecraft != null) {
                double realX = (mouseX - this.previewBounds.x()) / this.getPreviewScale();
                double realY = (mouseY - this.previewBounds.y()) / this.getPreviewScale();
                int cardWidth = PotatoSalesHud.computeCardWidth(this.minecraft);
                float originX = PotatoSalesHud.getHudOriginX(this.minecraft.getWindow().getGuiScaledWidth(), cardWidth);
                float originY = PotatoSalesHud.getHudOriginY(this.minecraft.getWindow().getGuiScaledHeight());
                PotatoSalesHud.HudPart hitPart = hitTest(realX, realY, originX, originY, cardWidth);
                if (hitPart != null
                    && (hitPart != PotatoSalesHud.HudPart.BACKGROUND
                        || this.selectedPart != PotatoSalesHud.HudPart.WHOLE_HUD)) {
                    this.selectedPart = hitPart;
                }
            }
            this.draggingPreview = true;
            this.lastMouseX = mouseX;
            this.lastMouseY = mouseY;
            return true;
        }

        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (!this.draggingPreview || event.button() != InputConstants.MOUSE_BUTTON_LEFT || this.previewBounds == null) {
            return super.mouseDragged(event, dragX, dragY);
        }

        double mouseX = event.x();
        double mouseY = event.y();
        double previewScale = this.getPreviewScale();
        double realDeltaX = (mouseX - this.lastMouseX) / previewScale;
        double realDeltaY = (mouseY - this.lastMouseY) / previewScale;

        if (this.selectedPart == PotatoSalesHud.HudPart.WHOLE_HUD) {
            PotatoSalesHud.offsetX += (int) Math.round(realDeltaX);
            PotatoSalesHud.offsetY += (int) Math.round(realDeltaY);
        } else {
            SalesHudConfig.PartLayout layout = PotatoSalesHud.getLayout(this.selectedPart);
            if (layout != null) {
                float coordinateScale = Math.max(0.01F, PotatoSalesHud.hudScale);
                layout.x += (float) (realDeltaX / coordinateScale);
                layout.y += (float) (realDeltaY / coordinateScale);
            }
        }

        this.lastMouseX = mouseX;
        this.lastMouseY = mouseY;
        PotatoSalesHud.saveSettings();
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && this.draggingPreview) {
            this.draggingPreview = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    private PotatoSalesHud.HudPart hitTest(double realX, double realY, float originX, float originY, int cardWidth) {
        PotatoSalesHud.HudPart[] hitOrder = {
            PotatoSalesHud.HudPart.HEADER,
            PotatoSalesHud.HudPart.SOLD_TEXT,
            PotatoSalesHud.HudPart.MONEY_TEXT,
            PotatoSalesHud.HudPart.POTATO_ICON,
            PotatoSalesHud.HudPart.COIN_ICON,
            PotatoSalesHud.HudPart.SALE_LINE_TEXT,
            PotatoSalesHud.HudPart.SALE_ITEM_ICON,
            PotatoSalesHud.HudPart.SALE_HISTORY_BACKGROUND,
            PotatoSalesHud.HudPart.BACKGROUND
        };
        for (PotatoSalesHud.HudPart part : hitOrder) {
            PotatoSalesHud.PartBounds bounds = PotatoSalesHud.getPartBounds(this.minecraft, part, originX, originY, cardWidth);
            if (bounds.contains(realX, realY)) {
                return part;
            }
        }
        return null;
    }

    private double getPreviewScale() {
        if (this.previewBounds == null || this.minecraft == null) {
            return 1.0D;
        }
        int realWidth = Math.max(1, this.minecraft.getWindow().getGuiScaledWidth());
        int realHeight = Math.max(1, this.minecraft.getWindow().getGuiScaledHeight());
        return Math.min(
            (double) this.previewBounds.width() / realWidth,
            (double) this.previewBounds.height() / realHeight
        );
    }

    private static String anchorLabel() {
        return PotatoSalesHud.hudAnchor.label();
    }

    private static Component hudToggleLabel() {
        return Component.literal("HUD Visible: " + (PotatoSalesHud.hudEnabled ? "ON" : "OFF"));
    }

    private static Component autoFadeLabel() {
        return Component.literal("Auto fade receipt: " + (PotatoSalesHud.isReceiptAutoFadeEnabled() ? "ON" : "OFF"));
    }

    private static Component receiptHoldLabel() {
        return Component.literal("Receipt hold: " + PotatoSalesHud.getReceiptHoldSeconds() + "s");
    }

    @Override
    public void onClose() {
        PotatoSalesHud.saveSettings();
        this.minecraft.gui.setScreen(this.parent);
    }

    private record PreviewBounds(int x, int y, int width, int height) {
        private boolean contains(double mouseX, double mouseY) {
            return mouseX >= this.x && mouseX <= this.x + this.width
                && mouseY >= this.y && mouseY <= this.y + this.height;
        }
    }
}
