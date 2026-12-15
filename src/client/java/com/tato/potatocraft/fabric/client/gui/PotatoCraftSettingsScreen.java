package com.tato.potatocraft.fabric.client.gui;

import com.tato.potatocraft.fabric.client.survival.AutoClutchController;
import com.tato.potatocraft.fabric.client.survival.AutoTotemController;
import com.tato.potatocraft.fabric.client.gathering.AutoToolSwitcher;

import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.gathering.ClientHarvestCompatibility;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.baritone.BaritoneCommandController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.survival.DeathRecoveryController;
import com.tato.potatocraft.fabric.client.inventory.InventoryDumpController;
import com.tato.potatocraft.fabric.client.inventory.CobbleSellController;
import com.tato.potatocraft.fabric.client.inventory.NearbyLootController;
import com.tato.potatocraft.fabric.client.automation.ClickAutomation;
import com.tato.potatocraft.fabric.client.MovementController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import baritone.api.cache.IWaypoint;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PotatoCraftSettingsScreen extends Screen {
    private static final int PANEL_TOP = 8;
    private static final int PANEL_BOTTOM_MARGIN = 8;
    private static final int COLOR_TEXT = 0xFFF0F3F8;
    private static final int COLOR_MUTED = 0xFF9AA8B8;
    private static final int COLOR_ACCENT = 0xFF73C9A5;

    private final Screen parent;
    private final List<ScreenLabel> labels = new ArrayList<>();
    private final List<ScreenLabel> sidebarLabels = new ArrayList<>();
    private final List<ScreenRect> settingCards = new ArrayList<>();
    private SettingsTab activeTab;
    private EditBox macroSequenceEdit;
    private EditBox miningSelectorEdit;
    private EditBox forestrySelectorEdit;
    private EditBox miningTrashItemsEdit;
    private EditBox forestryTrashItemsEdit;
    private String cachedMiningPreviewSelector;
    private String cachedMiningPreviewDimension;
    private List<Block> cachedMiningPreviewMatches = List.of();
    private String cachedForestryPreviewSelector;
    private List<Block> cachedForestryPreviewMatches = List.of();
    private EditBox farmPickupFilterEdit;
    private EditBox itemPickupFilterEdit;
    private EditBox inventoryRestockRulesEdit;
    private EditBox cobbleSellPriceEdit;
    private EditBox cobbleSellValueEdit;
    private EditBox cobbleSellCommandEdit;
    private EditBox shopPurchaseCommandEdit;
    private EditBox shopPurchaseSlotsEdit;
    private EditBox shopPurchaseExpectedNamesEdit;
    private EditBox inventoryDumpChestFilterEdit;
    private EditBox dumpChestNameEdit;
    private String inventoryDumpChestFilterDraft;
    private EditBox serverHomeCommandEdit;
    private EditBox schematicPathEdit;
    private BaritoneFeatureController.SchematicPreview schematicPreview;
    private int schematicPage;
    private EditBox waypointNameEdit;
    private EditBox waypointTargetEdit;
    private EditBox excavationCornerAEdit;
    private EditBox excavationCornerBEdit;
    private EditBox baritoneCommandEdit;
    private String baritoneCommandDraft = "";
    private int panelX;
    private int panelWidth;
    private int sidebarWidth;
    private int contentX;
    private int contentWidth;
    private EditBox navigationSearch;
    private boolean restoringNavigationSearch;
    private int contentY;
    private int contentScrollOffset;
    private int contentWidgetStartIndex;
    private int navigationWidgetStartIndex;
    private int navigationWidgetEndIndex;
    private String navigationSearchDraft = "";
    private int navigationScrollOffset;

    public PotatoCraftSettingsScreen(Screen parent) {
        super(Component.literal("PotatoCraft Settings"));
        this.parent = parent;
        this.activeTab = getSavedTab();
    }

    private static SettingsTab getSavedTab() {
        try {
            if ("GATHERING".equalsIgnoreCase(ClientConfig.lastSettingsTab)) {
                ClientConfig.lastSettingsTab = SettingsTab.MINING.name();
                return SettingsTab.MINING;
            }
            return SettingsTab.valueOf(ClientConfig.lastSettingsTab);
        } catch (IllegalArgumentException | NullPointerException exception) {
            return SettingsTab.GENERAL;
        }
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.labels.clear();
        this.sidebarLabels.clear();
        this.settingCards.clear();
        this.macroSequenceEdit = null;
        this.miningSelectorEdit = null;
        this.forestrySelectorEdit = null;
        this.miningTrashItemsEdit = null;
        this.forestryTrashItemsEdit = null;
        this.farmPickupFilterEdit = null;
        this.itemPickupFilterEdit = null;
        this.inventoryRestockRulesEdit = null;
        this.cobbleSellPriceEdit = null;
        this.cobbleSellValueEdit = null;
        this.cobbleSellCommandEdit = null;
        this.shopPurchaseCommandEdit = null;
        this.shopPurchaseSlotsEdit = null;
        this.shopPurchaseExpectedNamesEdit = null;
        this.inventoryDumpChestFilterEdit = null;
        this.dumpChestNameEdit = null;
        this.serverHomeCommandEdit = null;
        this.schematicPathEdit = null;
        this.waypointNameEdit = null;
        this.waypointTargetEdit = null;
        this.excavationCornerAEdit = null;
        this.excavationCornerBEdit = null;
        this.baritoneCommandEdit = null;
        this.navigationSearch = null;

        this.panelWidth = Math.max(304, Math.min(1120, this.width - 12));
        this.panelX = (this.width - this.panelWidth) / 2;
        this.sidebarWidth = clamp(this.panelWidth / 4, 92, 224);
        this.contentX = this.panelX + this.sidebarWidth + 18;
        this.contentWidth = this.panelWidth - this.sidebarWidth - 30;
        this.contentY = PANEL_TOP + 76;
        this.contentScrollOffset = clamp(this.contentScrollOffset, 0, this.getMaximumScroll());

        int searchWidth = Math.max(64, this.sidebarWidth - 24);
        this.navigationSearch = new EditBox(this.font, this.panelX + 12, PANEL_TOP + 62, searchWidth, 20, Component.literal("Search settings"));
        this.navigationSearch.setHint(Component.literal("Search..."));
        this.restoringNavigationSearch = true;
        this.navigationSearch.setValue(this.navigationSearchDraft);
        this.restoringNavigationSearch = false;
        this.navigationSearch.setResponder(value -> {
            if (!this.restoringNavigationSearch) {
                this.rebuildNavigation();
            }
        });
        this.addRenderableWidget(this.navigationSearch);

        this.navigationWidgetStartIndex = this.children().size();
        this.navigationScrollOffset = clamp(this.navigationScrollOffset, 0, this.getNavigationMaximumScroll());
        this.buildNavigation();
        this.navigationWidgetEndIndex = this.children().size();
        this.addRenderableWidget(
            Button.builder(Component.literal("Reset tab"), button -> this.resetCurrentTab())
                .bounds(this.contentX + 4, this.height - 30, 104, 18)
                .build()
        );
        this.addRenderableWidget(
            Button.builder(Component.literal("Done"), button -> this.onClose())
                .bounds(this.panelX + this.panelWidth - 116, this.height - 30, 100, 18)
                .build()
        );

        this.contentWidgetStartIndex = this.children().size();
        this.buildTabContents();
        this.updateNavigationWidgetVisibility();
        this.updateContentWidgetVisibility();
    }

    private void buildNavigation() {
        int y = PANEL_TOP + 90 - this.navigationScrollOffset;
        String filter = this.navigationSearch == null ? "" : this.navigationSearch.getValue().toLowerCase(Locale.ROOT);
        String currentGroup = "";
        for (SettingsTab tab : SettingsTab.values()) {
            if (!filter.isBlank() && !tab.label.toLowerCase(Locale.ROOT).contains(filter)
                && !tab.group.toLowerCase(Locale.ROOT).contains(filter)) {
                continue;
            }
            if (!tab.group.equals(currentGroup)) {
                currentGroup = tab.group;
                this.sidebarLabels.add(new ScreenLabel(this.panelX + 14, y + 4, currentGroup.toUpperCase(Locale.ROOT), COLOR_ACCENT));
                y += 20;
            }
            SettingsTab selected = tab;
            String prefix = tab == this.activeTab ? "» " : "  ";
            this.addRenderableWidget(
                Button.builder(Component.literal(prefix + tab.label), button -> this.selectTab(selected))
                    .bounds(this.panelX + 8, y, this.sidebarWidth - 16, 22)
                    .build()
            );
            y += 25;
        }
    }

    private void rebuildNavigation() {
        if (this.navigationSearch == null) {
            return;
        }
        this.navigationSearchDraft = this.navigationSearch.getValue();
        this.saveMacroText();
        this.saveBaritoneCommandDraft();
        this.saveGatheringSelectors();
        this.saveFarmPickupFilter();
        this.saveItemPickupFilter();
        this.rebuildWidgets();

        // The search responder rebuilds the screen to refresh filtered navigation buttons.
        // Reassign focus to the replacement EditBox so consecutive keystrokes keep working.
        if (this.navigationSearch != null) {
            this.setFocused(this.navigationSearch);
            this.navigationSearch.setFocused(true);
            this.navigationSearch.setCursorPosition(this.navigationSearch.getValue().length());
        }
    }

    private void updateNavigationWidgetVisibility() {
        int top = PANEL_TOP + 88;
        int bottom = this.height - 48;
        for (int index = this.navigationWidgetStartIndex; index < this.navigationWidgetEndIndex && index < this.children().size(); index++) {
            if (this.children().get(index) instanceof AbstractWidget widget) {
                widget.visible = widget.getY() >= top && widget.getY() + widget.getHeight() <= bottom;
            }
        }
    }

    private int getNavigationMaximumScroll() {
        int count = 0;
        String filter = this.navigationSearch == null ? "" : this.navigationSearch.getValue().toLowerCase(Locale.ROOT);
        String currentGroup = "";
        int height = 0;
        for (SettingsTab tab : SettingsTab.values()) {
            if (!filter.isBlank() && !tab.label.toLowerCase(Locale.ROOT).contains(filter)
                && !tab.group.toLowerCase(Locale.ROOT).contains(filter)) {
                continue;
            }
            if (!tab.group.equals(currentGroup)) {
                currentGroup = tab.group;
                height += 20;
            }
            height += 25;
            count++;
        }
        return Math.max(0, height - (this.height - 48 - (PANEL_TOP + 90)));
    }

    private void updateContentWidgetVisibility() {
        int top = this.getContentViewportTop();
        int bottom = this.getContentViewportBottom();
        for (int index = this.contentWidgetStartIndex; index < this.children().size(); index++) {
            if (this.children().get(index) instanceof AbstractWidget widget) {
                widget.visible = widget.getY() >= top && widget.getY() + widget.getHeight() <= bottom;
            }
        }
    }

    private void selectTab(SettingsTab tab) {
        this.saveMacroText();
        this.saveBaritoneCommandDraft();
        this.saveGatheringSelectors();
        this.saveInventoryRestockRules();
        this.saveFarmPickupFilter();
        this.saveItemPickupFilter();
        this.activeTab = tab;
        ClientConfig.lastSettingsTab = tab.name();
        this.contentScrollOffset = 0;
        this.ClientConfigSave();
        this.rebuildWidgets();
    }

    private int getContentViewportTop() {
        return this.contentY - 8;
    }

    private int getContentViewportBottom() {
        return this.height - 54;
    }

    private int getMaximumScroll() {
        return Math.max(0, this.contentY + this.getActiveTabContentHeight() - this.getContentViewportBottom());
    }

    private int getActiveTabContentHeight() {
        return switch (this.activeTab) {
            case GENERAL -> this.contentWidth >= 520 ? 190 : 280;
            case AUTOMATION -> 640;
            case SHOP -> 360;
            case MACROS -> 230;
            case MOVEMENT -> 160;
            case HUD -> 160;
            case ZOOM -> 252;
            case MINING -> 842 + (this.contentWidth - 20 < 354 ? 112 : 56) + InventoryDumpController.getDumpPointCount(Minecraft.getInstance()) * 28;
            case FORESTRY -> 360;
            case EXCAVATION -> 380;
            case FARMING -> 570;
            case BUILDER -> 480;
            case EXPLORATION -> 260;
            case BARITONE -> 370;
            case WAYPOINTS -> 494 + Math.max(0, BaritoneFeatureController.getWaypoints().size() - 5) * 22;
            case THREATS -> 600;
            case SURVIVAL -> 480;
        };
    }

    private void drawPotatoMascot(GuiGraphicsExtractor graphics, int x, int y) {
        graphics.fill(x + 8, y + 3, x + 39, y + 29, 0xFFE2B86F);
        graphics.fill(x + 4, y + 8, x + 43, y + 25, 0xFFE2B86F);
        graphics.fill(x + 10, y + 1, x + 37, y + 5, 0xFFE2B86F);
        graphics.fill(x + 8, y + 7, x + 12, y + 11, 0xFFB98545);
        graphics.fill(x + 34, y + 19, x + 39, y + 23, 0xFFB98545);
        graphics.fill(x + 15, y + 12, x + 18, y + 16, 0xFF30251C);
        graphics.fill(x + 29, y + 12, x + 32, y + 16, 0xFF30251C);
        graphics.fill(x + 20, y + 20, x + 28, y + 22, 0xFF8D4E38);
        graphics.fill(x + 20, y + 1, x + 23, y - 5, 0xFF73C9A5);
        graphics.fill(x + 22, y - 5, x + 29, y - 8, 0xFF73C9A5);
        graphics.fill(x + 12, y + 19, x + 16, y + 22, 0xFFD98E78);
        graphics.fill(x + 31, y + 19, x + 35, y + 22, 0xFFD98E78);
    }

    private void buildTabContents() {
        int left = this.contentX + 10;
        int row = this.contentY - this.contentScrollOffset;

        switch (this.activeTab) {
            case GENERAL -> {
                int cardGap = 12;
                int cardWidth = this.contentWidth >= 520 ? (this.contentWidth - 32) / 2 : this.contentWidth - 20;
                int utilitiesX = this.contentWidth >= 520 ? left + cardWidth + cardGap : left;
                int utilitiesY = this.contentWidth >= 520 ? row : row + 126;
                this.addLabel("OVERVIEW", left + 4, row, COLOR_ACCENT);
                this.addLabel("GATHERING", left + 12, row + 18, COLOR_ACCENT);
                this.addLabel(AutonomousGatheringController.getStatus(), left + 12, row + 48, COLOR_TEXT);
                this.addLabel("TARGET  " + (AutonomousGatheringController.getActiveTarget().isBlank() ? "None" : AutonomousGatheringController.getActiveTarget()), left + 12, row + 76, COLOR_TEXT);
                this.addLabel("CLIENT UTILITIES", utilitiesX + 12, utilitiesY + 18, COLOR_ACCENT);
                this.addLabel("HUD  " + (ClientConfig.showHud ? "Enabled" : "Disabled"), utilitiesX + 12, utilitiesY + 48, COLOR_TEXT);
                this.addLabel("ZOOM  " + (ClientConfig.zoomEnabled ? "Enabled" : "Disabled"), utilitiesX + 12, utilitiesY + 68, COLOR_TEXT);
                this.addLabel("AUTO TOOL  " + (ClientConfig.autoToolSwitchEnabled ? "Enabled" : "Disabled"), utilitiesX + 12, utilitiesY + 88, COLOR_TEXT);
            }
            case SHOP -> {
                this.addLabel("SHOP RESTOCKING", left + 4, row, COLOR_ACCENT);
                this.addToggle(
                    "Automatically buy a replacement copper pickaxe",
                    ClientConfig.shopPurchaseEnabled,
                    () -> ClientConfig.shopPurchaseEnabled = !ClientConfig.shopPurchaseEnabled,
                    row + 24
                );
                this.labels.add(new ScreenLabel(left + 4, row + 58, "Restocks when no copper pickaxe is found, or all carried copper picks are at or below the durability threshold.", COLOR_MUTED));
                this.addLabel("Shop command", left + 4, row + 88, COLOR_TEXT);
                this.shopPurchaseCommandEdit = new EditBox(this.font, left, row + 108, this.contentWidth - 20, 22, Component.literal("/shop"));
                this.shopPurchaseCommandEdit.setMaxLength(128);
                this.shopPurchaseCommandEdit.setValue(ClientConfig.shopPurchaseCommand);
                this.shopPurchaseCommandEdit.setResponder(value -> ClientConfig.shopPurchaseCommand = value);
                this.addRenderableWidget(this.shopPurchaseCommandEdit);
                this.addLabel("Menu slot sequence (comma-separated)", left + 4, row + 140, COLOR_TEXT);
                this.shopPurchaseSlotsEdit = new EditBox(this.font, left, row + 160, this.contentWidth - 20, 22, Component.literal("23,11,13"));
                this.shopPurchaseSlotsEdit.setMaxLength(128);
                this.shopPurchaseSlotsEdit.setValue(ClientConfig.shopPurchaseSlots);
                this.shopPurchaseSlotsEdit.setResponder(value -> ClientConfig.shopPurchaseSlots = value);
                this.addRenderableWidget(this.shopPurchaseSlotsEdit);
                this.addLabel("Expected item names (separated with |)", left + 4, row + 192, COLOR_TEXT);
                this.shopPurchaseExpectedNamesEdit = new EditBox(this.font, left, row + 212, this.contentWidth - 20, 22, Component.literal("Tools & Combat|Tools|Copper Pick"));
                this.shopPurchaseExpectedNamesEdit.setMaxLength(512);
                this.shopPurchaseExpectedNamesEdit.setValue(ClientConfig.shopPurchaseExpectedNames);
                this.shopPurchaseExpectedNamesEdit.setResponder(value -> ClientConfig.shopPurchaseExpectedNames = value);
                this.addRenderableWidget(this.shopPurchaseExpectedNamesEdit);
                this.addAdjuster(
                    "Replace pick when remaining durability is at or below",
                    ClientConfig.shopPurchaseDurabilityPercent + "%",
                    () -> ClientConfig.shopPurchaseDurabilityPercent = clamp(ClientConfig.shopPurchaseDurabilityPercent - 5, 1, 100),
                    () -> ClientConfig.shopPurchaseDurabilityPercent = clamp(ClientConfig.shopPurchaseDurabilityPercent + 5, 1, 100),
                    row + 248
                );
                this.addLabel("Status: " + com.tato.potatocraft.fabric.client.inventory.ShopPurchaseController.getStatus(), left + 4, row + 286, COLOR_TEXT);
                this.labels.add(new ScreenLabel(left + 4, row + 306, "Each slot is checked against its expected display name before it is clicked.", COLOR_MUTED));
                this.addRenderableWidget(Button.builder(Component.literal("Save shop settings"), button -> {
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left, row + 326, 152, 22).build());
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
                this.addLabel("Tool selection compares drop eligibility, pickaxe preference, speed, and durability.", left + 4, row + 116, COLOR_MUTED);
                this.addLabel("Manual auto-tool switching stays out of Baritone gathering tasks.", left + 4, row + 134, COLOR_MUTED);
                this.addToggle(
                    "Hold to mine (F6): " + (ClientConfig.leftClickHoldMode ? "HOLD" : "REPEATED CLICKS"),
                    ClientConfig.leftClickHoldMode,
                    () -> {
                        ClientConfig.leftClickHoldMode = !ClientConfig.leftClickHoldMode;
                        ClickAutomation.onLeftClickModeChanged();
                    },
                    row + 160
                );
                this.addLabel("F6 starts/stops left-click automation. HOLD keeps attack pressed; right-click remains repeated clicks on F7.", left + 4, row + 198, COLOR_MUTED);

                this.addLabel("COBBLESTONE SELLING", left + 4, row + 232, COLOR_ACCENT);
                this.addToggle(
                    "Auto-sell marked cobblestone stockpiles",
                    ClientConfig.cobbleSellEnabled,
                    () -> ClientConfig.cobbleSellEnabled = !ClientConfig.cobbleSellEnabled,
                    row + 250
                );
                this.addAdjuster(
                    "Sell after this many newly gathered cobblestone (0 disables count trigger)",
                    Integer.toString(ClientConfig.cobbleSellTriggerCount),
                    () -> ClientConfig.cobbleSellTriggerCount = clamp(ClientConfig.cobbleSellTriggerCount - 256, 0, 1000000),
                    () -> ClientConfig.cobbleSellTriggerCount = clamp(ClientConfig.cobbleSellTriggerCount + 256, 0, 1000000),
                    row + 284
                );
                this.addLabel("Unit price per cobblestone", left + 4, row + 316, COLOR_TEXT);
                this.cobbleSellPriceEdit = new EditBox(this.font, left, row + 336, this.contentWidth - 20, 22, Component.literal("0.00"));
                this.cobbleSellPriceEdit.setMaxLength(24);
                this.cobbleSellPriceEdit.setValue(String.format(Locale.ROOT, "%.4f", ClientConfig.cobbleSellUnitPrice));
                this.cobbleSellPriceEdit.setResponder(value -> ClientConfig.cobbleSellUnitPrice = parseDecimal(value, ClientConfig.cobbleSellUnitPrice));
                this.addRenderableWidget(this.cobbleSellPriceEdit);
                this.addLabel("Sell when estimated value reaches (0 disables value trigger)", left + 4, row + 364, COLOR_TEXT);
                this.cobbleSellValueEdit = new EditBox(this.font, left, row + 384, this.contentWidth - 20, 22, Component.literal("0.00"));
                this.cobbleSellValueEdit.setMaxLength(24);
                this.cobbleSellValueEdit.setValue(String.format(Locale.ROOT, "%.2f", ClientConfig.cobbleSellTriggerValue));
                this.cobbleSellValueEdit.setResponder(value -> ClientConfig.cobbleSellTriggerValue = parseDecimal(value, ClientConfig.cobbleSellTriggerValue));
                this.addRenderableWidget(this.cobbleSellValueEdit);
                this.addLabel("Sell GUI command", left + 4, row + 412, COLOR_TEXT);
                this.cobbleSellCommandEdit = new EditBox(this.font, left, row + 432, this.contentWidth - 20, 22, Component.literal("/sellgui"));
                this.cobbleSellCommandEdit.setMaxLength(128);
                this.cobbleSellCommandEdit.setValue(ClientConfig.cobbleSellCommand);
                this.cobbleSellCommandEdit.setResponder(value -> ClientConfig.cobbleSellCommand = value);
                this.addRenderableWidget(this.cobbleSellCommandEdit);
                this.addLabel("All cobblestone stacks are moved into the sell GUI, then the GUI is closed to sell.", left + 4, row + 460, COLOR_MUTED);
                this.addRenderableWidget(Button.builder(
                    Component.literal("After sale: " + ClientConfig.cobbleSellAfterAction),
                    button -> {
                        ClientConfig.cobbleSellAfterAction = switch (ClientConfig.cobbleSellAfterAction) {
                            case "STOP" -> "HOME";
                            case "HOME" -> "CONTINUE";
                            default -> "STOP";
                        };
                        ClientConfig.save();
                        this.rebuildWidgets();
                    }
                ).bounds(left, row + 510, 152, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Save sell settings"), button -> {
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left + 160, row + 510, 152, 22).build());
                int cobbleStock = CobbleSellController.getAvailableCobbleCount(this.minecraft);
                this.addLabel("Marked stock: " + cobbleStock + " cobblestone | Estimated: "
                    + String.format(Locale.ROOT, "$%,.2f", cobbleStock * ClientConfig.cobbleSellUnitPrice),
                    left + 4, row + 540, COLOR_TEXT);
                this.addLabel("Status: " + CobbleSellController.getStatus(), left + 4, row + 560, COLOR_TEXT);
                this.addLabel("Mark source chests in Gathering > Chest category > Cobble sale stockpile.", left + 4, row + 582, COLOR_MUTED);
                this.addLabel("After selling, CONTINUE resumes mining; HOME uses your configured /home command; STOP ends mining.", left + 4, row + 600, COLOR_MUTED);
            }
            case MACROS -> {
                this.addToggle("Loop macro sequence", ClientConfig.loopMacro, () -> ClientConfig.loopMacro = !ClientConfig.loopMacro, row);
                this.labels.add(new ScreenLabel(left + 4, row + 44, "ACTION SEQUENCE", COLOR_ACCENT));
                this.macroSequenceEdit = new EditBox(
                    this.font,
                    left,
                    row + 64,
                    this.contentWidth - 20,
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
            case MINING -> {
                this.addLabel("MINING TARGET", left + 4, row, COLOR_ACCENT);
                this.miningSelectorEdit = new EditBox(this.font, left, row + 20, this.contentWidth - 156, 22, Component.literal("Mining selector"));
                this.miningSelectorEdit.setMaxLength(128);
                this.miningSelectorEdit.setValue(ClientConfig.miningSelector);
                this.miningSelectorEdit.setResponder(value -> ClientConfig.miningSelector = value);
                this.addRenderableWidget(this.miningSelectorEdit);
                this.addAdjuster("Additional matching drops (0 = unlimited)", Integer.toString(ClientConfig.miningQuantity),
                    () -> ClientConfig.miningQuantity = clamp(ClientConfig.miningQuantity - 16, 0, 100000),
                    () -> ClientConfig.miningQuantity = clamp(ClientConfig.miningQuantity + 16, 0, 100000), row + 54);
                this.addRenderableWidget(Button.builder(Component.literal("Start mining"), button -> {
                    this.saveGatheringSelectors();
                    AutonomousGatheringController.startMining(this.minecraft);
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left, row + 84, 124, 22).build());

                this.addRenderableWidget(Button.builder(Component.literal("Start 2x3x32 tunnel"), button -> {
                    BaritoneFeatureController.startTunnel(this.minecraft, 2, 3, 32);
                    this.rebuildWidgets();
                }).bounds(left + 136, row + 84, 124, 22).build());

                this.addRenderableWidget(Button.builder(Component.literal("3 parallel branches"), button -> {
                    BaritoneFeatureController.startBranchMining(this.minecraft, 2, 32, 3, 4);
                    this.rebuildWidgets();
                }).bounds(left, row + 112, 124, 22).build());
                this.addLabel("Three 2x1x32 lanes, spaced four blocks apart. Stops with fewer than two empty slots.", left + 4, row + 136, COLOR_MUTED);


                this.addToggle(
                    "Precision mining (walk instead of sprint)",
                    ClientConfig.miningPrecisionMode,
                    () -> ClientConfig.miningPrecisionMode = !ClientConfig.miningPrecisionMode,
                    row + 156
                );
                this.addLabel("Reduces corner clipping; restores your Baritone movement settings when stopped.", left + 4, row + 184, COLOR_MUTED);
                this.addLabel("Status: " + AutonomousGatheringController.getStatus(), left + 4, row + 206, COLOR_TEXT);
                this.addToggle(
                    "Drop configured junk blocks when inventory is full",
                    ClientConfig.miningAutoDropJunkEnabled,
                    () -> ClientConfig.miningAutoDropJunkEnabled = !ClientConfig.miningAutoDropJunkEnabled,
                    row + 232
                );
                this.miningTrashItemsEdit = new EditBox(this.font, left, row + 260, this.contentWidth - 124, 22, Component.literal("Exact block item IDs"));
                this.miningTrashItemsEdit.setMaxLength(1024);
                this.miningTrashItemsEdit.setValue(ClientConfig.miningTrashItemIds);
                this.miningTrashItemsEdit.setResponder(value -> ClientConfig.miningTrashItemIds = value);
                this.addRenderableWidget(this.miningTrashItemsEdit);
                this.addRenderableWidget(Button.builder(Component.literal("Defaults"), button -> {
                    ClientConfig.miningTrashItemIds = ClientConfig.DEFAULT_GATHERING_TRASH_ITEM_IDS;
                    this.rebuildWidgets();
                }).bounds(left + this.contentWidth - 114, row + 260, 94, 22).build());
                this.addLabel("Only exact block IDs are dropped: cobblestone, andesite, diorite, granite, tuff and more. Ores, raw mats, gear and food stay protected.",
                    left + 4, row + 288, COLOR_MUTED);
                this.addToggle(
                    "Loot valuable items from nearby spawner/mineshaft containers",
                    ClientConfig.miningAutoLootChestsEnabled,
                    () -> ClientConfig.miningAutoLootChestsEnabled = !ClientConfig.miningAutoLootChestsEnabled,
                    row + 316
                );
                this.addLabel("Checks dungeon chests and mineshaft chest minecarts. Unvaluable items stay in the container.",
                    left + 4, row + 344, COLOR_MUTED);
                this.addLabel("Loot status: " + NearbyLootController.getStatus(), left + 4, row + 366, COLOR_TEXT);
                int dumpControlsY = row + 450;
                int dumpControlsWidth = this.contentWidth - 20;
                boolean compactDumpControls = dumpControlsWidth < 354;
                if (compactDumpControls) {
                    this.addRenderableWidget(Button.builder(Component.literal("Add looked-at chest as dump point"), button -> {
                        InventoryDumpController.addLookedAtChest(this.minecraft);
                        this.rebuildWidgets();
                    }).bounds(left, dumpControlsY, dumpControlsWidth, 22).build());
                    this.addRenderableWidget(Button.builder(
                        Component.literal("Auto dump: " + (ClientConfig.inventoryAutoDumpEnabled ? "ON" : "OFF")),
                        button -> {
                            ClientConfig.inventoryAutoDumpEnabled = !ClientConfig.inventoryAutoDumpEnabled;
                            ClientConfig.save();
                            this.rebuildWidgets();
                        }
                    ).bounds(left, dumpControlsY + 28, dumpControlsWidth, 22).build());
                    this.addRenderableWidget(Button.builder(Component.literal("Chest category: " + InventoryDumpController.getLookedAtChestRole(this.minecraft)), button -> {
                        InventoryDumpController.cycleLookedAtChestRole(this.minecraft);
                        this.rebuildWidgets();
                    }).bounds(left, dumpControlsY + 56, dumpControlsWidth, 22).build());
                    this.addRenderableWidget(Button.builder(Component.literal("Remove looked-at chest"), button -> {
                        InventoryDumpController.removeLookedAtChest(this.minecraft);
                        this.rebuildWidgets();
                    }).bounds(left, dumpControlsY + 84, dumpControlsWidth, 22).build());
                } else {
                    this.addRenderableWidget(Button.builder(Component.literal("Add looked-at chest as dump point"), button -> {
                        InventoryDumpController.addLookedAtChest(this.minecraft);
                        this.rebuildWidgets();
                    }).bounds(left, dumpControlsY, 206, 22).build());
                    this.addRenderableWidget(Button.builder(
                        Component.literal("Auto dump: " + (ClientConfig.inventoryAutoDumpEnabled ? "ON" : "OFF")),
                        button -> {
                            ClientConfig.inventoryAutoDumpEnabled = !ClientConfig.inventoryAutoDumpEnabled;
                            ClientConfig.save();
                            this.rebuildWidgets();
                        }
                    ).bounds(left + 214, dumpControlsY, 132, 22).build());
                    this.addRenderableWidget(Button.builder(Component.literal("Chest category: " + InventoryDumpController.getLookedAtChestRole(this.minecraft)), button -> {
                        InventoryDumpController.cycleLookedAtChestRole(this.minecraft);
                        this.rebuildWidgets();
                    }).bounds(left, dumpControlsY + 28, 206, 22).build());
                    this.addRenderableWidget(Button.builder(Component.literal("Remove looked-at chest"), button -> {
                        InventoryDumpController.removeLookedAtChest(this.minecraft);
                        this.rebuildWidgets();
                    }).bounds(left + 214, dumpControlsY + 28, 132, 22).build());
                }

                int dumpControlsHeight = compactDumpControls ? 106 : 50;
                int freeSlotsY = dumpControlsY + dumpControlsHeight + 8;
                this.addAdjuster(
                    "Keep this many free slots before dumping",
                    Integer.toString(ClientConfig.inventoryDumpFreeSlots),
                    () -> ClientConfig.inventoryDumpFreeSlots = clamp(ClientConfig.inventoryDumpFreeSlots - 1, 1, 12),
                    () -> ClientConfig.inventoryDumpFreeSlots = clamp(ClientConfig.inventoryDumpFreeSlots + 1, 1, 12),
                    freeSlotsY
                );
                this.addLabel("CUSTOM CHEST ITEM FILTER", left + 4, freeSlotsY + 34, COLOR_ACCENT);
                this.inventoryDumpChestFilterEdit = new EditBox(this.font, left, freeSlotsY + 54, this.contentWidth - 20, 22, Component.literal("minecraft:rotten_flesh,minecraft:spider_eye"));
                this.inventoryDumpChestFilterEdit.setMaxLength(1024);
                this.inventoryDumpChestFilterEdit.setValue(this.inventoryDumpChestFilterDraft == null
                    ? InventoryDumpController.getLookedAtChestFilter(this.minecraft)
                    : this.inventoryDumpChestFilterDraft);
                this.inventoryDumpChestFilterEdit.setResponder(value -> this.inventoryDumpChestFilterDraft = value);
                this.addRenderableWidget(this.inventoryDumpChestFilterEdit);
                this.addRenderableWidget(Button.builder(Component.literal("Apply filter to looked-at chest"), button -> {
                    if (this.inventoryDumpChestFilterEdit != null) {
                        this.inventoryDumpChestFilterDraft = this.inventoryDumpChestFilterEdit.getValue();
                        InventoryDumpController.setLookedAtChestFilter(this.minecraft, this.inventoryDumpChestFilterDraft);
                    }
                    this.rebuildWidgets();
                }).bounds(left, freeSlotsY + 82, Math.min(206, this.contentWidth - 20), 22).build());
                this.addLabel("Comma-separated exact item IDs. Applying this assigns the chest to Custom.", left + 4, freeSlotsY + 108, COLOR_MUTED);
                this.addLabel("Cobble sale stockpile stores only cobblestone; the sell controller later withdraws from these marked chests.", left + 4, freeSlotsY + 126, COLOR_MUTED);
                this.addLabel("CHEST RESTOCK RULES", left + 4, freeSlotsY + 154, COLOR_ACCENT);
                this.inventoryRestockRulesEdit = new EditBox(this.font, left, freeSlotsY + 174, this.contentWidth - 20, 22, Component.literal("item id=count"));
                this.inventoryRestockRulesEdit.setMaxLength(512);
                this.inventoryRestockRulesEdit.setValue(ClientConfig.inventoryRestockRules);
                this.inventoryRestockRulesEdit.setResponder(value -> ClientConfig.inventoryRestockRules = value);
                this.addRenderableWidget(this.inventoryRestockRulesEdit);
                this.addToggle(
                    "Auto-restock matching items when a chest is opened",
                    ClientConfig.inventoryRestockEnabled,
                    () -> ClientConfig.inventoryRestockEnabled = !ClientConfig.inventoryRestockEnabled,
                    freeSlotsY + 202
                );
                this.addLabel("Example: minecraft:torch=64,minecraft:cooked_beef=32. Quick-moves only listed items.", left + 4, freeSlotsY + 228, COLOR_MUTED);
                this.addLabel(
                    "Saved dump chests: " + InventoryDumpController.getDumpPointCount(this.minecraft)
                        + " | " + InventoryDumpController.getStatus(),
                    left + 4, freeSlotsY + 254, COLOR_MUTED
                );

                this.addLabel("SAVED DUMP CHESTS", left + 4, freeSlotsY + 284, COLOR_ACCENT);
                this.addLabel("Select a chest to rename it. Highlighted chests receive an outline in the world.", left + 4, freeSlotsY + 302, COLOR_MUTED);
                List<InventoryDumpController.DumpPoint> dumpPoints = InventoryDumpController.getDumpPoints(this.minecraft);
                if (dumpPoints.isEmpty()) {
                    this.addLabel("No saved dump chests yet. Look at a chest and use Add looked-at chest above.", left + 4, freeSlotsY + 332, COLOR_MUTED);
                } else {
                    int nameButtonWidth = Math.max(56, this.contentWidth - 100);
                    this.dumpChestNameEdit = new EditBox(
                        this.font,
                        left,
                        freeSlotsY + 328,
                        nameButtonWidth,
                        22,
                        Component.literal("Selected dump chest name")
                    );
                    this.dumpChestNameEdit.setMaxLength(40);
                    this.dumpChestNameEdit.setValue(InventoryDumpController.getSelectedDumpPointName(this.minecraft));
                    this.addRenderableWidget(this.dumpChestNameEdit);
                    this.addRenderableWidget(Button.builder(Component.literal("Save name"), button -> {
                        if (this.dumpChestNameEdit != null) {
                            InventoryDumpController.renameSelectedDumpPoint(this.minecraft, this.dumpChestNameEdit.getValue());
                        }
                        this.rebuildWidgets();
                    }).bounds(left + nameButtonWidth + 6, freeSlotsY + 328, 88, 22).build());

                    int listY = freeSlotsY + 358;
                    int rowWidth = this.contentWidth - 20;
                    int deleteWidth = Math.min(54, Math.max(40, rowWidth / 4));
                    int highlightWidth = Math.min(78, Math.max(60, rowWidth / 3));
                    int selectWidth = Math.max(40, rowWidth - deleteWidth - highlightWidth - 12);
                    for (InventoryDumpController.DumpPoint dumpPoint : dumpPoints) {
                        BlockPos chestPosition = dumpPoint.position();
                        boolean selected = chestPosition.equals(InventoryDumpController.getSelectedDumpPoint(this.minecraft));
                        String prefix = selected ? "» " : "  ";
                        String chestLabel = prefix + dumpPoint.name();
                        this.addRenderableWidget(Button.builder(Component.literal(chestLabel), button -> {
                            InventoryDumpController.selectDumpPoint(this.minecraft, chestPosition);
                            this.rebuildWidgets();
                        }).bounds(left, listY, selectWidth, 22).build());
                        this.addRenderableWidget(Button.builder(
                            Component.literal(dumpPoint.highlighted() ? "Highlight ON" : "Highlight OFF"),
                            button -> {
                                InventoryDumpController.setDumpPointHighlighted(
                                    this.minecraft,
                                    chestPosition,
                                    !dumpPoint.highlighted()
                                );
                                this.rebuildWidgets();
                            }
                        ).bounds(left + selectWidth + 4, listY, highlightWidth, 22).build());
                        this.addRenderableWidget(Button.builder(Component.literal("Delete"), button -> {
                            InventoryDumpController.removeDumpPoint(this.minecraft, chestPosition);
                            this.rebuildWidgets();
                        }).bounds(left + selectWidth + highlightWidth + 8, listY, deleteWidth, 22).build());
                        listY += 28;
                    }
                }
            }
            case BUILDER -> {
                this.addLabel("SCHEMATIC LIBRARY", left + 4, row, COLOR_ACCENT);
                this.schematicPathEdit = new EditBox(this.font, left, row + 20, this.contentWidth - 20, 22, Component.literal("Schematic path"));
                this.schematicPathEdit.setMaxLength(512);
                this.schematicPathEdit.setValue(ClientConfig.builderSchematicPath);
                this.schematicPathEdit.setResponder(value -> ClientConfig.builderSchematicPath = value);
                this.addRenderableWidget(this.schematicPathEdit);
                this.addLabel(".minecraft/schematics  |  Also accepts absolute file paths", left + 4, row + 48, COLOR_MUTED);
                this.addLabel("Supported here: .litematic (v7), .schem (Sponge v1/v2), .schematic", left + 4, row + 64, COLOR_MUTED);

                this.addRenderableWidget(Button.builder(Component.literal("Preview"), button -> {
                    ClientConfig.builderSchematicPath = this.schematicPathEdit.getValue().trim();
                    this.schematicPreview = BaritoneFeatureController.previewSchematic(this.minecraft, ClientConfig.builderSchematicPath);
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left, row + 88, 104, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Gather"), button -> {
                    ClientConfig.builderSchematicPath = this.schematicPathEdit.getValue().trim();
                    BaritoneFeatureController.startGatheringMissingMaterials(this.minecraft, ClientConfig.builderSchematicPath);
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left + 112, row + 88, 80, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Build"), button -> {
                    ClientConfig.builderSchematicPath = this.schematicPathEdit.getValue().trim();
                    BaritoneFeatureController.startBuilding(this.minecraft, ClientConfig.builderSchematicPath);
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left + 200, row + 88, 80, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Stop"), button -> {
                    BaritoneFeatureController.stop();
                    AutonomousGatheringController.stop();
                    this.rebuildWidgets();
                }).bounds(left + 288, row + 88, 64, 22).build());

                this.addRenderableWidget(Button.builder(
                    Component.literal("Auto-eat during gathering: " + (ClientConfig.builderAutoEatEnabled ? "ON" : "OFF")),
                    button -> {
                        ClientConfig.builderAutoEatEnabled = !ClientConfig.builderAutoEatEnabled;
                        ClientConfig.save();
                        this.rebuildWidgets();
                    }
                ).bounds(left + 4, row + 116, 184, 22).build());
                this.addRenderableWidget(Button.builder(
                    Component.literal("Auto-craft planned recipes: " + (ClientConfig.builderAutoCraftEnabled ? "ON" : "OFF")),
                    button -> {
                        ClientConfig.builderAutoCraftEnabled = !ClientConfig.builderAutoCraftEnabled;
                        ClientConfig.save();
                        this.rebuildWidgets();
                    }
                ).bounds(left + 200, row + 116, 152, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Origin: " + BaritoneFeatureController.getBuilderOriginLabel(this.minecraft)), button -> {
                    BaritoneFeatureController.setBuilderOrigin(this.minecraft);
                    this.rebuildWidgets();
                }).bounds(left + 4, row + 142, 184, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Rotation: " + ClientConfig.builderRotation.replace("_", " ")), button -> {
                    BaritoneFeatureController.cycleBuilderRotation();
                    this.rebuildWidgets();
                }).bounds(left + 200, row + 142, 152, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Resume paused Builder"), button -> {
                    BaritoneFeatureController.resumeBuilding();
                    this.rebuildWidgets();
                }).bounds(left + 200, row + 170, 152, 22).build());
                this.addLabel("Gather mines missing materials with a matching block form.", left + 4, row + 198, COLOR_MUTED);
                this.addLabel("3x3 recipes need a crafting table open; 2x2 recipes use your inventory.", left + 4, row + 216, COLOR_MUTED);
                this.addLabel("Status: " + BaritoneFeatureController.getStatus(), left + 4, row + 236, COLOR_TEXT);
                if (this.schematicPreview != null) {
                    BaritoneFeatureController.SchematicPreview preview = this.schematicPreview;
                    this.addLabel(
                        preview.valid()
                            ? "Preview: " + preview.width() + " x " + preview.height() + " x " + preview.length() + "  |  " + preview.totalBlocks() + " blocks"
                            : preview.message(),
                        left + 4, row + 256, preview.valid() ? COLOR_ACCENT : 0xFFFF7777
                    );
                    if (preview.valid()) {
                        List<BaritoneFeatureController.MaterialRequirement> materials = preview.materials();
                        this.addLabel("MATERIALS  (top shortages)", left + 4, row + 276, COLOR_ACCENT);
                        for (int index = 0; index < Math.min(3, materials.size()); index++) {
                            BaritoneFeatureController.MaterialRequirement material = materials.get(index);
                            String detail = material.name() + "  " + material.available() + "/" + material.required()
                                + (material.missing() > 0 ? "  missing " + material.missing() : "  ready");
                            this.addLabel(detail, left + 4, row + 294 + index * 17, material.missing() > 0 ? 0xFFFFC078 : COLOR_TEXT);
                        }
                        if (materials.isEmpty()) {
                            this.addLabel("This schematic contains no placeable blocks.", left + 4, row + 294, COLOR_MUTED);
                        }
                    }
                }

                this.addLabel("FILES IN SCHEMATICS FOLDER", left + 4, row + 348, COLOR_ACCENT);
                List<java.nio.file.Path> schematics = BaritoneFeatureController.getAvailableSchematics(this.minecraft);
                int pageSize = 4;
                int pageCount = Math.max(1, (schematics.size() + pageSize - 1) / pageSize);
                this.schematicPage = Math.max(0, Math.min(this.schematicPage, pageCount - 1));
                int firstIndex = this.schematicPage * pageSize;
                for (int index = firstIndex; index < Math.min(firstIndex + pageSize, schematics.size()); index++) {
                    java.nio.file.Path file = schematics.get(index);
                    String fileName = file.getFileName().toString();
                    this.addRenderableWidget(Button.builder(Component.literal(fileName), button -> {
                        ClientConfig.builderSchematicPath = fileName;
                        this.schematicPreview = BaritoneFeatureController.previewSchematic(this.minecraft, fileName);
                        ClientConfig.save();
                        this.rebuildWidgets();
                    }).bounds(left, row + 368 + (index - firstIndex) * 20, this.contentWidth - 20, 18).build());
                }
                if (schematics.isEmpty()) {
                    this.addLabel("No supported files found. Drop a schematic into this folder.", left + 4, row + 370, COLOR_MUTED);
                }
                this.addRenderableWidget(Button.builder(Component.literal("<"), button -> {
                    this.schematicPage = Math.max(0, this.schematicPage - 1);
                    this.rebuildWidgets();
                }).bounds(left, row + 450, 28, 18).build());
                this.addLabel("Page " + (this.schematicPage + 1) + "/" + pageCount + "  |  " + schematics.size() + " files", left + 36, row + 455, COLOR_MUTED);
                this.addRenderableWidget(Button.builder(Component.literal(">"), button -> {
                    this.schematicPage = Math.min(pageCount - 1, this.schematicPage + 1);
                    this.rebuildWidgets();
                }).bounds(left + 116, row + 450, 28, 18).build());
                this.addRenderableWidget(Button.builder(Component.literal("Refresh"), button -> {
                    this.schematicPreview = null;
                    this.rebuildWidgets();
                }).bounds(left + this.contentWidth - 112, row + 450, 92, 18).build());
            }
            case FORESTRY -> {
                this.addLabel("FORESTRY TARGET", left + 4, row + 0, COLOR_ACCENT);
                this.forestrySelectorEdit = new EditBox(this.font, left, row + 20, this.contentWidth - 156, 22, Component.literal("Forestry selector"));
                this.forestrySelectorEdit.setMaxLength(128);
                this.forestrySelectorEdit.setValue(ClientConfig.forestrySelector);
                this.forestrySelectorEdit.setResponder(value -> ClientConfig.forestrySelector = value);
                this.addRenderableWidget(this.forestrySelectorEdit);
                this.addAdjuster("Additional log drops (0 = unlimited)", Integer.toString(ClientConfig.forestryQuantity),
                    () -> ClientConfig.forestryQuantity = clamp(ClientConfig.forestryQuantity - 16, 0, 100000),
                    () -> ClientConfig.forestryQuantity = clamp(ClientConfig.forestryQuantity + 16, 0, 100000), row + 54);
                this.addRenderableWidget(Button.builder(Component.literal("Start forestry"), button -> {
                    this.saveGatheringSelectors();
                    AutonomousGatheringController.startForestry(this.minecraft);
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left, row + 84, 124, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Stop gathering"), button -> {
                    AutonomousGatheringController.stop();
                    this.rebuildWidgets();
                }).bounds(left + 136, row + 84, 124, 22).build());
                this.addAdjuster(
                    "Forest search radius",
                    String.format(Locale.ROOT, "%,d blocks (%.1f miles)", ClientConfig.forestryExploreRadius,
                        ClientConfig.forestryExploreRadius / 1609.344D),
                    () -> ClientConfig.forestryExploreRadius = Math.max(1024, ClientConfig.forestryExploreRadius - 1024),
                    () -> ClientConfig.forestryExploreRadius = Math.min(65536, ClientConfig.forestryExploreRadius + 1024),
                    row + 118
                );
                this.addLabel("Searches nearby loaded chunks, then explores new terrain until this radius is reached.", left + 4, row + 154, COLOR_MUTED);
                this.addLabel("Harvests one connected tree at a time and uses an axe when one is available.", left + 4, row + 172, COLOR_MUTED);
                this.addLabel("Replants a matching sapling when the original base is safe and inventory permits.", left + 4, row + 190, COLOR_MUTED);

                this.addLabel("Status: " + AutonomousGatheringController.getStatus(), left + 4, row + 202, COLOR_TEXT);
                this.addToggle(
                    "Drop configured junk blocks when inventory is full",
                    ClientConfig.forestryAutoDropJunkEnabled,
                    () -> ClientConfig.forestryAutoDropJunkEnabled = !ClientConfig.forestryAutoDropJunkEnabled,
                    row + 226
                );
                this.forestryTrashItemsEdit = new EditBox(this.font, left, row + 254, this.contentWidth - 124, 22, Component.literal("Exact block item IDs"));
                this.forestryTrashItemsEdit.setMaxLength(1024);
                this.forestryTrashItemsEdit.setValue(ClientConfig.forestryTrashItemIds);
                this.forestryTrashItemsEdit.setResponder(value -> ClientConfig.forestryTrashItemIds = value);
                this.addRenderableWidget(this.forestryTrashItemsEdit);
                this.addRenderableWidget(Button.builder(Component.literal("Defaults"), button -> {
                    ClientConfig.forestryTrashItemIds = ClientConfig.DEFAULT_GATHERING_TRASH_ITEM_IDS;
                    this.rebuildWidgets();
                }).bounds(left + this.contentWidth - 114, row + 254, 94, 22).build());
                this.addLabel("Only configured block items are dropped. Logs, saplings, tools, food and raw mats stay protected.",
                    left + 4, row + 282, COLOR_MUTED);
            }
            case EXCAVATION -> {
                this.addLabel("BOUNDED AREA CLEARING", left + 4, row, COLOR_ACCENT);
                this.addLabel("Corner A  " + BaritoneFeatureController.getExcavationCornerLabel(true), left + 4, row + 24, COLOR_TEXT);
                this.addLabel("Corner B  " + BaritoneFeatureController.getExcavationCornerLabel(false), left + 4, row + 42, COLOR_TEXT);

                this.addLabel("ENTER CORNER COORDINATES (X, Y, Z)", left + 4, row + 62, COLOR_ACCENT);
                this.excavationCornerAEdit = new EditBox(this.font, left, row + 80, this.contentWidth - 104, 22, Component.literal("A: X, Y, Z"));
                this.excavationCornerAEdit.setMaxLength(48);
                this.excavationCornerAEdit.setValue(BaritoneFeatureController.getExcavationCornerCoordinates(true));
                this.addRenderableWidget(this.excavationCornerAEdit);
                this.addRenderableWidget(Button.builder(Component.literal("Set A"), button -> {
                    BaritoneFeatureController.setExcavationCornerCoordinates(this.minecraft, true, this.excavationCornerAEdit.getValue());
                    this.rebuildWidgets();
                }).bounds(left + this.contentWidth - 92, row + 80, 72, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Set A here"), button -> {
                    BaritoneFeatureController.setExcavationCorner(this.minecraft, true);
                    this.rebuildWidgets();
                }).bounds(left, row + 108, 116, 22).build());

                this.excavationCornerBEdit = new EditBox(this.font, left, row + 138, this.contentWidth - 104, 22, Component.literal("B: X, Y, Z"));
                this.excavationCornerBEdit.setMaxLength(48);
                this.excavationCornerBEdit.setValue(BaritoneFeatureController.getExcavationCornerCoordinates(false));
                this.addRenderableWidget(this.excavationCornerBEdit);
                this.addRenderableWidget(Button.builder(Component.literal("Set B"), button -> {
                    BaritoneFeatureController.setExcavationCornerCoordinates(this.minecraft, false, this.excavationCornerBEdit.getValue());
                    this.rebuildWidgets();
                }).bounds(left + this.contentWidth - 92, row + 138, 72, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Set B here"), button -> {
                    BaritoneFeatureController.setExcavationCorner(this.minecraft, false);
                    this.rebuildWidgets();
                }).bounds(left, row + 166, 116, 22).build());

                this.addRenderableWidget(Button.builder(Component.literal("Filter: " + BaritoneFeatureController.getExcavationFilterLabel()), button -> {
                    BaritoneFeatureController.cycleExcavationFilter();
                    this.rebuildWidgets();
                }).bounds(left, row + 196, 180, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Preview region"), button -> this.rebuildWidgets())
                    .bounds(left + 192, row + 196, 132, 22).build());
                BaritoneFeatureController.ExcavationPreview preview = BaritoneFeatureController.getExcavationPreview(this.minecraft);
                this.addLabel(preview.message(), left + 4, row + 228, preview.valid() ? COLOR_ACCENT : 0xFFFF7777);
                if (preview.valid()) {
                    this.addLabel("Size  " + preview.width() + " x " + preview.height() + " x " + preview.length()
                        + "  |  " + preview.blockCount() + " blocks", left + 4, row + 246, COLOR_TEXT);
                }
                this.addRenderableWidget(Button.builder(Component.literal("Start excavation"), button -> {
                    BaritoneFeatureController.startExcavation(this.minecraft);
                    this.rebuildWidgets();
                }).bounds(left, row + 272, 132, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Stop mining"), button -> {
                    BaritoneFeatureController.stop();
                    this.rebuildWidgets();
                }).bounds(left + 144, row + 272, 132, 22).build());
                this.addLabel("Status  " + BaritoneFeatureController.getStatus(), left + 4, row + 302, COLOR_TEXT);
                this.addLabel("Only loaded, safe terrain is accepted. Fluids, block entities, falling blocks, explosives, hazards, and your current support block are rejected.", left + 4, row + 322, COLOR_MUTED);
            }
            case EXPLORATION -> {
                this.addLabel("WORLD EXPLORATION", left + 4, row, COLOR_ACCENT);
                this.addLabel("Soft horizontal radius: " + ClientConfig.explorationRadius + " blocks", left + 4, row + 24, COLOR_TEXT);
                this.addRenderableWidget(Button.builder(Component.literal("-"), button -> {
                    BaritoneFeatureController.adjustExplorationRadius(-64);
                    this.rebuildWidgets();
                }).bounds(left, row + 44, 42, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("+"), button -> {
                    BaritoneFeatureController.adjustExplorationRadius(64);
                    this.rebuildWidgets();
                }).bounds(left + 50, row + 44, 42, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Start exploring"), button -> {
                    BaritoneFeatureController.startExploring(this.minecraft);
                    this.rebuildWidgets();
                }).bounds(left, row + 82, 132, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Stop Baritone"), button -> {
                    BaritoneFeatureController.stop();
                    AutonomousGatheringController.stop();
                    this.rebuildWidgets();
                }).bounds(left + 144, row + 82, 132, 22).build());
                this.addLabel("Status: " + BaritoneFeatureController.getStatus(), left + 4, row + 124, COLOR_TEXT);
                this.addLabel("Exploration is client-driven. Server rules and anti-cheat may limit movement.", left + 4, row + 154, COLOR_MUTED);
                this.addRenderableWidget(Button.builder(Component.literal("Follow players"), button -> {
                    BaritoneFeatureController.startFollowingPlayers(this.minecraft);
                    this.rebuildWidgets();
                }).bounds(left, row + 190, 132, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Pick up items"), button -> {
                    BaritoneFeatureController.startCollectingItems(this.minecraft);
                    this.rebuildWidgets();
                }).bounds(left + 144, row + 190, 132, 22).build());
            }
            case BARITONE -> {
                this.addLabel("BARITONE COMMAND DECK", left + 4, row, COLOR_ACCENT);
                this.addLabel("Full access to the commands provided by the bundled Baritone build.", left + 4, row + 18, COLOR_MUTED);
                this.baritoneCommandEdit = new EditBox(
                    this.font,
                    left,
                    row + 42,
                    this.contentWidth - 20,
                    24,
                    Component.literal("Baritone command")
                );
                this.baritoneCommandEdit.setMaxLength(256);
                this.baritoneCommandEdit.setValue(this.baritoneCommandDraft);
                this.baritoneCommandEdit.setResponder(value -> this.baritoneCommandDraft = value);
                this.addRenderableWidget(this.baritoneCommandEdit);
                this.addRenderableWidget(Button.builder(Component.literal("Run / review"), button -> {
                    this.saveBaritoneCommandDraft();
                    BaritoneCommandController.request(this.minecraft, this.baritoneCommandDraft);
                    this.rebuildWidgets();
                }).bounds(left, row + 74, 132, 22).build());
                if (BaritoneCommandController.hasPendingCommand()) {
                    this.addRenderableWidget(Button.builder(Component.literal("Confirm action"), button -> {
                        BaritoneCommandController.confirm(this.minecraft);
                        this.rebuildWidgets();
                    }).bounds(left + 140, row + 74, 132, 22).build());
                    this.addRenderableWidget(Button.builder(Component.literal("Discard"), button -> {
                        BaritoneCommandController.discardPending();
                        this.rebuildWidgets();
                    }).bounds(left + 280, row + 74, 88, 22).build());
                    this.addLabel("Pending: " + BaritoneCommandController.getPendingCommand(), left + 4, row + 108, 0xFFFFC078);
                }
                this.addRenderableWidget(Button.builder(Component.literal("Help / command list"), button -> {
                    BaritoneCommandController.request(this.minecraft, "help");
                    this.rebuildWidgets();
                }).bounds(left, row + 142, 132, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Come here"), button -> {
                    this.baritoneCommandDraft = "come";
                    BaritoneCommandController.request(this.minecraft, this.baritoneCommandDraft);
                    this.rebuildWidgets();
                }).bounds(left + 140, row + 142, 104, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Explore"), button -> {
                    this.baritoneCommandDraft = "explore";
                    BaritoneCommandController.request(this.minecraft, this.baritoneCommandDraft);
                    this.rebuildWidgets();
                }).bounds(left + 252, row + 142, 104, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Cancel Baritone"), button -> {
                    BaritoneCommandController.request(this.minecraft, "cancel");
                    this.rebuildWidgets();
                }).bounds(left, row + 174, 132, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Emergency stop"), button -> {
                    BaritoneCommandController.emergencyStop();
                    this.rebuildWidgets();
                }).bounds(left + 140, row + 174, 132, 22).build());
                this.addLabel("Use 'help' for the complete command list and each command's syntax.", left + 4, row + 266, COLOR_MUTED);
                this.addLabel("Commands that move, mine, farm, or build require a second confirmation.", left + 4, row + 296, COLOR_MUTED);
                this.addLabel("Unsafe global setting changes and multi-command input are blocked.", left + 4, row + 314, COLOR_MUTED);
                this.addLabel("Pause key still triggers PotatoCraft Emergency Stop.", left + 4, row + 344, COLOR_MUTED);
            }
            case WAYPOINTS -> {
                this.addLabel("SAVE CURRENT LOCATION", left + 4, row, COLOR_ACCENT);
                this.waypointNameEdit = new EditBox(this.font, left, row + 22, this.contentWidth - 20, 22, Component.literal("Waypoint name"));
                this.waypointNameEdit.setMaxLength(64);
                this.waypointNameEdit.setValue(ClientConfig.waypointName);
                this.waypointNameEdit.setResponder(value -> ClientConfig.waypointName = value);
                this.addRenderableWidget(this.waypointNameEdit);
                this.addRenderableWidget(Button.builder(Component.literal("Save waypoint"), button -> {
                    ClientConfig.waypointName = this.waypointNameEdit.getValue().trim();
                    BaritoneFeatureController.saveCurrentWaypoint(this.minecraft, ClientConfig.waypointName);
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left, row + 52, 132, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Delete waypoint"), button -> {
                    ClientConfig.waypointTarget = this.waypointTargetEdit.getValue().trim();
                    BaritoneFeatureController.deleteWaypoint(ClientConfig.waypointTarget);
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left + 144, row + 52, 144, 22).build());
                this.addLabel("TRAVEL TO WAYPOINT", left + 4, row + 92, COLOR_ACCENT);
                this.waypointTargetEdit = new EditBox(this.font, left, row + 114, this.contentWidth - 20, 22, Component.literal("Waypoint name or X, Y, Z"));
                this.waypointTargetEdit.setMaxLength(128);
                this.waypointTargetEdit.setValue(ClientConfig.waypointTarget);
                this.waypointTargetEdit.setResponder(value -> ClientConfig.waypointTarget = value);
                this.addRenderableWidget(this.waypointTargetEdit);
                this.addRenderableWidget(Button.builder(Component.literal("Travel"), button -> {
                    ClientConfig.waypointTarget = this.waypointTargetEdit.getValue().trim();
                    BaritoneFeatureController.travelToWaypoint(ClientConfig.waypointTarget);
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left, row + 144, 132, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Add target to route"), button -> {
                    ClientConfig.waypointTarget = this.waypointTargetEdit.getValue().trim();
                    BaritoneFeatureController.addWaypointToRoute(ClientConfig.waypointTarget);
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left + 144, row + 144, 160, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Run route"), button -> {
                    BaritoneFeatureController.startWaypointRoute();
                    this.rebuildWidgets();
                }).bounds(left, row + 174, 112, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Clear route"), button -> {
                    BaritoneFeatureController.clearWaypointRoute();
                    this.rebuildWidgets();
                }).bounds(left + 124, row + 174, 112, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Return Home"), button -> {
                    BaritoneFeatureController.travelToWaypoint("Home");
                    this.rebuildWidgets();
                }).bounds(left + 248, row + 174, 104, 22).build());
                this.addLabel("ROUTE: " + BaritoneFeatureController.getWaypointRouteLabel(), left + 4, row + 202, COLOR_MUTED);
                this.addRenderableWidget(Button.builder(
                    Component.literal("Auto-mount nearby tamed horse: " + (ClientConfig.waypointUseHorseEnabled ? "ON" : "OFF")),
                    button -> {
                        ClientConfig.waypointUseHorseEnabled = !ClientConfig.waypointUseHorseEnabled;
                        ClientConfig.save();
                        this.rebuildWidgets();
                    }
                ).bounds(left, row + 226, Math.min(300, this.contentWidth - 20), 20).build());
                this.addLabel("Coordinate targets accept X, Y, Z and are saved as world waypoints.", left + 4, row + 252, COLOR_MUTED);
                this.addLabel("Horse travel steers across open ground and pauses safely at gaps or tall obstacles.", left + 4, row + 266, COLOR_MUTED);
                this.addRenderableWidget(Button.builder(
                    Component.literal("Delete Death waypoints (" + BaritoneFeatureController.getDeathWaypointCount() + ")"),
                    button -> {
                        BaritoneFeatureController.deleteDeathWaypoints();
                        this.rebuildWidgets();
                    }
                ).bounds(left, row + 280, Math.min(210, this.contentWidth - 20), 20).build());
                this.addLabel("SAVED WAYPOINTS  |  Select Go or Del", left + 4, row + 304, COLOR_ACCENT);
                int waypointRow = row + 326;
                List<IWaypoint> waypoints = BaritoneFeatureController.getWaypoints();
                for (IWaypoint waypoint : waypoints) {
                    String waypointName = waypoint.getName();
                    BlockPos waypointPosition = waypoint.getLocation();
                    this.addLabel(waypointName + "  " + waypointPosition.getX() + " " + waypointPosition.getY() + " " + waypointPosition.getZ(),
                        left + 4, waypointRow + 4, COLOR_TEXT);
                    int actionX = left + Math.max(64, this.contentWidth - 104);
                    this.addRenderableWidget(Button.builder(Component.literal("Go"), button -> {
                        ClientConfig.waypointTarget = waypointName;
                        BaritoneFeatureController.travelToWaypoint(waypointName);
                        ClientConfig.save();
                        this.rebuildWidgets();
                    }).bounds(actionX, waypointRow, 48, 20).build());
                    this.addRenderableWidget(Button.builder(Component.literal("Del"), button -> {
                        BaritoneFeatureController.deleteWaypoint(waypointName);
                        this.rebuildWidgets();
                    }).bounds(actionX + 52, waypointRow, 48, 20).build());
                    waypointRow += 22;
                }
                if (waypoints.isEmpty()) {
                    this.addLabel("No saved waypoints in this world yet.", left + 4, waypointRow, COLOR_MUTED);
                }
                int statusRow = Math.max(row + 446, waypointRow + 12);
                this.addLabel("Status: " + BaritoneFeatureController.getStatus(), left + 4, statusRow, COLOR_MUTED);
            }
            case FARMING -> {
                this.addToggle("Replant harvested crops", ClientConfig.farmReplantCrops, () -> ClientConfig.farmReplantCrops = !ClientConfig.farmReplantCrops, row);
                this.addToggle("Replant Nether Wart", ClientConfig.farmReplantNetherWart, () -> ClientConfig.farmReplantNetherWart = !ClientConfig.farmReplantNetherWart, row + 34);
                this.addToggle("Auto-refill planting items from inventory", ClientConfig.farmAutoRefillEnabled, () -> ClientConfig.farmAutoRefillEnabled = !ClientConfig.farmAutoRefillEnabled, row + 68);
                this.addToggle("Wait and rescan when no crop work is available", ClientConfig.farmWaitForGrowthEnabled, () -> ClientConfig.farmWaitForGrowthEnabled = !ClientConfig.farmWaitForGrowthEnabled, row + 102);
                this.addToggle("Use bone meal automatically", ClientConfig.farmUseBoneMealEnabled, () -> ClientConfig.farmUseBoneMealEnabled = !ClientConfig.farmUseBoneMealEnabled, row + 136);
                this.addToggle("Plant cocoa on exposed jungle logs", ClientConfig.farmUseCocoaBeansEnabled, () -> ClientConfig.farmUseCocoaBeansEnabled = !ClientConfig.farmUseCocoaBeansEnabled, row + 170);
                this.addAdjuster(
                    "Farm search radius",
                    ClientConfig.farmRange + " blocks",
                    () -> ClientConfig.farmRange = clamp(ClientConfig.farmRange - 8, 8, 256),
                    () -> ClientConfig.farmRange = clamp(ClientConfig.farmRange + 8, 8, 256),
                    row + 212
                );
                this.addLabel("Harvests mature supported vanilla crops and collects their drops.", left + 4, row + 256, COLOR_MUTED);
                this.addLabel("Replanting needs the matching seed or planting item.", left + 4, row + 274, COLOR_MUTED);
                this.addLabel("Auto-refill moves planting items from inventory to hotbar.", left + 4, row + 292, COLOR_MUTED);
                this.addLabel("ClientHarvest: " + ClientHarvestCompatibility.getStatus() + ". Manual right-click harvest is separate; Baritone handles PotatoCraft Farm mode.", left + 4, row + 310, COLOR_MUTED);
                this.addLabel("DROPPED ITEM PICKUP FILTER", left + 4, row + 330, COLOR_ACCENT);
                this.farmPickupFilterEdit = new EditBox(this.font, left, row + 348, this.contentWidth - 20, 22, Component.literal("DEFAULT or item IDs"));
                this.farmPickupFilterEdit.setMaxLength(512);
                this.farmPickupFilterEdit.setValue(ClientConfig.farmPickupFilter);
                this.farmPickupFilterEdit.setResponder(value -> ClientConfig.farmPickupFilter = value.trim());
                this.addRenderableWidget(this.farmPickupFilterEdit);
                this.addLabel("DEFAULT = vanilla crop drops | * = all items | comma-separated item IDs", left + 4, row + 372, COLOR_MUTED);
                this.addRenderableWidget(Button.builder(Component.literal("Start crop farming"), button -> {
                    this.saveFarmPickupFilter();
                    AutonomousGatheringController.startCropFarming(this.minecraft);
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left, row + 394, 140, 22).build());
                this.addRenderableWidget(Button.builder(Component.literal("Stop gathering"), button -> {
                    AutonomousGatheringController.stop();
                    this.rebuildWidgets();
                }).bounds(left + 152, row + 394, 124, 22).build());
                this.addLabel("Status: " + AutonomousGatheringController.getStatus(), left + 4, row + 428, COLOR_TEXT);
                this.addLabel("GENERAL ITEM PICKUP FILTER", left + 4, row + 458, COLOR_ACCENT);
                this.itemPickupFilterEdit = new EditBox(this.font, left, row + 476, this.contentWidth - 20, 22, Component.literal("* or item IDs"));
                this.itemPickupFilterEdit.setMaxLength(512);
                this.itemPickupFilterEdit.setValue(ClientConfig.itemPickupFilter);
                this.itemPickupFilterEdit.setResponder(value -> ClientConfig.itemPickupFilter = value.trim());
                this.addRenderableWidget(this.itemPickupFilterEdit);
                this.addLabel("* = all items | minecraft:torch,minecraft:iron_ingot | minecraft:*", left + 4, row + 500, COLOR_MUTED);
                this.addRenderableWidget(Button.builder(Component.literal("Start filtered item pickup"), button -> {
                    this.saveItemPickupFilter();
                    BaritoneFeatureController.startCollectingItems(this.minecraft);
                    ClientConfig.save();
                    this.rebuildWidgets();
                }).bounds(left, row + 524, 180, 22).build());
                this.addLabel("Status: " + BaritoneFeatureController.getStatus(), left + 4, row + 552, COLOR_TEXT);
            }
            case SURVIVAL -> {
                this.addToggle(
                    "Automatic eating",
                    ClientConfig.survivalAutoEatEnabled,
                    () -> ClientConfig.survivalAutoEatEnabled = !ClientConfig.survivalAutoEatEnabled,
                    row
                );
                this.addToggle(
                    "Return Home below 25% health",
                    ClientConfig.survivalAutoReturnHomeEnabled,
                    () -> ClientConfig.survivalAutoReturnHomeEnabled = !ClientConfig.survivalAutoReturnHomeEnabled,
                    row + 34
                );
                this.addToggle(
                    "Use server Home command for returns and dump trips",
                    ClientConfig.serverHomeCommandEnabled,
                    () -> ClientConfig.serverHomeCommandEnabled = !ClientConfig.serverHomeCommandEnabled,
                    row + 68
                );
                this.addLabel("SERVER HOME COMMAND", left + 4, row + 102, COLOR_ACCENT);
                this.serverHomeCommandEdit = new EditBox(
                    this.font,
                    left,
                    row + 122,
                    this.contentWidth - 20,
                    22,
                    Component.literal("/home home")
                );
                this.serverHomeCommandEdit.setMaxLength(128);
                this.serverHomeCommandEdit.setValue(ClientConfig.serverHomeCommand);
                this.serverHomeCommandEdit.setResponder(value -> ClientConfig.serverHomeCommand = value);
                this.addRenderableWidget(this.serverHomeCommandEdit);
                this.addLabel("Example: /home home or /home base. Used before critical returns and dump-chest trips.", left + 4, row + 150, COLOR_MUTED);
                this.addLabel("Leave the command toggle OFF in single-player; waypoint/path routing remains available.", left + 4, row + 170, COLOR_MUTED);
                this.addToggle(
                    "Fall-damage clutch protection",
                    ClientConfig.autoClutchEnabled,
                    () -> ClientConfig.autoClutchEnabled = !ClientConfig.autoClutchEnabled,
                    row + 198
                );
                this.addToggle(
                    "AutoTame",
                    ClientConfig.autoTameEnabled,
                    () -> ClientConfig.autoTameEnabled = !ClientConfig.autoTameEnabled,
                    row + 232
                );
                this.addToggle(
                    "Auto Totem at low health or during nearby threats",
                    ClientConfig.autoTotemEnabled,
                    () -> ClientConfig.autoTotemEnabled = !ClientConfig.autoTotemEnabled,
                    row + 266
                );
                this.addLabel("When injured, eating targets full hunger to restore natural regeneration.", left + 4, row + 302, COLOR_TEXT);
                this.addLabel("Critical return sends the configured command first, then falls back to the saved Home waypoint if no teleport occurs.", left + 4, row + 322, COLOR_TEXT);
                this.addLabel("Status: " + SurvivalController.getStatus(), left + 4, row + 350, COLOR_TEXT);
                this.addLabel("When enabled, fall protection clutches only when a landing would cause damage.", left + 4, row + 386, COLOR_TEXT);
                this.addLabel("AutoTame mounts nearby untamed horses, donkeys, mules, llamas and camels.", left + 4, row + 404, COLOR_TEXT);
                this.addLabel("Totem: " + AutoTotemController.getStatus(), left + 4, row + 424, COLOR_MUTED);
                this.addLabel("The previous offhand item is restored after danger clears.", left + 4, row + 442, COLOR_MUTED);
                this.addLabel("Clutch: " + AutoClutchController.getStatus(), left + 4, row + 462, COLOR_MUTED);
            }
            case THREATS -> {
                this.addToggle(
                    "Threat protection",
                    ClientConfig.threatHandlingEnabled,
                    () -> ClientConfig.threatHandlingEnabled = !ClientConfig.threatHandlingEnabled,
                    row
                );
                this.addToggle(
                    "Avoid mobs while pathing",
                    ClientConfig.threatAvoidanceEnabled,
                    () -> ClientConfig.threatAvoidanceEnabled = !ClientConfig.threatAvoidanceEnabled,
                    row + 34
                );
                this.addToggle(
                    "Proactive melee defense (including while idle)",
                    ClientConfig.threatAutoDefenseEnabled,
                    () -> ClientConfig.threatAutoDefenseEnabled = !ClientConfig.threatAutoDefenseEnabled,
                    row + 68
                );
                this.addToggle(
                    "AFK protection",
                    ClientConfig.threatAfkProtectionEnabled,
                    () -> ClientConfig.threatAfkProtectionEnabled = !ClientConfig.threatAfkProtectionEnabled,
                    row + 102
                );
                this.addToggle(
                    "Emergency retreat from creepers and groups",
                    ClientConfig.threatEmergencyRetreatEnabled,
                    () -> ClientConfig.threatEmergencyRetreatEnabled = !ClientConfig.threatEmergencyRetreatEnabled,
                    row + 136
                );
                this.addAdjuster(
                    "Threat scan radius",
                    ClientConfig.threatDetectionRadius + " blocks",
                    () -> ClientConfig.threatDetectionRadius = clamp(ClientConfig.threatDetectionRadius - 2, 4, 32),
                    () -> ClientConfig.threatDetectionRadius = clamp(ClientConfig.threatDetectionRadius + 2, 4, 32),
                    row + 170
                );
                this.addLabel("STATUS  " + ThreatHandlingController.getStatus(), left + 4, row + 224, COLOR_TEXT);
                this.addLabel("TARGET  " + ThreatHandlingController.getCurrentThreatName(), left + 4, row + 244, COLOR_MUTED);
                this.addLabel("Combat takes movement control temporarily, then resumes the interrupted task.", left + 4, row + 276, COLOR_MUTED);
                this.addLabel("Hostiles are handled consistently across every automation route.", left + 4, row + 294, COLOR_MUTED);
                this.addLabel("Parkour and block breaking help escape mining holes.", left + 4, row + 312, COLOR_MUTED);
                this.addLabel("Proactive defense engages safe melee hostiles before they reach striking range.", left + 4, row + 332, COLOR_MUTED);
                this.addLabel("Creepers, ranged threats and bosses are excluded from AFK combat.", left + 4, row + 350, COLOR_MUTED);
                this.addToggle(
                    "Automatic respawn",
                    ClientConfig.autoRespawnEnabled,
                    () -> ClientConfig.autoRespawnEnabled = !ClientConfig.autoRespawnEnabled,
                    row + 374
                );
                this.addToggle(
                    "Use Death Stone to return",
                    ClientConfig.deathStoneRecoveryEnabled,
                    () -> ClientConfig.deathStoneRecoveryEnabled = !ClientConfig.deathStoneRecoveryEnabled,
                    row + 408
                );
                this.addToggle(
                    "Collect death drops when Keep Inventory is OFF",
                    ClientConfig.deathItemPickupEnabled,
                    () -> ClientConfig.deathItemPickupEnabled = !ClientConfig.deathItemPickupEnabled,
                    row + 442
                );
                this.addLabel("RECOVERY  " + DeathRecoveryController.getStatus(), left + 4, row + 472, COLOR_TEXT);
                this.addToggle(
                    "Auto-eat during automation",
                    ClientConfig.builderAutoEatEnabled,
                    () -> ClientConfig.builderAutoEatEnabled = !ClientConfig.builderAutoEatEnabled,
                    row + 500
                );
                this.addAdjuster(
                    "Start eating at hunger",
                    ClientConfig.autoEatStartHunger + " / 20",
                    () -> ClientConfig.autoEatStartHunger = clamp(ClientConfig.autoEatStartHunger - 1, 6, 17),
                    () -> ClientConfig.autoEatStartHunger = clamp(ClientConfig.autoEatStartHunger + 1, 6, 17),
                    row + 534
                );
                this.addLabel("Automation pauses safely while eating, then resumes its active task.", left + 4, row + 568, COLOR_MUTED);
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
                this.addLabel("Tool switching uses your preferred pickaxe tier when multiple tiers work.", left + 4, row + 184, COLOR_MUTED);
                this.addAdjuster(
                    "Preferred pickaxe",
                    AutoToolSwitcher.getPreferredPickaxeName(),
                    () -> AutoToolSwitcher.cyclePickaxePriority(-1),
                    () -> AutoToolSwitcher.cyclePickaxePriority(1),
                    row + 214
                );
            }
        }
    }

    private void saveFarmPickupFilter() {
        if (this.farmPickupFilterEdit != null) {
            String filter = this.farmPickupFilterEdit.getValue().trim();
            ClientConfig.farmPickupFilter = filter.isEmpty() ? "DEFAULT" : filter;
        }
    }

    private void saveItemPickupFilter() {
        if (this.itemPickupFilterEdit != null) {
            String filter = this.itemPickupFilterEdit.getValue().trim();
            ClientConfig.itemPickupFilter = filter.isEmpty() ? "*" : filter;
        }
    }

    private void saveInventoryRestockRules() {
        if (this.inventoryRestockRulesEdit != null) {
            ClientConfig.inventoryRestockRules = this.inventoryRestockRulesEdit.getValue().trim();
        }
        if (this.inventoryDumpChestFilterEdit != null) {
            this.inventoryDumpChestFilterDraft = this.inventoryDumpChestFilterEdit.getValue();
            InventoryDumpController.setLookedAtChestFilter(this.minecraft, this.inventoryDumpChestFilterDraft);
        }
    }

    private void saveBaritoneCommandDraft() {
        if (this.baritoneCommandEdit != null) {
            this.baritoneCommandDraft = this.baritoneCommandEdit.getValue().trim();
        }
    }

    private void saveGatheringSelectors() {
        if (this.miningSelectorEdit != null) {
            ClientConfig.miningSelector = this.miningSelectorEdit.getValue().trim();
        }
        if (this.schematicPathEdit != null) {
            ClientConfig.builderSchematicPath = this.schematicPathEdit.getValue().trim();
        }
        if (this.waypointNameEdit != null) {
            ClientConfig.waypointName = this.waypointNameEdit.getValue().trim();
        }
        if (this.waypointTargetEdit != null) {
            ClientConfig.waypointTarget = this.waypointTargetEdit.getValue().trim();
        }
        if (this.forestrySelectorEdit != null) {
            ClientConfig.forestrySelector = this.forestrySelectorEdit.getValue().trim();
        }
        if (this.miningTrashItemsEdit != null) {
            ClientConfig.miningTrashItemIds = this.miningTrashItemsEdit.getValue().trim();
        }
        if (this.forestryTrashItemsEdit != null) {
            ClientConfig.forestryTrashItemIds = this.forestryTrashItemsEdit.getValue().trim();
        }
        if (this.serverHomeCommandEdit != null) {
            ClientConfig.serverHomeCommand = this.serverHomeCommandEdit.getValue().trim();
        }
    }

    private void drawPreview(GuiGraphicsExtractor graphics, int x, int y, int width, int height, EditBox selector, boolean forestry) {
        graphics.fill(x, y, x + width, y + height, 0xFF101923);
        graphics.outline(x, y, width, height, 0xFF526477);
        if (selector == null) {
            return;
        }

        String selectorValue = selector.getValue();
        List<Block> matches;
        if (forestry) {
            if (!selectorValue.equals(this.cachedForestryPreviewSelector)) {
                this.cachedForestryPreviewSelector = selectorValue;
                this.cachedForestryPreviewMatches = AutonomousGatheringController.previewForestry(selectorValue);
            }
            matches = this.cachedForestryPreviewMatches;
        } else {
            String currentDimension = this.minecraft == null || this.minecraft.level == null
                ? ""
                : this.minecraft.level.dimension().toString();
            if (!selectorValue.equals(this.cachedMiningPreviewSelector)
                || !currentDimension.equals(this.cachedMiningPreviewDimension)) {
                this.cachedMiningPreviewSelector = selectorValue;
                this.cachedMiningPreviewDimension = currentDimension;
                this.cachedMiningPreviewMatches = AutonomousGatheringController.preview(selectorValue);
            }
            matches = this.cachedMiningPreviewMatches;
        }
        if (matches.isEmpty()) {
            graphics.centeredText(this.font, Component.literal("No match"), x + width / 2, y + 18, 0xFFFF7777);
            return;
        }

        int index = (int) ((System.currentTimeMillis() / 1200L) % matches.size());
        Block block = matches.get(index);
        ItemStack stack = new ItemStack(block.asItem());
        if (!stack.isEmpty()) {
            graphics.item(stack, x + 5, y + 5);
        }
        String name = block.getName().getString();
        if (this.font.width(name) > width - 8) {
            name = this.font.plainSubstrByWidth(name, width - 8);
        }
        graphics.text(this.font, name, x + 5, y + 30, COLOR_TEXT, true);
    }

    private void addToggle(String label, boolean enabled, Runnable action, int y) {
        int x = this.contentX + 10;
        int width = this.contentWidth - 20;
        this.settingCards.add(new ScreenRect(x, y - 2, width, 26));
        String visibleLabel = this.font.plainSubstrByWidth(label, Math.max(20, this.contentWidth - 98));
        this.labels.add(new ScreenLabel(x + 8, y + 7, visibleLabel, COLOR_TEXT));
        this.addRenderableWidget(
            Button.builder(Component.literal(enabled ? "ON" : "OFF"), button -> {
                action.run();
                this.saveMacroText();
                ClientConfig.save();
                this.rebuildWidgets();
            }).bounds(this.contentX + this.contentWidth - 70, y, 58, 22).build()
        );
    }

    private void addAdjuster(String label, String value, Runnable decrease, Runnable increase, int y) {
        int x = this.contentX + 10;
        this.settingCards.add(new ScreenRect(x, y - 2, this.contentWidth - 20, 26));
        this.labels.add(new ScreenLabel(x + 8, y + 7, label + ": " + value, COLOR_TEXT));
        this.addRenderableWidget(
            Button.builder(Component.literal("-"), button -> this.updateSetting(decrease))
                .bounds(this.contentX + this.contentWidth - 96, y, 34, 22)
                .build()
        );
        this.addRenderableWidget(
            Button.builder(Component.literal("+"), button -> this.updateSetting(increase))
                .bounds(this.contentX + this.contentWidth - 56, y, 34, 22)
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
        if (color != COLOR_MUTED) {
            this.labels.add(new ScreenLabel(x, y, value, color));
        }
    }

    private void resetCurrentTab() {
        switch (this.activeTab) {
            case GENERAL -> {
            }
            case SHOP -> {
                ClientConfig.shopPurchaseEnabled = false;
                ClientConfig.shopPurchaseCommand = "/shop";
                ClientConfig.shopPurchaseSlots = "23,11,13";
                ClientConfig.shopPurchaseExpectedNames = "Tools & Combat|Tools|Copper Pick";
                ClientConfig.shopPurchaseDurabilityPercent = 15;
            }
            case AUTOMATION -> {
                ClientConfig.leftClickIntervalMs = 120;
                ClientConfig.rightClickIntervalMs = 250;
                ClientConfig.leftClickHoldMode = false;
                ClientConfig.autoToolSwitchEnabled = true;
                ClientConfig.cobbleSellEnabled = false;
                ClientConfig.cobbleSellTriggerCount = 4096;
                ClientConfig.cobbleSellUnitPrice = 0.0D;
                ClientConfig.cobbleSellTriggerValue = 0.0D;
                ClientConfig.cobbleSellCommand = "/sellgui";
                ClientConfig.cobbleSellAfterAction = "CONTINUE";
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
            case MINING -> {
                ClientConfig.miningSelector = "#minecraft:ores";
                ClientConfig.miningQuantity = 64;
                ClientConfig.miningPrecisionMode = true;
                ClientConfig.miningAutoDropJunkEnabled = true;
                ClientConfig.miningTrashItemIds = ClientConfig.DEFAULT_GATHERING_TRASH_ITEM_IDS;
                ClientConfig.miningAutoLootChestsEnabled = true;
            }
            case FORESTRY -> {
                ClientConfig.forestrySelector = "*";
                ClientConfig.forestryQuantity = 0;
                ClientConfig.forestryExploreRadius = 8192;
                ClientConfig.forestryAutoDropJunkEnabled = true;
                ClientConfig.forestryTrashItemIds = ClientConfig.DEFAULT_GATHERING_TRASH_ITEM_IDS;
            }
            case EXCAVATION -> {
                ClientConfig.excavationFilter = "stone";
                BaritoneFeatureController.clearExcavationCorners();
            }
            case FARMING -> {
                ClientConfig.farmPickupFilter = "DEFAULT";
                ClientConfig.itemPickupFilter = "*";
                ClientConfig.farmRange = 32;
                ClientConfig.farmReplantCrops = true;
                ClientConfig.farmReplantNetherWart = false;
                ClientConfig.farmAutoRefillEnabled = true;
                ClientConfig.farmWaitForGrowthEnabled = true;
                ClientConfig.farmUseBoneMealEnabled = true;
                ClientConfig.farmUseCocoaBeansEnabled = false;
            }
            case BUILDER -> {
                ClientConfig.builderSchematicPath = "";
                ClientConfig.builderRotation = "NONE";
                ClientConfig.builderOriginSet = false;
                ClientConfig.builderOriginDimension = "";
                ClientConfig.builderAutoCraftEnabled = true;
                ClientConfig.builderAutoEatEnabled = true;
            }
            case EXPLORATION -> ClientConfig.explorationRadius = 256;
            case WAYPOINTS -> {
                ClientConfig.waypointName = "Home";
                ClientConfig.waypointTarget = "Home";
                ClientConfig.waypointRoute = "";
            }
            case BARITONE -> this.baritoneCommandDraft = "";
            case ZOOM -> {
                ClientConfig.zoomEnabled = true;
                ClientConfig.zoomMultiplier = 0.25f;
                ClientConfig.autoToolSwitchEnabled = true;
            }
            case THREATS -> {
                ClientConfig.threatHandlingEnabled = true;
                ClientConfig.threatAvoidanceEnabled = true;
                ClientConfig.threatAutoDefenseEnabled = true;
                ClientConfig.threatAfkProtectionEnabled = false;
                ClientConfig.threatEmergencyRetreatEnabled = true;
                ClientConfig.threatDetectionRadius = 12;
                ClientConfig.threatRetreatHealth = 12.0f;
                ClientConfig.autoRespawnEnabled = true;
                ClientConfig.deathStoneRecoveryEnabled = true;
                ClientConfig.deathItemPickupEnabled = true;
                ClientConfig.builderAutoEatEnabled = true;
                ClientConfig.autoEatStartHunger = 14;
            }
            case SURVIVAL -> {
                ClientConfig.survivalAutoEatEnabled = true;
                ClientConfig.survivalAutoReturnHomeEnabled = true;
                ClientConfig.serverHomeCommandEnabled = false;
                ClientConfig.serverHomeCommand = "/home home";
                ClientConfig.autoClutchEnabled = false;
                ClientConfig.autoTameEnabled = false;
                ClientConfig.autoTotemEnabled = true;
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
        int panelBottom = this.height - PANEL_BOTTOM_MARGIN;
        int contentTop = this.getContentViewportTop();
        int contentBottom = this.getContentViewportBottom();

        graphics.fill(0, 0, this.width, this.height, 0x70081018);
        graphics.fill(this.panelX, PANEL_TOP, this.panelX + this.panelWidth, panelBottom, 0xC8141E2A);
        graphics.fill(this.panelX, PANEL_TOP, this.panelX + this.panelWidth, PANEL_TOP + 4, COLOR_ACCENT);
        graphics.fill(this.panelX + 10, PANEL_TOP + 10, this.panelX + this.panelWidth - 10, PANEL_TOP + 54, 0xD81B2936);
        graphics.fill(this.panelX + 10, PANEL_TOP + 60, this.contentX - 8, contentBottom, 0xC8152330);
        graphics.fill(this.contentX - 2, contentTop, this.panelX + this.panelWidth - 10, contentBottom, 0xC8101923);
        for (int index = this.navigationWidgetStartIndex; index < this.navigationWidgetEndIndex && index < this.children().size(); index++) {
            if (this.children().get(index) instanceof AbstractWidget widget && widget.visible
                && widget.getMessage().getString().startsWith("»")) {
                graphics.fill(widget.getX() - 2, widget.getY() - 1,
                    widget.getX() + widget.getWidth() + 2, widget.getY() + widget.getHeight() + 1, 0xFF24483F);
                graphics.fill(widget.getX() - 2, widget.getY() - 1,
                    widget.getX() + 2, widget.getY() + widget.getHeight() + 1, COLOR_ACCENT);
            }
        }
        graphics.outline(this.panelX, PANEL_TOP, this.panelWidth, panelBottom - PANEL_TOP, 0xFF3B5062);
        graphics.horizontalLine(this.panelX + 14, this.panelX + this.panelWidth - 14, PANEL_TOP + 56, 0xFF34495B);
        graphics.horizontalLine(this.panelX + 14, this.panelX + this.panelWidth - 14, this.height - 42, 0xFF34495B);
        graphics.verticalLine(this.contentX - 10, PANEL_TOP + 60, contentBottom, 0xFF34495B);

        this.drawPotatoMascot(graphics, this.panelX + 20, PANEL_TOP + 18);
        graphics.fill(this.panelX + 72, PANEL_TOP + 17, this.panelX + 75, PANEL_TOP + 42, COLOR_ACCENT);

        graphics.enableScissor(this.contentX - 2, contentTop, this.panelX + this.panelWidth - 10, contentBottom);
        for (ScreenRect card : this.settingCards) {
            if (card.y() + card.height() >= contentTop && card.y() <= contentBottom) {
                graphics.fill(card.x(), card.y(), card.x() + card.width(), card.y() + card.height(), 0xC8192633);
                graphics.outline(card.x(), card.y(), card.width(), card.height(), 0xFF2C4050);
            }
        }
        for (int index = this.contentWidgetStartIndex; index < this.children().size(); index++) {
            if (this.children().get(index) instanceof AbstractWidget widget && widget.visible
                && widget.getX() >= this.contentX - 4 && widget.getY() >= contentTop
                && widget.getY() + widget.getHeight() <= contentBottom) {
                boolean insideSettingCard = false;
                for (ScreenRect card : this.settingCards) {
                    if (widget.getX() >= card.x() && widget.getY() >= card.y()
                        && widget.getX() + widget.getWidth() <= card.x() + card.width()
                        && widget.getY() + widget.getHeight() <= card.y() + card.height()) {
                        insideSettingCard = true;
                        break;
                    }
                }
                if (!insideSettingCard) {
                    graphics.fill(widget.getX() - 5, widget.getY() - 4,
                        widget.getX() + widget.getWidth() + 5, widget.getY() + widget.getHeight() + 4, 0xFF192633);
                    graphics.outline(widget.getX() - 5, widget.getY() - 4,
                        widget.getWidth() + 10, widget.getHeight() + 8, 0xFF2C4050);
                }
            }
        }
        if (this.activeTab == SettingsTab.GENERAL) {
            int left = this.contentX + 10;
            int row = this.contentY - this.contentScrollOffset;
            int gap = 12;
            int cardWidth = this.contentWidth >= 520 ? (this.contentWidth - 32) / 2 : this.contentWidth - 20;
            int utilitiesX = this.contentWidth >= 520 ? left + cardWidth + gap : left;
            int utilitiesY = this.contentWidth >= 520 ? row : row + 126;
            graphics.fill(left, row + 14, left + cardWidth, row + 116, 0xC81D2B37);
            graphics.outline(left, row + 14, cardWidth, 102, 0xFF34495B);
            graphics.fill(utilitiesX, utilitiesY + 14, utilitiesX + cardWidth, utilitiesY + 116, 0xC81D2B37);
            graphics.outline(utilitiesX, utilitiesY + 14, cardWidth, 102, 0xFF34495B);
            graphics.fill(left + 10, row + 14, left + 13, row + 116, COLOR_ACCENT);
            graphics.fill(utilitiesX + 10, utilitiesY + 14, utilitiesX + 13, utilitiesY + 116, COLOR_ACCENT);
        }
        if (this.activeTab == SettingsTab.MINING) {
            int left = this.contentX + 10;
            int row = this.contentY - this.contentScrollOffset;
            this.drawPreview(graphics, left + this.contentWidth - 148, row + 14, 112, 48, this.miningSelectorEdit, false);
        } else if (this.activeTab == SettingsTab.FORESTRY) {
            int left = this.contentX + 10;
            int row = this.contentY - this.contentScrollOffset;
            this.drawPreview(graphics, left + this.contentWidth - 148, row + 14, 112, 48, this.forestrySelectorEdit, true);
        }
        graphics.disableScissor();

        int contentHeight = this.getActiveTabContentHeight();
        if (contentHeight > contentBottom - contentTop) {
            int trackX = this.panelX + this.panelWidth - 7;
            int trackHeight = contentBottom - contentTop - 8;
            int thumbHeight = Math.max(24, trackHeight * (contentBottom - contentTop) / (contentHeight + contentBottom - contentTop));
            int thumbTravel = trackHeight - thumbHeight;
            int thumbY = contentTop + 4 + (this.getMaximumScroll() == 0 ? 0 : thumbTravel * this.contentScrollOffset / this.getMaximumScroll());
            graphics.fill(trackX, contentTop + 4, trackX + 2, contentBottom - 4, 0xFF293846);
            graphics.fill(trackX - 1, thumbY, trackX + 3, thumbY + thumbHeight, COLOR_ACCENT);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.text(this.font, "POTATOCRAFT", this.panelX + 88, PANEL_TOP + 15, COLOR_TEXT, true);
        graphics.text(this.font, "AUTOMATION WORKSHOP  /  " + this.activeTab.label.toUpperCase(Locale.ROOT), this.panelX + 88, PANEL_TOP + 30, COLOR_MUTED, true);
        graphics.text(this.font, "A little more potato in your day.", this.panelX + 88, PANEL_TOP + 43, 0xFF73C9A5, true);

        int contentTop = this.getContentViewportTop();
        int contentBottom = this.getContentViewportBottom();
        graphics.enableScissor(this.panelX + 8, PANEL_TOP + 88, this.contentX - 14, this.height - 48);
        for (ScreenLabel label : this.sidebarLabels) {
            graphics.text(this.font, label.text(), label.x(), label.y(), label.color(), true);
        }
        graphics.disableScissor();
        graphics.enableScissor(this.contentX - 2, contentTop, this.panelX + this.panelWidth - 10, contentBottom);
        for (ScreenLabel label : this.labels) {
            graphics.text(this.font, label.text(), label.x(), label.y(), label.color(), true);
        }

        if (this.activeTab == SettingsTab.BARITONE) {
            graphics.text(
                this.font,
                "STATUS  " + BaritoneCommandController.getStatus(),
                this.contentX + 14,
                this.contentY - this.contentScrollOffset + 214,
                COLOR_TEXT,
                true
            );
        }
        graphics.disableScissor();
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= this.panelX && mouseX < this.contentX - 10
            && mouseY >= PANEL_TOP + 88 && mouseY <= this.height - 48) {
            int nextNavigationOffset = clamp(
                this.navigationScrollOffset - (int) Math.signum(scrollY) * 30,
                0,
                this.getNavigationMaximumScroll()
            );
            if (nextNavigationOffset != this.navigationScrollOffset) {
                this.navigationScrollOffset = nextNavigationOffset;
                this.rebuildWidgets();
            }
            return true;
        }

        if (mouseX < this.contentX - 10 || mouseX > this.panelX + this.panelWidth
            || mouseY < this.getContentViewportTop() || mouseY > this.getContentViewportBottom()) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }

        int nextOffset = clamp(this.contentScrollOffset - (int) Math.signum(scrollY) * 36, 0, this.getMaximumScroll());
        if (nextOffset == this.contentScrollOffset) {
            return true;
        }

        this.saveMacroText();
        this.saveBaritoneCommandDraft();
        this.saveGatheringSelectors();
        this.saveInventoryRestockRules();
        this.saveFarmPickupFilter();
        this.contentScrollOffset = nextOffset;
        this.rebuildWidgets();
        return true;
    }

    @Override
    public void onClose() {
        this.saveMacroText();
        this.saveBaritoneCommandDraft();
        this.saveGatheringSelectors();
        this.saveInventoryRestockRules();
        this.saveFarmPickupFilter();
        this.saveItemPickupFilter();
        ClientConfig.lastSettingsTab = this.activeTab.name();
        ClientConfig.save();
        this.minecraft.gui.setScreen(this.parent);
    }

    private static double parseDecimal(String value, double fallback) {
        try {
            double parsed = Double.parseDouble(value.trim());
            return Double.isFinite(parsed) ? Math.max(0.0D, Math.min(100000000.0D, parsed)) : fallback;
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

    private enum SettingsTab {
        GENERAL("General", "General"),
        HUD("HUD", "General"),
        WAYPOINTS("Waypoints", "General"),
        AUTOMATION("Automation", "Gameplay"),
        SHOP("Shop", "Gameplay"),
        MACROS("Macros", "Gameplay"),
        MOVEMENT("Movement", "Gameplay"),
        MINING("Mining", "Gameplay"),
        FORESTRY("Forestry", "Gameplay"),
        EXCAVATION("Excavate", "Gameplay"),
        FARMING("Farming", "Gameplay"),
        BUILDER("Builder", "Gameplay"),
        EXPLORATION("Explore", "Gameplay"),
        BARITONE("Baritone", "Gameplay"),
        ZOOM("Zoom", "Utilities"),
        THREATS("Threats", "Utilities"),
        SURVIVAL("Survival", "Utilities");

        private final String label;
        private final String group;

        SettingsTab(String label, String group) {
            this.label = label;
            this.group = group;
        }
    }

    private record ScreenLabel(int x, int y, String text, int color) {
    }

    private record ScreenRect(int x, int y, int width, int height) {
    }
}
