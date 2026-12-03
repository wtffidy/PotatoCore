package com.tato.potatocraft.fabric.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.item.crafting.display.RecipeDisplayId;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.client.gui.screens.recipebook.RecipeCollection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Builds a crafting and raw-material plan from the recipes currently known to the client. */
public final class SchematicMaterialPlanner {
    private static final int MAX_RECIPE_DEPTH = 16;

    private SchematicMaterialPlanner() {
    }

    /** Plans missing schematic items using learned crafting recipes and direct block-item sources. */
    public static Plan create(Minecraft minecraft, List<Target> targets) {
        if (minecraft.player == null) {
            return new Plan(List.of(), List.of(), Map.of());
        }

        Map<Item, List<CraftingOption>> recipes = getCraftingOptions(minecraft);
        PlanningState state = new PlanningState();

        for (Item item : recipes.keySet()) {
            state.inventory.put(item, minecraft.player.getInventory().countItem(item));
        }
        for (List<CraftingOption> options : recipes.values()) {
            for (CraftingOption option : options) {
                for (List<Item> choices : option.ingredients()) {
                    for (Item item : choices) {
                        state.inventory.putIfAbsent(item, minecraft.player.getInventory().countItem(item));
                    }
                }
            }
        }
        for (Target target : targets) {
            state.inventory.putIfAbsent(target.item(), minecraft.player.getInventory().countItem(target.item()));
        }

        for (Target target : targets) {
            if (target.item() == null || target.quantity() <= 0) {
                continue;
            }

            planItem(target.item(), target.quantity(), state, recipes, new HashSet<>(), 0);
        }

        List<RawMaterial> gatherMaterials = state.gather.entrySet().stream()
            .map(entry -> new RawMaterial(entry.getKey(), entry.getValue()))
            .sorted(Comparator.comparing(value -> value.item().getName().getString()))
            .toList();

        return new Plan(gatherMaterials, List.copyOf(state.crafting), Map.copyOf(state.unresolved));
    }

    private static Map<Item, List<CraftingOption>> getCraftingOptions(Minecraft minecraft) {
        Map<Item, List<CraftingOption>> recipes = new HashMap<>();
        Set<RecipeDisplayId> seen = new HashSet<>();

        for (RecipeCollection collection : minecraft.player.getRecipeBook().getCollections()) {
            for (RecipeDisplayEntry entry : collection.getRecipes()) {
                if (!seen.add(entry.id()) || entry.craftingRequirements().isEmpty()) {
                    continue;
                }

                int gridWidth;
                int gridHeight;
                if (entry.display() instanceof ShapedCraftingRecipeDisplay shaped) {
                    gridWidth = shaped.width();
                    gridHeight = shaped.height();
                } else if (entry.display() instanceof ShapelessCraftingRecipeDisplay shapeless) {
                    int ingredientCount = entry.craftingRequirements().orElse(List.of()).size();
                    gridWidth = ingredientCount > 4 ? 3 : 2;
                    gridHeight = ingredientCount > 4 ? 3 : 2;
                } else {
                    continue;
                }

                List<List<Item>> ingredients = new ArrayList<>();
                boolean supported = true;
                for (Ingredient ingredient : entry.craftingRequirements().orElse(List.of())) {
                    if (ingredient.isCustom()) {
                        supported = false;
                        break;
                    }

                    List<Item> choices = ingredient.items()
                        .map(Holder::value)
                        .distinct()
                        .toList();
                    if (choices.isEmpty()) {
                        supported = false;
                        break;
                    }

                    ingredients.add(choices);
                }

                if (!supported || ingredients.isEmpty()) {
                    continue;
                }

                for (ItemStack result : resolveResult(entry.display().result())) {
                    if (result.isEmpty() || result.getCount() <= 0) {
                        continue;
                    }

                    CraftingOption option = new CraftingOption(
                        entry.id(),
                        result.getItem(),
                        result.getCount(),
                        entry.display().result().toString(),
                        List.copyOf(ingredients),
                        gridWidth,
                        gridHeight
                    );
                    recipes.computeIfAbsent(result.getItem(), ignored -> new ArrayList<>()).add(option);
                }
            }
        }

        for (List<CraftingOption> options : recipes.values()) {
            options.sort(Comparator
                .comparingInt((CraftingOption option) -> option.gridWidth() * option.gridHeight())
                .thenComparing(Comparator.comparingInt(CraftingOption::outputCount).reversed())
                .thenComparingInt(option -> option.ingredients().size()));
        }

        return recipes;
    }

