package com.tato.potatocore.client.script;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Offline autocomplete catalog for ComputerCraft Lua and common SFM syntax. */
public final class ScriptCompletionCatalog {
    private static final List<String> LUA = List.of(
            "assert(", "bit32.", "colors.", "coroutine.", "error(", "fs.", "http.", "io.",
            "keys.", "math.", "os.", "pairs(", "peripheral.", "rednet.", "redstone.",
            "read(", "shell.", "string.", "table.", "textutils.", "term.", "turtle.",
            "type(", "write(", "print(", "sleep(", "parallel.", "window.", "vector.",
            "while ", "for ", "function ", "local ", "return ", "if ", "elseif ", "end");
    private static final List<String> SFM = List.of(
            "every ", "do", "end", "input ", "output ", "from ", "to ", "if ", "else",
            "for ", "while ", "forget ", "name ", "label ", "where ", "in ", "as ",
            "keep ", "exactly ", "limit ", "round_robin", "stack");

    private ScriptCompletionCatalog() {
    }

    public static List<String> find(ScriptLanguage language, String prefix) {
        String normalized = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> source = language == ScriptLanguage.LUA ? LUA : SFM;
        if (normalized.isBlank()) return List.copyOf(source.subList(0, Math.min(12, source.size())));
        List<String> results = new ArrayList<>();
        for (String candidate : source) if (candidate.toLowerCase(Locale.ROOT).startsWith(normalized)) results.add(candidate);
        return List.copyOf(results);
    }
}
