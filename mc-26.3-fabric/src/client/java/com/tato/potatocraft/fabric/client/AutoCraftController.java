package com.tato.potatocraft.fabric.client;


import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import com.tato.potatocraft.fabric.client.integration.jei.SchematicMaterialPlanner;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.recipebook.RecipeCollection;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.item.crafting.display.RecipeDisplayId;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.util.context.ContextMap;

import java.util.ArrayList;
import java.util.List;

/** Executes the JEI material plan through the server-synced vanilla recipe book. */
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

        RecipeDisplayId recipeDisplayId = findRecipeDisplay(minecraft, step);
        if (recipeDisplayId == null) {
            fail("Recipe is not available in the server recipe book: " + step.name());
            return;
        }

        minecraft.gameMode.handlePlaceRecipe(menu.containerId, recipeDisplayId, false);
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

    private static RecipeDisplayId findRecipeDisplay(Minecraft minecraft, SchematicMaterialPlanner.CraftingStep step) {
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) {
            return null;
        }

        ContextMap context = SlotDisplayContext.fromLevel(minecraft.level);
        for (RecipeCollection collection : player.getRecipeBook().getCollections()) {
            for (RecipeDisplayEntry entry : collection.getRecipes()) {
                if (entry.resultItems(context).stream().noneMatch(stack -> stack.getItem() == step.output())) {
                    continue;
                }

                if (matchesIngredients(entry.display(), context, step)) {
                    return entry.id();
                }
            }
        }

        return null;
    }

    private static boolean matchesIngredients(RecipeDisplay display, ContextMap context, SchematicMaterialPlanner.CraftingStep step) {
        List<SlotDisplay> displayIngredients;
        if (display instanceof ShapedCraftingRecipeDisplay shaped) {
            if (shaped.width() != step.gridWidth() || shaped.height() != step.gridHeight()) {
                return false;
            }
            displayIngredients = shaped.ingredients();
        } else if (display instanceof ShapelessCraftingRecipeDisplay shapeless) {
            if (step.requiresCraftingTable() != (shapeless.ingredients().size() > 4)) {
                return false;
            }
            displayIngredients = shapeless.ingredients();
        } else {
            return false;
        }

        List<SlotDisplay> nonEmptyIngredients = displayIngredients.stream()
            .filter(slot -> !slot.resolveForStacks(context).isEmpty())
            .toList();
        if (nonEmptyIngredients.size() != step.ingredients().size()) {
            return false;
        }

        if (display instanceof ShapedCraftingRecipeDisplay) {
            for (int index = 0; index < nonEmptyIngredients.size(); index++) {
                SchematicMaterialPlanner.PlannedIngredient planned = step.ingredients().get(index);
                boolean found = nonEmptyIngredients.get(index).resolveForStacks(context).stream()
                    .anyMatch(stack -> stack.getItem() == planned.item());
                if (!found) {
                    return false;
                }
            }
            return true;
        }

        List<SchematicMaterialPlanner.PlannedIngredient> remainingIngredients = new ArrayList<>(step.ingredients());
        for (SlotDisplay ingredientSlot : nonEmptyIngredients) {
            List<ItemStack> choices = ingredientSlot.resolveForStacks(context);
            int matchIndex = -1;
            for (int ingredientIndex = 0; ingredientIndex < remainingIngredients.size(); ingredientIndex++) {
                SchematicMaterialPlanner.PlannedIngredient planned = remainingIngredients.get(ingredientIndex);
                if (choices.stream().anyMatch(stack -> stack.getItem() == planned.item())) {
                    matchIndex = ingredientIndex;
                    break;
                }
            }

            if (matchIndex < 0) {
                return false;
            }

            remainingIngredients.remove(matchIndex);
        }

        return remainingIngredients.isEmpty();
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
