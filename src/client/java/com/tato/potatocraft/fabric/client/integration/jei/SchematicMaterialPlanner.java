package com.tato.potatocraft.fabric.client.integration.jei;

import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.IFocusGroup;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Builds a recursive crafting and raw-material plan from JEI's recipe catalogue. */
public final class SchematicMaterialPlanner {
    private static final int MAX_RECIPE_DEPTH = 16;
    private static volatile Set<Item> directBlockSources;

    private SchematicMaterialPlanner() {
    }

    /** Plans missing schematic items using JEI crafting recipes and directly mineable block items. */
    public static Plan create(Minecraft minecraft, List<Target> targets) {
        if (minecraft.player == null) {
            return new Plan(false, List.of(), List.of(), Map.of(), "The player is not available yet.");
        }

        mezz.jei.api.runtime.IJeiRuntime runtime = PotatoCraftJeiPlugin.getRuntime();
        if (runtime == null) {
            Map<Item, Integer> unresolved = new HashMap<>();
            for (Target target : targets) {
                if (target.item() != null && target.quantity() > 0) {
                    unresolved.merge(target.item(), target.quantity(), Integer::sum);
                }
            }
            return new Plan(false, List.of(), List.of(), Map.copyOf(unresolved), PotatoCraftJeiPlugin.getRuntimeStatus());
        }

        try {
            Map<Item, List<CraftingOption>> recipes = getCraftingOptions(runtime.getRecipeManager(), runtime.getJeiHelpers().getFocusFactory().getEmptyFocusGroup());
            PlanningState state = new PlanningState();

            for (Map.Entry<Item, List<CraftingOption>> entry : recipes.entrySet()) {
                state.inventory.put(entry.getKey(), minecraft.player.getInventory().countItem(entry.getKey()));
                for (CraftingOption option : entry.getValue()) {
                    for (IngredientSlot ingredient : option.ingredients()) {
                        for (Item item : ingredient.choices()) {
                            state.inventory.putIfAbsent(item, minecraft.player.getInventory().countItem(item));
                        }
                    }
                }
            }

            for (Target target : targets) {
                if (target.item() == null || target.quantity() <= 0) {
                    continue;
                }

                state.inventory.putIfAbsent(target.item(), minecraft.player.getInventory().countItem(target.item()));
                planItem(target.item(), target.quantity(), state, recipes, new HashSet<>(), 0);
            }

            List<RawMaterial> gatherMaterials = state.gather.entrySet().stream()
                .map(entry -> new RawMaterial(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparing(value -> new ItemStack(value.item()).getHoverName().getString()))
                .toList();

            return new Plan(true, gatherMaterials, List.copyOf(state.crafting), Map.copyOf(state.unresolved), "JEI recipe data loaded.");
        } catch (RuntimeException exception) {
            Map<Item, Integer> unresolved = new HashMap<>();
            for (Target target : targets) {
                if (target.item() != null && target.quantity() > 0) {
                    unresolved.merge(target.item(), target.quantity(), Integer::sum);
                }
            }
            return new Plan(
                false,
                List.of(),
                List.of(),
                Map.copyOf(unresolved),
                "JEI recipe scan failed: " + exception.getClass().getSimpleName()
                    + (exception.getMessage() == null ? "" : " - " + exception.getMessage())
            );
        }
    }

    private static Map<Item, List<CraftingOption>> getCraftingOptions(IRecipeManager recipeManager, IFocusGroup focusGroup) {
        Map<Item, List<CraftingOption>> recipes = new HashMap<>();
        IRecipeCategory<RecipeHolder<CraftingRecipe>> category = recipeManager.getRecipeCategory(RecipeTypes.CRAFTING);
        if (category == null) {
            return recipes;
        }

        recipeManager.createRecipeLookup(RecipeTypes.CRAFTING).get().forEach(recipe -> {
            try {
                IRecipeLayoutDrawable<RecipeHolder<CraftingRecipe>> layout = recipeManager
                    .createRecipeLayoutDrawable(category, recipe, focusGroup)
                    .orElse(null);
                if (layout == null) {
                    return;
                }

                List<IngredientSlot> ingredients = new ArrayList<>();
                for (var slot : layout.getRecipeSlotsView().getSlotViews(RecipeIngredientRole.INPUT)) {
                    List<ItemStack> stacks = slot.getItemStacks().filter(stack -> !stack.isEmpty()).toList();
                    if (stacks.isEmpty()) {
                        continue;
                    }

                    List<Item> choices = stacks.stream().map(ItemStack::getItem).distinct().toList();
                    int count = Math.max(1, stacks.get(0).getCount());
                    ingredients.add(new IngredientSlot(choices, count));
                }

                if (ingredients.isEmpty()) {
                    return;
                }

                int gridWidth = 2;
                int gridHeight = 2;
                if (recipe.value() instanceof ShapedRecipe shapedRecipe) {
                    gridWidth = shapedRecipe.getWidth();
                    gridHeight = shapedRecipe.getHeight();
                } else if (ingredients.size() > 4) {
                    gridWidth = 3;
                    gridHeight = (ingredients.size() + 2) / 3;
                }

                for (var outputSlot : layout.getRecipeSlotsView().getSlotViews(RecipeIngredientRole.OUTPUT)) {
                    for (ItemStack output : outputSlot.getItemStacks().filter(stack -> !stack.isEmpty()).toList()) {
                        CraftingOption option = new CraftingOption(
                            recipe.id().identifier().toString(),
                            recipe,
                            layout.getRecipeSlotsView(),
                            output.getItem(),
                            Math.max(1, output.getCount()),
                            List.copyOf(ingredients),
                            gridWidth,
                            gridHeight
                        );
                        recipes.computeIfAbsent(output.getItem(), ignored -> new ArrayList<>()).add(option);
                    }
                }
            } catch (RuntimeException ignored) {
                // A malformed or unsupported recipe must not invalidate the rest of JEI's catalogue.
            }
        });

        for (List<CraftingOption> options : recipes.values()) {
            options.sort(Comparator
                .comparingInt((CraftingOption option) -> option.ingredients().size())
                .thenComparing(Comparator.comparingInt(CraftingOption::outputCount).reversed())
                .thenComparing(CraftingOption::recipeId));
        }

        return recipes;
    }

    private static boolean planItem(Item item, int quantity, PlanningState state, Map<Item, List<CraftingOption>> recipes, Set<Item> path, int depth) {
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

            List<PlannedIngredient> selectedIngredients = new ArrayList<>(option.ingredients().size());
            for (IngredientSlot ingredient : option.ingredients()) {
                Item selected = chooseIngredient(ingredient.choices(), attempt, recipes, nextPath);
                if (selected == null || !planItem(selected, ingredient.count() * crafts, attempt, recipes, nextPath, depth + 1)) {
                    ingredientsReady = false;
                    break;
                }

                selectedIngredients.add(new PlannedIngredient(selected, ingredient.count()));
            }

            if (!ingredientsReady) {
                continue;
            }

            attempt.crafting.add(new CraftingStep(
                option.recipeId(),
                option.recipe(),
                option.recipeSlots(),
                option.output(),
                new ItemStack(option.output()).getHoverName().getString(),
                crafts,
                option.outputCount(),
                option.gridWidth(),
                option.gridHeight(),
                List.copyOf(selectedIngredients)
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
        return getDirectBlockSources().contains(item);
    }

    private static Set<Item> getDirectBlockSources() {
        Set<Item> cached = directBlockSources;
        if (cached != null) return cached;

        Set<Item> sources = new HashSet<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!(block.asItem() instanceof BlockItem)) continue;

            net.minecraft.world.level.block.state.BlockState state = block.defaultBlockState();
            if (state.isAir()
                || state.hasBlockEntity()
                || state.getBlock() instanceof FallingBlock
                || !state.getFluidState().isEmpty()) {
                continue;
            }

            String blockId = BuiltInRegistries.BLOCK.getKey(block).getPath();
            if (blockId.endsWith("_ore")
                || blockId.contains("leaves")
                || blockId.contains("glass")
                || blockId.contains("pane")
                || blockId.contains("cluster")
                || blockId.contains("glowstone")
                || blockId.contains("sea_lantern")
                || blockId.contains("mushroom_block")
                || blockId.equals("cake")
                || blockId.equals("vine")
                || blockId.contains("clay")
                || blockId.contains("cobweb")
                || blockId.contains("snow")
                || blockId.contains("ice")
                || blockId.contains("melon")
                || blockId.contains("farmland")
                || blockId.equals("stone")
                || blockId.equals("deepslate")
                || blockId.equals("grass_block")
                || blockId.equals("mycelium")
                || blockId.equals("podzol")
                || blockId.equals("dirt_path")
                || blockId.equals("respawn_anchor")
                || blockId.equals("tnt")
                || blockId.equals("cactus")
                || blockId.equals("magma_block")
                || blockId.equals("campfire")
                || blockId.equals("soul_campfire")
                || blockId.equals("wither_rose")
                || blockId.equals("sweet_berry_bush")
                || blockId.equals("pointed_dripstone")
                || blockId.equals("bedrock")
                || blockId.equals("barrier")
                || blockId.equals("end_portal")
                || blockId.equals("end_gateway")
                || blockId.equals("nether_portal")) {
                continue;
            }

            sources.add(block.asItem());
        }

        directBlockSources = Set.copyOf(sources);
        return directBlockSources;
    }

    public record Target(Item item, int quantity) {
    }

    public record RawMaterial(Item item, int quantity) {
    }

    public record PlannedIngredient(Item item, int count) {
    }

    public record CraftingStep(
        String recipeId,
        RecipeHolder<CraftingRecipe> recipe,
        IRecipeSlotsView recipeSlots,
        Item output,
        String name,
        int crafts,
        int outputCount,
        int gridWidth,
        int gridHeight,
        List<PlannedIngredient> ingredients
    ) {
        public boolean requiresCraftingTable() {
            return gridWidth > 2 || gridHeight > 2;
        }
    }

    public record Plan(boolean jeiAvailable, List<RawMaterial> gatherMaterials, List<CraftingStep> craftingSteps, Map<Item, Integer> unresolved, String status) {
    }

    private record IngredientSlot(List<Item> choices, int count) {
    }

    private record CraftingOption(
        String recipeId,
        RecipeHolder<CraftingRecipe> recipe,
        IRecipeSlotsView recipeSlots,
        Item output,
        int outputCount,
        List<IngredientSlot> ingredients,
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
