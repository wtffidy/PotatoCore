package com.tato.potatocraft.fabric.client;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class AutoToolSwitcher {
    private static final float CORRECT_TOOL_BONUS = 1000.0f;
    private static final float MINIMUM_SPEED_IMPROVEMENT = 0.05f;

    private AutoToolSwitcher() {
    }

    public static void switchForBlock(LocalPlayer player, Level level, BlockPos position) {
        if (!ClientConfig.autoToolSwitchEnabled || player.isSpectator()) {
            return;
        }

        BlockState state = level.getBlockState(position);
        if (state.isAir()) {
            return;
        }

        Inventory inventory = player.getInventory();
        int selectedSlot = inventory.getSelectedSlot();
        int bestSlot = selectedSlot;
        float bestScore = score(inventory.getItem(selectedSlot), state);

        // Only search the hotbar so the selected item can be used immediately.
        for (int slot = 0; slot < 9; slot++) {
            ItemStack candidate = inventory.getItem(slot);
            if (candidate.isEmpty()) {
                continue;
            }

            float candidateScore = score(candidate, state);
            if (candidateScore > bestScore + MINIMUM_SPEED_IMPROVEMENT) {
                bestScore = candidateScore;
                bestSlot = slot;
            }
        }

        if (bestSlot != selectedSlot) {
            inventory.setSelectedSlot(bestSlot);
        }
    }

    private static float score(ItemStack stack, BlockState state) {
        if (stack.isEmpty()) {
            return Float.NEGATIVE_INFINITY;
        }

        float score = stack.getDestroySpeed(state);
        if (stack.isCorrectToolForDrops(state)) {
            score += CORRECT_TOOL_BONUS;
        }

        return score;
    }
}
