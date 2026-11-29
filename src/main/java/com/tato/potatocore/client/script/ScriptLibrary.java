package com.tato.potatocore.client.script;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stores reusable SFM and ComputerCraft snippets in the user's config folder.
 */
public final class ScriptLibrary {
    private static final Path DIRECTORY = FMLPaths.CONFIGDIR.get().resolve("potatocore");
    private static final Path SNIPPETS_FILE = DIRECTORY.resolve("script-snippets.json");
    private static final Path SCRIPTS_DIRECTORY = DIRECTORY.resolve("scripts");
    private static final Path PASTEBIN_KEY_FILE = DIRECTORY.resolve("pastebin-api-key.txt");

    private ScriptLibrary() {
    }

    public record Snippet(String name, ScriptLanguage language, String code, String category) {
        public Snippet(String name, ScriptLanguage language, String code) {
            this(name, language, code, inferCategory(name, code));
        }
    }

    public static List<Snippet> loadSnippets() throws IOException {
        if (!Files.exists(SNIPPETS_FILE)) {
            return builtInSnippets();
        }

        JsonElement root = JsonParser.parseString(Files.readString(SNIPPETS_FILE, StandardCharsets.UTF_8));
        if (!root.isJsonArray()) {
            return builtInSnippets();
        }

        Map<String, Snippet> snippetsByKey = new LinkedHashMap<>();
        for (Snippet snippet : builtInSnippets()) snippetsByKey.put(snippet.language().getId() + ":" + snippet.name().toLowerCase(java.util.Locale.ROOT), snippet);
        for (JsonElement element : root.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                continue;
            }

            JsonObject object = element.getAsJsonObject();
            String name = getString(object, "name");
            String language = getString(object, "language");
            String code = getString(object, "code");
            String category = getString(object, "category");
            if (name.isBlank() || code.isEmpty()) {
                continue;
            }

            Snippet snippet = new Snippet(name, ScriptLanguage.fromId(language), code, category.isBlank() ? inferCategory(name, code) : category);
            snippetsByKey.put(snippet.language().getId() + ":" + snippet.name().toLowerCase(java.util.Locale.ROOT), snippet);
        }

        return new ArrayList<>(snippetsByKey.values());
    }

    public static void saveSnippet(Snippet snippet) throws IOException {
        List<Snippet> snippets = loadSnippets();
        snippets.removeIf(existing -> existing.name().equalsIgnoreCase(snippet.name())
                && existing.language() == snippet.language());
        snippets.add(snippet);

        JsonArray array = new JsonArray();
        for (Snippet entry : snippets) {
            JsonObject object = new JsonObject();
            object.addProperty("name", entry.name());
            object.addProperty("language", entry.language().getId());
            object.addProperty("code", entry.code());
            object.addProperty("category", entry.category());
            array.add(object);
        }

        Files.createDirectories(DIRECTORY);
        Files.writeString(SNIPPETS_FILE, array.toString(), StandardCharsets.UTF_8);
    }

    public static Path saveScript(String name, ScriptLanguage language, String code) throws IOException {
        String safeName = sanitizeFileName(name);
        if (safeName.isBlank()) throw new IOException("Enter a valid script name.");
        Files.createDirectories(SCRIPTS_DIRECTORY);
        Path file = SCRIPTS_DIRECTORY.resolve(safeName + "." + language.getId()).normalize();
        if (!file.getParent().equals(SCRIPTS_DIRECTORY.normalize())) throw new IOException("Invalid script name.");
        Files.writeString(file, code, StandardCharsets.UTF_8);
        return file;
    }

    public static String loadScript(String name, ScriptLanguage language) throws IOException {
        String safeName = sanitizeFileName(name);
        if (safeName.isBlank()) throw new IOException("Enter a valid script name.");
        Path file = SCRIPTS_DIRECTORY.resolve(safeName + "." + language.getId()).normalize();
        if (!file.getParent().equals(SCRIPTS_DIRECTORY.normalize())) throw new IOException("Invalid script name.");
        if (!Files.exists(file)) throw new IOException("No saved script named " + safeName + ".");
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    public static String loadPastebinApiKey() throws IOException {
        if (!Files.exists(PASTEBIN_KEY_FILE)) {
            return "";
        }
        return Files.readString(PASTEBIN_KEY_FILE, StandardCharsets.UTF_8).trim();
    }

    public static void savePastebinApiKey(String apiKey) throws IOException {
        Files.createDirectories(DIRECTORY);
        Files.writeString(PASTEBIN_KEY_FILE, apiKey.trim(), StandardCharsets.UTF_8);
    }

    private static List<Snippet> builtInSnippets() {
        return new ArrayList<>(List.of(
                new Snippet("Basic item transfer", ScriptLanguage.SFM,
                        "NAME \"Basic item transfer\"\n\nEVERY 20 TICKS DO\n    INPUT FROM ${source}\n    OUTPUT TO ${destination}\nEND", "Inventory"),
                new Snippet("Retain item stock", ScriptLanguage.SFM,
                        "NAME \"Retain item stock\"\n\nEVERY 20 TICKS DO\n    INPUT RETAIN 16 iron_ingot FROM ${source}\n    OUTPUT TO ${destination}\nEND", "Inventory"),
                new Snippet("Fluid transfer", ScriptLanguage.SFM,
                        "NAME \"Fluid transfer\"\n\nEVERY 20 TICKS DO\n    INPUT fluid:minecraft:water FROM ${source} BOTTOM SIDE\n    OUTPUT fluid:*:* TO ${destination} TOP SIDE\nEND", "Fluids"),
                new Snippet("Peripheral inventory listing", ScriptLanguage.LUA,
                        "local inventory = peripheral.wrap(\"left\")\nif inventory then\n    for slot, item in pairs(inventory.list()) do\n        print(slot, item.name, item.count)\n    end\nend", "Peripherals"),
                new Snippet("Monitor status panel", ScriptLanguage.LUA,
                        "local monitor = peripheral.find(\"monitor\")\nif monitor then\n    monitor.setTextScale(1)\n    monitor.clear()\n    monitor.setCursorPos(1, 1)\n    monitor.write(\"PotatoCore status\")\nend", "Peripherals")
        ));
    }

    private static String inferCategory(String name, String code) {
        String searchable = (name + " " + code).toLowerCase(java.util.Locale.ROOT);
        if (searchable.contains("monitor") || searchable.contains("peripheral")) return "Peripherals";
        if (searchable.contains("redstone")) return "Redstone";
        if (searchable.contains("inventory") || searchable.contains("item") || searchable.contains("craft")) return "Inventory";
        if (searchable.contains("network") || searchable.contains("modem") || searchable.contains("rednet")) return "Networking";
        if (searchable.contains("mana") || searchable.contains("botania")) return "Automation";
        return "General";
    }

    private static String sanitizeFileName(String name) {
        if (name == null) return "";
        return name.trim().replaceAll("[^A-Za-z0-9 _.-]", "_").replaceAll("\\s+", "_");
    }

    private static String getString(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }
}
