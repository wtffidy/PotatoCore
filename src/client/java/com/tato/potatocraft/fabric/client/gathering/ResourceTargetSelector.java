package com.tato.potatocraft.fabric.client.gathering;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;

/** Resolves human-readable block names, registry IDs, and block tags for gathering tasks. */
public final class ResourceTargetSelector {
    private ResourceTargetSelector() {
    }

    public static List<Block> resolve(String selector) {
        if (selector == null || selector.isBlank()) {
            return List.of();
        }

        Set<Block> included = new LinkedHashSet<>();
        Set<Block> excluded = new LinkedHashSet<>();
        boolean hasIncludes = false;

        for (String part : selector.split(",")) {
            String value = part.trim();
            if (value.isEmpty()) {
                continue;
            }

            boolean isExcluded = value.startsWith("!");
            String target = isExcluded ? value.substring(1).trim() : value;
            if (target.isEmpty()) {
                continue;
            }

            List<Block> matches;
            try {
                matches = resolveSingle(target);
            } catch (RuntimeException exception) {
                matches = List.of();
            }
            if (isExcluded) {
                excluded.addAll(matches);
            } else {
                hasIncludes = true;
                included.addAll(matches);
            }
        }

        if (!hasIncludes && !excluded.isEmpty()) {
            for (Block block : BuiltInRegistries.BLOCK) {
                included.add(block);
            }
        }

        included.removeAll(excluded);
        return List.copyOf(included);
    }

    /**
     * Resolves a mining selector and removes vanilla ores that only generate in a
     * different vanilla dimension. Modded ores remain eligible unless their registry
     * path explicitly identifies them as Nether-only.
     */
    public static List<Block> resolveMining(String selector, Level level) {
        List<Block> matches = resolve(selector);
        if (level == null || matches.isEmpty()) return matches;

        boolean overworld = level.dimension().equals(Level.OVERWORLD);
        boolean nether = level.dimension().equals(Level.NETHER);
        boolean end = level.dimension().equals(Level.END);
        if (!overworld && !nether && !end) return matches;

        List<Block> filtered = new ArrayList<>(matches.size());
        for (Block block : matches) {
            String path = BuiltInRegistries.BLOCK.getKey(block).getPath().toLowerCase(Locale.ROOT);
            boolean netherOre = isNetherOnlyOre(path);
            boolean overworldOre = OVERWORLD_ORE_PATHS.contains(path);

            if (overworld && netherOre) continue;
            if (nether && overworldOre) continue;
            if (end && (netherOre || overworldOre)) continue;
            filtered.add(block);
        }

        return List.copyOf(filtered);
    }

    private static final Set<String> OVERWORLD_ORE_PATHS = Set.of(
        "coal_ore", "deepslate_coal_ore",
        "copper_ore", "deepslate_copper_ore",
        "iron_ore", "deepslate_iron_ore",
        "gold_ore", "deepslate_gold_ore",
        "redstone_ore", "deepslate_redstone_ore",
        "lapis_ore", "deepslate_lapis_ore",
        "diamond_ore", "deepslate_diamond_ore",
        "emerald_ore", "deepslate_emerald_ore"
    );

    private static boolean isNetherOnlyOre(String path) {
        return path.equals("ancient_debris")
            || path.equals("nether_quartz_ore")
            || path.equals("nether_gold_ore")
            || (path.startsWith("nether_") && (path.endsWith("_ore") || path.contains("_ore_")));
    }

    private static List<Block> resolveSingle(String value) {
        if (value.startsWith("#")) {
            String tagName = value.substring(1).trim().toLowerCase(Locale.ROOT);
            List<Block> matches = resolveTag(tagName);
            return matches.isEmpty() && isOreTag(tagName) ? resolveOreBlocks() : matches;
        }
        if (value.startsWith("c:")) {
            List<Block> matches = resolveTag(value);
            if (!matches.isEmpty() || !value.equalsIgnoreCase("c:ores")) {
                return matches;
            }

            // Common tags are not guaranteed to be synchronized by every server or mod loader.
            List<Block> vanillaOres = resolveTag("minecraft:ores");
            return vanillaOres.isEmpty() ? resolveOreBlocks() : vanillaOres;
        }
        if (value.equalsIgnoreCase("ore") || value.equalsIgnoreCase("ores")) {
            List<Block> matches = resolveTag("minecraft:ores");
            return matches.isEmpty() ? resolveOreBlocks() : matches;
        }

        if (value.contains(":")) {
            try {
                Identifier identifier = Identifier.parse(value);
                return BuiltInRegistries.BLOCK.getOptional(identifier)
                    .map(List::of)
                    .orElseGet(List::of);
            } catch (RuntimeException exception) {
                return List.of();
            }
        }

        String normalized = normalize(value);
        List<Block> matches = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            String id = BuiltInRegistries.BLOCK.getKey(block).getPath();
            String displayName = normalize(block.getName().getString());
            if (id.equals(normalized) || displayName.equals(normalized)) {
                matches.add(block);
            }
        }

        if (!matches.isEmpty()) {
            return List.copyOf(matches);
        }

        for (Block block : BuiltInRegistries.BLOCK) {
            String id = normalize(BuiltInRegistries.BLOCK.getKey(block).getPath());
            String displayName = normalize(block.getName().getString());
            if (id.contains(normalized) || displayName.contains(normalized)) {
                matches.add(block);
            }
        }

        return List.copyOf(matches);
    }

    /** Recognizes the vanilla and common ore collection tag aliases. */
    private static boolean isOreTag(String tagName) {
        String value = tagName == null ? "" : tagName.trim().toLowerCase(Locale.ROOT);
        return value.equals("ores")
            || value.equals("minecraft:ores")
            || value.equals("c:ores");
    }

    /**
     * Provides a registry-name fallback when the ore collection tag is unavailable.
     * This keeps the preview and gathering selector useful before datapack/common tags
     * have synchronized, while still including modded blocks with conventional ore IDs.
     */
    private static List<Block> resolveOreBlocks() {
        List<Block> matches = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            String path = BuiltInRegistries.BLOCK.getKey(block).getPath().toLowerCase(Locale.ROOT);
            if (path.endsWith("_ore") || path.contains("_ore_")) {
                matches.add(block);
            }
        }
        return List.copyOf(matches);
    }

    public static List<Block> resolveTag(String tagName) {
        if (tagName == null || tagName.isBlank()) {
            return List.of();
        }

        String normalizedTag = tagName.trim().toLowerCase(Locale.ROOT);
        if (normalizedTag.endsWith(":") || normalizedTag.startsWith(":")) {
            return List.of();
        }

        try {
            Identifier identifier = Identifier.parse(normalizedTag);
            if (identifier.getPath().isBlank()) {
                return List.of();
            }
            TagKey<Block> tag = TagKey.create(Registries.BLOCK, identifier);
            List<Block> matches = new ArrayList<>();

            for (Block block : BuiltInRegistries.BLOCK) {
                if (block.defaultBlockState().is(tag)) {
                    matches.add(block);
                }
            }

            return List.copyOf(matches);
        } catch (RuntimeException exception) {
            return List.of();
        }
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT)
            .replace(' ', '_')
            .replace('-', '_')
            .replace(":", "");
    }
}
