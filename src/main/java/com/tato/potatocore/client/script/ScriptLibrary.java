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

/**
 * Stores reusable SFM and ComputerCraft snippets in the user's config folder.
 */
public final class ScriptLibrary {
    private static final Path DIRECTORY = FMLPaths.CONFIGDIR.get().resolve("potatocore");
    private static final Path SNIPPETS_FILE = DIRECTORY.resolve("script-snippets.json");
    private static final Path PASTEBIN_KEY_FILE = DIRECTORY.resolve("pastebin-api-key.txt");

    private ScriptLibrary() {
    }

    public record Snippet(String name, ScriptLanguage language, String code) {
    }

    public static List<Snippet> loadSnippets() throws IOException {
        if (!Files.exists(SNIPPETS_FILE)) {
            return new ArrayList<>();
        }

        JsonElement root = JsonParser.parseString(Files.readString(SNIPPETS_FILE, StandardCharsets.UTF_8));
        if (!root.isJsonArray()) {
            return new ArrayList<>();
        }

        List<Snippet> snippets = new ArrayList<>();
        for (JsonElement element : root.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                continue;
            }

            JsonObject object = element.getAsJsonObject();
            String name = getString(object, "name");
            String language = getString(object, "language");
            String code = getString(object, "code");
            if (name.isBlank() || code.isEmpty()) {
                continue;
            }

            snippets.add(new Snippet(name, ScriptLanguage.fromId(language), code));
        }

        return snippets;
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
            array.add(object);
        }

        Files.createDirectories(DIRECTORY);
        Files.writeString(SNIPPETS_FILE, array.toString(), StandardCharsets.UTF_8);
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

    private static String getString(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }
}
