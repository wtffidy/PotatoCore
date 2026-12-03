package com.tato.potatocraft.fabric.client;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Resolves human-readable block names, registry IDs, and block tags for gathering tasks. */
public final class ResourceTargetSelector {
    private ResourceTargetSelector() {
    }

    public static List<Block> resolve(String selector) {
        if (selector == null || selector.isBlank()) {
            return List.of();
        }

        String value = selector.trim();
        if (value.startsWith("#")) {
            return resolveTag(value.substring(1));
        }
        if (value.startsWith("c:")) {
            return resolveTag(value);
        }

        if (value.contains(":")) {
            try {
                Identifier identifier = Identifier.parse(value);
                if (!BuiltInRegistries.BLOCK.containsKey(identifier)) {
                    return List.of();
                }
                return List.of(BuiltInRegistries.BLOCK.get(identifier));
            } catch (IllegalArgumentException exception) {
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

        try {
            Identifier identifier = Identifier.parse(tagName.trim());
            TagKey<Block> tag = TagKey.create(Registries.BLOCK, identifier);
            List<Block> matches = new ArrayList<>();

            for (Block block : BuiltInRegistries.BLOCK) {
                if (block.defaultBlockState().is(tag)) {
                    matches.add(block);
                }
            }

            return List.copyOf(matches);
        } catch (IllegalArgumentException exception) {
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
