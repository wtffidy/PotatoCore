package com.tato.potatocraft.fabric.client.gathering;

import com.tato.potatocraft.fabric.client.inventory.HotbarSlotPolicy;

import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.AutonomousGatheringController;
import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.survival.AutoClutchController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class AutoToolSwitcher {
    private static final float CORRECT_TOOL_BONUS = 1000.0f;
    private static final float DURABILITY_WEIGHT = 25.0f;
    private static final float MINIMUM_SPEED_IMPROVEMENT = 0.05f;
    private static final int HOTBAR_SIZE = 9;
    private static final int INVENTORY_END = 36;
    private static final int MINIMUM_REMAINING_DURABILITY = 2;
    private static final List<String> DEFAULT_PICKAXE_PRIORITY = List.of("stone", "copper", "iron", "diamond", "netherite", "gold", "wood");
    private static String cachedPriorityConfiguration;
    private static List<String> cachedPickaxePriorities = DEFAULT_PICKAXE_PRIORITY;

    private AutoToolSwitcher() {
    }

    /** Rechecks the targeted block while the attack key is held, including after a tool breaks. */
    public static void tick(Minecraft minecraft) {
        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || SurvivalController.isAutoEatingActive()
            || BaritoneFeatureController.isAutoEatingActive()
            || AutoClutchController.isClutchPending()
            || ThreatHandlingController.isCombatControlActive()
            || ThreatHandlingController.isRetreating()) {
            return;
        }

        boolean automatedMining = isAutomatedMiningActive();
        if (!automatedMining && !minecraft.options.keyAttack.isDown()) {
            return;
        }
        if (automatedMining && minecraft.gui.screen() != null
            && !(minecraft.gui.screen() instanceof ChatScreen)) {
            return;
        }
        if (!(minecraft.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }

        switchForBlock(minecraft.player, minecraft.level, hit.getBlockPos());
    }

    private static boolean isAutomatedMiningActive() {
        return AutonomousGatheringController.isMiningActive()
            || TreeHarvestController.isRunning()
            || BaritoneFeatureController.isMiningFeatureActive();
    }

    /** Selects the best usable tool for the targeted block, including tools in the main inventory. */
    public static void switchForBlock(LocalPlayer player, Level level, BlockPos position) {
        switchForBlock(player, level, position, false);
    }

    /** Selects a suitable forestry tool even when the general auto-tool option is disabled. */
    public static boolean switchForForestry(LocalPlayer player, Level level, BlockPos position) {
        return switchForBlock(player, level, position, true);
    }

    private static boolean switchForBlock(LocalPlayer player, Level level, BlockPos position, boolean forceSelection) {
        boolean automatedMining = isAutomatedMiningActive();
        if ((!forceSelection && !ClientConfig.autoToolSwitchEnabled)
            || player.isSpectator()
            || SurvivalController.isAutoEatingActive()
            || BaritoneFeatureController.isAutoEatingActive()
            || AutoClutchController.isClutchPending()
            || ThreatHandlingController.isCombatControlActive()
            || ThreatHandlingController.isRetreating()) {
            return false;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gameMode == null
            || (minecraft.gui.screen() != null
                && (!automatedMining || !(minecraft.gui.screen() instanceof ChatScreen)))
            || !(player.containerMenu instanceof InventoryMenu)) {
            return false;
        }

        BlockState state = level.getBlockState(position);
        if (state.isAir()) {
            return false;
        }

        Inventory inventory = player.getInventory();
        int selectedSlot = inventory.getSelectedSlot();
        ItemStack selectedStack = inventory.getItem(selectedSlot);
        float bestScore = score(selectedStack, state);
        int bestSlot = selectedSlot;

        // Search the hotbar first, then the main inventory for a replacement when the current
        // tool is broken or a better tool is stored outside the hotbar.
        for (int slot = 0; slot < INVENTORY_END; slot++) {
            if (slot == selectedSlot) {
                continue;
            }

            ItemStack candidate = inventory.getItem(slot);
            float candidateScore = score(candidate, state);
            if (candidateScore > bestScore + MINIMUM_SPEED_IMPROVEMENT) {
                bestScore = candidateScore;
                bestSlot = slot;
            }
        }

        if (bestSlot < 0 || bestSlot == selectedSlot) {
            return false;
        }

        if (bestSlot < HOTBAR_SIZE) {
            inventory.setSelectedSlot(bestSlot);
            return true;
        }

        int temporaryHotbarSlot = HotbarSlotPolicy.reserveEmptySlot(player, "auto-tool-switcher");
        if (temporaryHotbarSlot < 0) return false;

        ItemStack replacementSnapshot = inventory.getItem(bestSlot).copy();
        try {
            minecraft.gameMode.handleContainerInput(
                player.inventoryMenu.containerId,
                bestSlot,
                temporaryHotbarSlot,
                ContainerInput.SWAP,
                player
            );

            ItemStack currentReplacement = inventory.getItem(temporaryHotbarSlot);
            boolean swapped = ItemStack.isSameItemSameComponents(replacementSnapshot, currentReplacement)
                && replacementSnapshot.getCount() == currentReplacement.getCount();
            if (swapped) inventory.setSelectedSlot(temporaryHotbarSlot);
            return swapped;
        } finally {
            HotbarSlotPolicy.release("auto-tool-switcher");
        }
    }

    /** Gives axes a strong preference when Forestry is cutting logs. */
    private static float forestryToolPreference(ItemStack stack, BlockState state) {
        if (!state.is(BlockTags.LOGS)) return 0.0f;

        String itemPath = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return itemPath.endsWith("_axe") ? 2500.0f : 0.0f;
    }

    /** Gives the configured preferred pickaxe tier a resource-saving advantage. */
    private static float pickaxePreference(ItemStack stack, BlockState state) {
        String itemPath = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        if (!itemPath.endsWith("_pickaxe") || !stack.isCorrectToolForDrops(state)) {
            return 0.0f;
        }

        String material = itemPath.substring(0, itemPath.length() - "_pickaxe".length());
        material = switch (material) {
            case "golden" -> "gold";
            case "wooden" -> "wood";
            default -> material;
        };
        List<String> priorities = parsePickaxePriority();
        int index = priorities.indexOf(material);
        return index < 0 ? 0.0f : (priorities.size() - index) * 100.0f;
    }

    /** Rotates the preferred pickaxe tier while retaining the remaining priority order. */
    public static void cyclePickaxePriority(int direction) {
        List<String> priorities = new ArrayList<>(parsePickaxePriority());
        if (priorities.isEmpty()) {
            priorities.addAll(DEFAULT_PICKAXE_PRIORITY);
        }
        int rotation = direction >= 0 ? -1 : 1;
        java.util.Collections.rotate(priorities, rotation);
        ClientConfig.autoToolPickaxePriority = String.join(",", priorities);
        ClientConfig.save();
    }

    /** Returns the configured first-choice pickaxe tier for the settings screen. */
    public static String getPreferredPickaxeName() {
        String preferred = parsePickaxePriority().get(0);
        return Character.toUpperCase(preferred.charAt(0)) + preferred.substring(1);
    }

    private static List<String> parsePickaxePriority() {
        String configured = ClientConfig.autoToolPickaxePriority;
        if (configured == null) configured = "";

        if (configured.equals(cachedPriorityConfiguration)) {
            return cachedPickaxePriorities;
        }

        List<String> priorities = new ArrayList<>();
        if (!configured.isBlank()) {
            Arrays.stream(configured.toLowerCase(java.util.Locale.ROOT).split(","))
                .map(String::trim)
                .filter(DEFAULT_PICKAXE_PRIORITY::contains)
                .distinct()
                .forEach(priorities::add);
        }
        for (String material : DEFAULT_PICKAXE_PRIORITY) {
            if (priorities.contains(material)) continue;

            int preferredIndex = DEFAULT_PICKAXE_PRIORITY.indexOf(material);
            int insertionIndex = 0;
            while (insertionIndex < priorities.size()
                && DEFAULT_PICKAXE_PRIORITY.indexOf(priorities.get(insertionIndex)) < preferredIndex) {
                insertionIndex++;
            }
            priorities.add(insertionIndex, material);
        }

        cachedPriorityConfiguration = configured;
        cachedPickaxePriorities = List.copyOf(priorities);
        return cachedPickaxePriorities;
    }

    private static float score(ItemStack stack, BlockState state) {
        if (stack.isEmpty()) {
            return Float.NEGATIVE_INFINITY;
        }

        if (stack.getMaxDamage() > 0
            && stack.getMaxDamage() - stack.getDamageValue() < MINIMUM_REMAINING_DURABILITY) {
            return Float.NEGATIVE_INFINITY;
        }

        float score = stack.getDestroySpeed(state);
        if (stack.isCorrectToolForDrops(state)) {
            score += CORRECT_TOOL_BONUS;
        }

        score += forestryToolPreference(stack, state);
        score += pickaxePreference(stack, state);

        if (stack.getMaxDamage() > 0) {
            float remainingDurability = (float) (stack.getMaxDamage() - stack.getDamageValue())
                / stack.getMaxDamage();
            score += remainingDurability * DURABILITY_WEIGHT;
        }

        return score;
    }
}
