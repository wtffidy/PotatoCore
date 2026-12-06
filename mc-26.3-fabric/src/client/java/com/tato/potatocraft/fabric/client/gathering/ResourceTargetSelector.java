package com.tato.potatocraft.fabric.client.gathering;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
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

    private static List<Block> resolveSingle(String value) {
        if (value.startsWith("#")) {
            return resolveTag(value.substring(1));
        }
        if (value.startsWith("c:")) {
            List<Block> matches = resolveTag(value);
            if (!matches.isEmpty() || !value.equals("c:ores")) {
                return matches;
            }

            // Common tags may not be synchronized by vanilla servers. Fall back to the vanilla ore tag.
            return resolveTag("minecraft:ores");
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