    private static List<ItemStack> resolveResult(SlotDisplay display) {
        if (display instanceof SlotDisplay.ItemSlotDisplay itemDisplay) {
            return List.of(new ItemStack(itemDisplay.item().value()));
        }

        if (display instanceof SlotDisplay.ItemStackSlotDisplay stackDisplay) {
            return List.of(stackDisplay.stack().create());
        }

        if (display instanceof SlotDisplay.Composite composite) {
            List<ItemStack> results = new ArrayList<>();
            for (SlotDisplay child : composite.contents()) {
                results.addAll(resolveResult(child));
            }
            return results;
        }

        if (display instanceof SlotDisplay.WithRemainder withRemainder) {
            return resolveResult(withRemainder.input());
        }

        return List.of();
    }

    private static boolean planItem(
        Item item,
        int quantity,
        PlanningState state,
        Map<Item, List<CraftingOption>> recipes,
        Set<Item> path,
        int depth
    ) {
        if (quantity <= 0) {
            return true;
        }

        int available = state.inventory.getOrDefault(item, 0);
        int used = Math.min(available, quantity);
        int missing = quantity - used;
        state.inventory.put(item, available - used);
        if (missing == 0) {
            return true;
        }

        if (depth >= MAX_RECIPE_DEPTH || path.contains(item)) {
            state.unresolved.merge(item, missing, Integer::sum);
            return false;
        }

        Set<Item> nextPath = new HashSet<>(path);
        nextPath.add(item);

        for (CraftingOption option : recipes.getOrDefault(item, List.of())) {
            PlanningState attempt = state.copy();
            int crafts = (missing + option.outputCount() - 1) / option.outputCount();
            boolean ingredientsReady = true;

            for (List<Item> choices : option.ingredients()) {
                Item selected = chooseIngredient(choices, attempt, recipes, nextPath);
                if (selected == null || !planItem(selected, crafts, attempt, recipes, nextPath, depth + 1)) {
                    ingredientsReady = false;
                    break;
                }
            }

            if (!ingredientsReady) {
                continue;
            }

            attempt.crafting.add(new CraftingStep(
                option.recipeId(),
                option.output(),
                new ItemStack(option.output()).getHoverName().getString(),
                crafts,
                option.outputCount(),
                option.gridWidth(),
                option.gridHeight()
            ));
            attempt.inventory.merge(item, crafts * option.outputCount(), Integer::sum);
            int surplus = attempt.inventory.getOrDefault(item, 0) - missing;
            attempt.inventory.put(item, Math.max(0, surplus));
            state.copyFrom(attempt);
            return true;
        }

        if (hasDirectBlockSource(item)) {
            state.gather.merge(item, missing, Integer::sum);
            return true;
        }

        state.unresolved.merge(item, missing, Integer::sum);
        return false;
    }

    private static Item chooseIngredient(List<Item> choices, PlanningState state, Map<Item, List<CraftingOption>> recipes, Set<Item> path) {
        return choices.stream()
            .filter(item -> !path.contains(item))
            .max(Comparator
                .comparingInt((Item item) -> state.inventory.getOrDefault(item, 0) * 1000
                    + (recipes.containsKey(item) ? 100 : 0)
                    + (hasDirectBlockSource(item) ? 10 : 0))
                .thenComparing(item -> BuiltInRegistries.ITEM.getKey(item).toString(), Comparator.reverseOrder()))
            .orElse(null);
    }

    private static boolean hasDirectBlockSource(Item item) {
        return BuiltInRegistries.BLOCK.stream()
            .anyMatch(block -> block.asItem() == item && !block.defaultBlockState().isAir());
    }

    public record Target(Item item, int quantity) {
    }

    public record RawMaterial(Item item, int quantity) {
    }

    public record CraftingStep(
        RecipeDisplayId recipeId,
        Item output,
        String name,
        int crafts,
        int outputCount,
        int gridWidth,
        int gridHeight
    ) {
    }

    public record Plan(List<RawMaterial> gatherMaterials, List<CraftingStep> craftingSteps, Map<Item, Integer> unresolved) {
    }

    private record CraftingOption(
        RecipeDisplayId recipeId,
        Item output,
        int outputCount,
        String name,
        List<List<Item>> ingredients,
        int gridWidth,
        int gridHeight
    ) {
    }

    private static final class PlanningState {
        private final Map<Item, Integer> inventory = new HashMap<>();
        private final Map<Item, Integer> gather = new HashMap<>();
        private final Map<Item, Integer> unresolved = new HashMap<>();
        private final List<CraftingStep> crafting = new ArrayList<>();

        private PlanningState copy() {
            PlanningState copy = new PlanningState();
            copy.inventory.putAll(this.inventory);
            copy.gather.putAll(this.gather);
            copy.unresolved.putAll(this.unresolved);
            copy.crafting.addAll(this.crafting);
            return copy;
        }

        private void copyFrom(PlanningState source) {
            this.inventory.clear();
            this.inventory.putAll(source.inventory);
            this.gather.clear();
            this.gather.putAll(source.gather);
            this.unresolved.clear();
            this.unresolved.putAll(source.unresolved);
            this.crafting.clear();
            this.crafting.addAll(source.crafting);
        }
    }
}
