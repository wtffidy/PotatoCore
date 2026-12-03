package com.tato.potatocraft.fabric.client.gui;

import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.MovementController;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PotatoCraftSettingsScreen extends Screen {
    private static final int PANEL_TOP = 24;
    private static final int PANEL_BOTTOM_MARGIN = 20;
    private static final int CONTENT_TOP_OFFSET = 116;
    private static final int COLOR_TEXT = 0xFFF0F3F8;
    private static final int COLOR_MUTED = 0xFF9AA8B8;
    private static final int COLOR_ACCENT = 0xFF73C9A5;

    private final Screen parent;
    private final List<ScreenLabel> labels = new ArrayList<>();
    private SettingsTab activeTab = SettingsTab.GENERAL;
    private EditBox macroSequenceEdit;
    private int panelX;
    private int panelWidth;
    private int contentY;

    public PotatoCraftSettingsScreen(Screen parent) {
        super(Component.literal("PotatoCraft Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.labels.clear();
        this.macroSequenceEdit = null;

        this.panelWidth = Math.min(640, this.width - 24);
        this.panelX = (this.width - this.panelWidth) / 2;
        this.contentY = PANEL_TOP + CONTENT_TOP_OFFSET - 24;

        int tabGap = 4;
        int tabWidth = (this.panelWidth - 32 - (tabGap * (SettingsTab.values().length - 1))) / SettingsTab.values().length;
        int tabX = this.panelX + 16;
        int tabY = PANEL_TOP + 66;

        for (SettingsTab tab : SettingsTab.values()) {
            String tabLabel = tab.label + (tab == this.activeTab ? " *" : "");
            this.addRenderableWidget(
                Button.builder(Component.literal(tabLabel), button -> this.selectTab(tab))
                    .bounds(tabX, tabY, tabWidth, 22)
                    .build()
            );
            tabX += tabWidth + tabGap;
        }

        this.addRenderableWidget(
            Button.builder(Component.literal("Reset tab"), button -> this.resetCurrentTab())
                .bounds(this.panelX + 16, this.height - 48, 104, 20)
                .build()
        );
        this.addRenderableWidget(
            Button.builder(Component.literal("Done"), button -> this.onClose())
                .bounds(this.panelX + this.panelWidth - 116, this.height - 48, 100, 20)
                .build()
        );

        this.buildTabContents();
    }

    private void selectTab(SettingsTab tab) {
        this.saveMacroText();
        this.activeTab = tab;
        this.ClientConfigSave();
        this.rebuildWidgets();
    }

    private void buildTabContents() {
        int left = this.panelX + 20;
        int row = this.contentY;

        switch (this.activeTab) {
            case GENERAL -> {
                this.addLabel("CLIENT-SIDE UTILITIES", left + 4, row, COLOR_ACCENT);
                this.addLabel("PotatoCraft runs entirely on your client. No server-side mod is required.", left + 4, row + 24, COLOR_TEXT);
                this.addLabel("OPEN SETTINGS", left + 4, row + 62, COLOR_ACCENT);
                this.addLabel("O  Open this settings screen", left + 4, row + 82, COLOR_TEXT);
                this.addLabel("AUTOMATION", left + 4, row + 120, COLOR_ACCENT);
                this.addLabel("F6  Left-click automation     F7  Right-click automation", left + 4, row + 140, COLOR_TEXT);
                this.addLabel("F8  Start / stop macro         Pause  Stop all automation", left + 4, row + 160, COLOR_TEXT);
                this.addLabel("MOVEMENT & DISPLAY", left + 4, row + 198, COLOR_ACCENT);
                this.addLabel("V  Sprint toggle     B  Sneak toggle     Home  HUD", left + 4, row + 218, COLOR_TEXT);
                this.addLabel("K  Copy coordinates     C (hold)  Zoom     R  Tool switching", left + 4, row + 238, COLOR_TEXT);
                this.addLabel("Use the tabs above to customize each feature.", left + 4, row + 282, COLOR_MUTED);
            }
            case AUTOMATION -> {
                this.addAdjuster(
                    "Left-click interval",
                    ClientConfig.leftClickIntervalMs + " ms",
                    () -> ClientConfig.leftClickIntervalMs = clamp(ClientConfig.leftClickIntervalMs - 25, 50, 5000),
                    () -> ClientConfig.leftClickIntervalMs = clamp(ClientConfig.leftClickIntervalMs + 25, 50, 5000),
                    row
                );
                this.addAdjuster(
                    "Right-click interval",
                    ClientConfig.rightClickIntervalMs + " ms",
                    () -> ClientConfig.rightClickIntervalMs = clamp(ClientConfig.rightClickIntervalMs - 25, 50, 5000),
                    () -> ClientConfig.rightClickIntervalMs = clamp(ClientConfig.rightClickIntervalMs + 25, 50, 5000),
                    row + 34
                );
                this.addToggle(
                    "Automatic tool selection",
                    ClientConfig.autoToolSwitchEnabled,
                    () -> ClientConfig.autoToolSwitchEnabled = !ClientConfig.autoToolSwitchEnabled,
                    row + 78
                );
                this.addLabel("Tool selection compares mining speed and correct-tool drop eligibility.", left + 4, row + 116, COLOR_MUTED);
                this.addLabel("Only the hotbar is searched. The selected tool stays selected after mining.", left + 4, row + 134, COLOR_MUTED);
                this.addLabel("F6 and F7 can run independently or at the same time.", left + 4, row + 170, COLOR_MUTED);
            }
            case MACROS -> {
                this.addToggle("Loop macro sequence", ClientConfig.loopMacro, () -> ClientConfig.loopMacro = !ClientConfig.loopMacro, row);
                this.labels.add(new ScreenLabel(left + 4, row + 44, "ACTION SEQUENCE", COLOR_ACCENT));
                this.macroSequenceEdit = new EditBox(
                    this.font,
                    left,
                    row + 64,
                    this.panelWidth - 40,
                    24,
                    Component.literal("Macro sequence")
                );
                this.macroSequenceEdit.setMaxLength(4096);
                this.macroSequenceEdit.setValue(ClientConfig.macroSequence);
                this.macroSequenceEdit.setResponder(value -> ClientConfig.macroSequence = value);
                this.addRenderableWidget(this.macroSequenceEdit);
                this.addLabel("Use ACTION:MILLISECONDS entries separated by commas.", left + 4, row + 100, COLOR_MUTED);
                this.addLabel("Example: FORWARD:1200,ATTACK:100,WAIT:500,USE:150", left + 4, row + 118, COLOR_MUTED);
                this.addLabel("Actions: ATTACK, USE, JUMP, FORWARD, BACK, LEFT, RIGHT,", left + 4, row + 154, COLOR_TEXT);
                this.addLabel("SPRINT, SNEAK, DROP, OFFHAND, WAIT.", left + 4, row + 172, COLOR_TEXT);
                this.addLabel("Maximum 128 steps. Each duration is clamped to 50-60,000 ms.", left + 4, row + 208, COLOR_MUTED);
            }
            case MOVEMENT -> {
                this.addToggle(
                    "Sprint toggle active",
                    MovementController.isSprintEnabled(),
                    MovementController::toggleSprint,
                    row
                );
                this.addToggle(
                    "Sneak toggle active",
                    MovementController.isSneakEnabled(),
                    MovementController::toggleSneak,
                    row + 34
                );
                this.addLabel("These are temporary player-state toggles, not saved preferences.", left + 4, row + 86, COLOR_MUTED);
                this.addLabel("The macro engine can also hold SPRINT and SNEAK for timed steps.", left + 4, row + 104, COLOR_MUTED);
                this.addLabel("Emergency Stop (Pause) clears both movement toggles.", left + 4, row + 140, COLOR_MUTED);
            }
            case HUD -> {
                this.addToggle("Show PotatoCraft HUD", ClientConfig.showHud, () -> ClientConfig.showHud = !ClientConfig.showHud, row);
                this.addToggle(
                    "Warn when held item is nearly broken",
                    ClientConfig.warnLowDurability,
                    () -> ClientConfig.warnLowDurability = !ClientConfig.warnLowDurability,
                    row + 34
                );
                this.addAdjuster(
                    "Durability warning threshold",
                    ClientConfig.durabilityWarningPercent + "%",
                    () -> ClientConfig.durabilityWarningPercent = clamp(ClientConfig.durabilityWarningPercent - 5, 1, 100),
                    () -> ClientConfig.durabilityWarningPercent = clamp(ClientConfig.durabilityWarningPercent + 5, 1, 100),
                    row + 78
                );
                this.addLabel("The warning is shown for the item currently held in your main hand.", left + 4, row + 120, COLOR_MUTED);
                this.addLabel("The HUD includes coordinates, direction and automation states.", left + 4, row + 138, COLOR_MUTED);
            }
            case ZOOM -> {
                this.addToggle("Enable hold-to-zoom", ClientConfig.zoomEnabled, () -> ClientConfig.zoomEnabled = !ClientConfig.zoomEnabled, row);
                this.addAdjuster(
                    "Zoom magnification",
                    String.format(Locale.ROOT, "%.1fx", 1.0f / ClientConfig.zoomMultiplier),
                    () -> ClientConfig.zoomMultiplier = clamp(1.0f / Math.min(10.0f, (1.0f / ClientConfig.zoomMultiplier) - 0.5f), 0.05f, 1.0f),
                    () -> ClientConfig.zoomMultiplier = clamp(1.0f / Math.max(1.0f, (1.0f / ClientConfig.zoomMultiplier) + 0.5f), 0.05f, 1.0f),
                    row + 42
                );
                this.addToggle(
                    "Automatic tool selection",
                    ClientConfig.autoToolSwitchEnabled,
                    () -> ClientConfig.autoToolSwitchEnabled = !ClientConfig.autoToolSwitchEnabled,
                    row + 86
                );
                this.addLabel("Hold C to zoom. Release C to smoothly return to normal FOV.", left + 4, row + 130, COLOR_MUTED);
                this.addLabel("Magnification can be adjusted from 1.0x to 10.0x.", left + 4, row + 148, COLOR_MUTED);
                this.addLabel("Tool switching selects the fastest suitable tool from your hotbar.", left + 4, row + 184, COLOR_MUTED);
            }
        }
    }

    private void addToggle(String label, boolean enabled, Runnable action, int y) {
        int x = this.panelX + 20;
        int width = this.panelWidth - 40;
        this.addRenderableWidget(
            Button.builder(Component.literal(label + ": " + (enabled ? "ON" : "OFF")), button -> {
                action.run();
                this.saveMacroText();
                ClientConfig.save();
                this.rebuildWidgets();
            }).bounds(x, y, width, 22).build()
        );
    }

    private void addAdjuster(String label, String value, Runnable decrease, Runnable increase, int y) {
        int x = this.panelX + 20;
        this.labels.add(new ScreenLabel(x + 4, y + 7, label + ": " + value, COLOR_TEXT));
        this.addRenderableWidget(
            Button.builder(Component.literal("-"), button -> this.updateSetting(decrease))
                .bounds(this.panelX + this.panelWidth - 96, y, 34, 22)
                .build()
        );
        this.addRenderableWidget(
            Button.builder(Component.literal("+"), button -> this.updateSetting(increase))
                .bounds(this.panelX + this.panelWidth - 56, y, 34, 22)
                .build()
        );
    }

    private void updateSetting(Runnable update) {
        update.run();
        this.saveMacroText();
        ClientConfig.save();
        this.rebuildWidgets();
    }

    private void addLabel(String value, int x, int y, int color) {
        this.labels.add(new ScreenLabel(x, y, value, color));
    }

    private void resetCurrentTab() {
        switch (this.activeTab) {
            case GENERAL -> {
            }
            case AUTOMATION -> {
                ClientConfig.leftClickIntervalMs = 120;
                ClientConfig.rightClickIntervalMs = 250;
                ClientConfig.autoToolSwitchEnabled = true;
            }
            case MACROS -> {
                ClientConfig.loopMacro = true;
                ClientConfig.macroSequence = "ATTACK:150,WAIT:350,USE:150,WAIT:500";
            }
            case MOVEMENT -> {
                if (MovementController.isSprintEnabled()) {
                    MovementController.toggleSprint();
                }
                if (MovementController.isSneakEnabled()) {
                    MovementController.toggleSneak();
                }
            }
            case HUD -> {
                ClientConfig.showHud = true;
                ClientConfig.warnLowDurability = true;
                ClientConfig.durabilityWarningPercent = 15;
            }
            case ZOOM -> {
                ClientConfig.zoomEnabled = true;
                ClientConfig.zoomMultiplier = 0.25f;
                ClientConfig.autoToolSwitchEnabled = true;
            }
        }

        ClientConfig.save();
        this.rebuildWidgets();
    }

    private void saveMacroText() {
        if (this.macroSequenceEdit != null) {
            ClientConfig.macroSequence = this.macroSequenceEdit.getValue().trim();
        }
    }

    private void ClientConfigSave() {
        ClientConfig.save();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(0, 0, this.width, this.height, 0xB00A1018);
        graphics.fill(this.panelX, PANEL_TOP, this.panelX + this.panelWidth, this.height - PANEL_BOTTOM_MARGIN, 0xF018222E);
        graphics.fill(this.panelX, PANEL_TOP, this.panelX + this.panelWidth, PANEL_TOP + 3, COLOR_ACCENT);
        graphics.outline(this.panelX, PANEL_TOP, this.panelWidth, this.height - PANEL_TOP - PANEL_BOTTOM_MARGIN, 0xFF425364);
        graphics.horizontalLine(this.panelX + 16, this.panelX + this.panelWidth - 16, this.height - 62, 0xFF3A4B5D);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, this.title, this.width / 2, PANEL_TOP + 13, COLOR_TEXT);
        graphics.centeredText(this.font, "Client configuration", this.width / 2, PANEL_TOP + 34, COLOR_MUTED);

        for (ScreenLabel label : this.labels) {
            graphics.text(this.font, label.text(), label.x(), label.y(), label.color(), true);
        }

        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        this.saveMacroText();
        ClientConfig.save();
        this.minecraft.gui.setScreen(this.parent);
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static float clamp(float value, float minimum, float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private enum SettingsTab {
        GENERAL("General"),
        AUTOMATION("Automation"),
        MACROS("Macros"),
        MOVEMENT("Movement"),
        HUD("HUD"),
        ZOOM("Zoom");

        private final String label;

        SettingsTab(String label) {
            this.label = label;
        }
    }

    private record ScreenLabel(int x, int y, String text, int color) {
    }
}
