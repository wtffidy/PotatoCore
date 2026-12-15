package com.tato.potatocraft.fabric.client.integration.jei;


import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import java.util.List;

/** Executes JEI's recipe plan through its registered crafting-grid transfer handler. */
public final class AutoCraftController {
    private static final int MAX_RESULT_WAIT_TICKS = 40;
    private static final int MENU_SYNC_WAIT_TICKS = 2;

    private enum CraftPhase {
        PLACE_RECIPE,
        WAIT_FOR_RESULT,
        WAIT_FOR_CRAFT
    }

    private static List<SchematicMaterialPlanner.CraftingStep> steps = List.of();
    private static int stepIndex;
    private static int craftsCompleted;
    private static int waitTicks;
    private static int inventoryOutputCountBeforeCraft;
    private static boolean running;
    private static CraftPhase phase = CraftPhase.PLACE_RECIPE;
    private static String status = "Idle";

    private AutoCraftController() {
    }

    /** Starts executing a completed JEI crafting plan. */
    public static boolean start(List<SchematicMaterialPlanner.CraftingStep> craftingSteps) {
        stop();
        if (craftingSteps == null || craftingSteps.isEmpty()) {
            status = "No crafting steps required";
            return false;
        }

        steps = List.copyOf(craftingSteps);
        stepIndex = 0;
        craftsCompleted = 0;
        waitTicks = 0;
        phase = CraftPhase.PLACE_RECIPE;
        running = true;
        status = "Preparing automatic crafting";
        return true;
    }

    /** Advances the crafting state machine once per client tick. */
    public static void tick(Minecraft minecraft) {
        if (!running) {
            return;
        }

        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null || minecraft.gameMode == null) {
            stop();
            status = "Auto-crafting stopped because the world is unavailable";
            return;
        }
        if (ThreatHandlingController.hasCurrentThreat() || SurvivalController.isCriticalHealthMode()) {
            status = "Crafting paused while survival protection is active.";
            return;
        }

        if (stepIndex >= steps.size()) {
            finish();
            return;
        }

        SchematicMaterialPlanner.CraftingStep step = steps.get(stepIndex);
        AbstractContainerMenu menu = player.containerMenu;
        if (!isCompatibleMenu(menu, step)) {
            status = step.requiresCraftingTable()
                ? "Open a crafting table to continue auto-crafting"
                : "Waiting for the player inventory crafting grid";
            return;
        }

        if (phase == CraftPhase.WAIT_FOR_RESULT) {
            ItemStack result = menu.getSlot(0).getItem();
            if (result.isEmpty() || result.getItem() != step.output()) {
                if (++waitTicks > MAX_RESULT_WAIT_TICKS) {
                    fail("Could not place recipe for " + step.name() + ". Check ingredients and recipe access.");
                }
                return;
            }

            inventoryOutputCountBeforeCraft = player.getInventory().countItem(step.output());
            minecraft.gameMode.handleContainerInput(
                menu.containerId,
                0,
                0,
                ContainerInput.QUICK_MOVE,
                player
            );
            waitTicks = 0;
            phase = CraftPhase.WAIT_FOR_CRAFT;
            status = "Crafting " + step.name() + " (" + (craftsCompleted + 1) + "/" + step.crafts() + ")";
            return;
        }

        if (phase == CraftPhase.WAIT_FOR_CRAFT) {
            int craftedOutputCount = player.getInventory().countItem(step.output());
            if (craftedOutputCount < inventoryOutputCountBeforeCraft + step.outputCount()) {
                if (++waitTicks > MAX_RESULT_WAIT_TICKS) {
                    fail("The server did not return " + step.name() + ". Check inventory space and crafting permissions.");
                }
                return;
            }

            if (++waitTicks < MENU_SYNC_WAIT_TICKS) {
                return;
            }

            craftsCompleted++;
            waitTicks = 0;
            if (craftsCompleted >= step.crafts()) {
                stepIndex++;
                craftsCompleted = 0;
                phase = CraftPhase.PLACE_RECIPE;
                if (stepIndex >= steps.size()) {
                    finish();
                    return;
                }
            } else {
                phase = CraftPhase.PLACE_RECIPE;
            }
            return;
        }

        IJeiRuntime runtime = PotatoCraftJeiPlugin.getRuntime();
        if (runtime == null) {
            fail("JEI recipe transfer is unavailable. Reopen the world after JEI finishes loading.");
            return;
        }

        IRecipeCategory<RecipeHolder<CraftingRecipe>> category =
            runtime.getRecipeManager().getRecipeCategory(RecipeTypes.CRAFTING);
        if (category == null) {
            fail("JEI's crafting recipe category is unavailable.");
            return;
        }

        IRecipeTransferHandler<AbstractContainerMenu, RecipeHolder<CraftingRecipe>> transferHandler =
            runtime.getRecipeTransferManager().getRecipeTransferHandler(menu, category).orElse(null);
        if (transferHandler == null) {
            fail("JEI has no crafting-grid transfer handler for the open menu.");
            return;
        }

        IRecipeTransferError transferError = transferHandler.transferRecipe(
            menu,
            step.recipe(),
            step.recipeSlots(),
            player,
            false,
            true
        );
        if (transferError != null) {
            fail("JEI could not place ingredients for " + step.name() + ".");
            return;
        }

        waitTicks = 0;
        phase = CraftPhase.WAIT_FOR_RESULT;
        status = "Preparing " + step.name() + " (" + (stepIndex + 1) + "/" + steps.size() + ")";
    }

    /** Stops the active crafting sequence without changing inventory contents. */
    public static void stop() {
        running = false;
        steps = List.of();
        stepIndex = 0;
        craftsCompleted = 0;
        waitTicks = 0;
        inventoryOutputCountBeforeCraft = 0;
        phase = CraftPhase.PLACE_RECIPE;
        status = "Stopped";
    }

    /** Returns whether an automatic crafting sequence is active. */
    public static boolean isRunning() {
        return running;
    }

    /** Returns the current crafting status. */
    public static String getStatus() {
        return status;
    }

    private static boolean isCompatibleMenu(AbstractContainerMenu menu, SchematicMaterialPlanner.CraftingStep step) {
        if (step.requiresCraftingTable()) {
            return menu instanceof CraftingMenu;
        }

        return menu instanceof InventoryMenu || menu instanceof CraftingMenu;
    }

    private static void finish() {
        running = false;
        steps = List.of();
        status = "Automatic crafting finished";
    }

    private static void fail(String message) {
        running = false;
        steps = List.of();
        status = message;
    }
}
