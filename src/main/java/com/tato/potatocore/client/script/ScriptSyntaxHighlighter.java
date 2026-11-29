package com.tato.potatocore.client.script;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lightweight lexical highlighting for Lua and SFM without runtime dependencies.
 */
public final class ScriptSyntaxHighlighter {
    private static final Pattern TOKEN_PATTERN = Pattern.compile(
            "--.*$|//.*$|#[^\\n]*|\\\"(?:\\\\.|[^\\\"\\\\])*\\\"|'(?:\\\\.|[^'\\\\])*'|\\b\\d+(?:\\.\\d+)?\\b|[A-Za-z_][A-Za-z0-9_]*|[^A-Za-z0-9_]+");
    private static final Set<String> LUA_KEYWORDS = Set.of(
            "and", "break", "do", "else", "elseif", "end", "false", "for", "function", "if",
            "in", "local", "nil", "not", "or", "repeat", "return", "then", "true", "until", "while");
    private static final Set<String> SFM_KEYWORDS = Set.of(
            "every", "redstone", "pulse", "do", "end", "input", "output", "from", "to", "if", "then", "else",
            "forget", "name", "has", "overall", "some", "one", "lone", "not", "and", "or", "gt", "lt",
            "eq", "ge", "le", "retain", "each", "except", "with", "without", "tag", "round", "robin",
            "by", "label", "block", "top", "bottom", "north", "east", "south", "west", "side", "left",
            "right", "front", "back", "slots", "slot", "empty", "in", "ticks", "tick", "seconds", "second");

    private ScriptSyntaxHighlighter() {
    }

    public static int colorFor(String token, ScriptLanguage language) {
        if (token.isEmpty()) return 0xFFE1E8F0;
        if (token.startsWith("--") || token.startsWith("//") || token.startsWith("#")) return 0xFF78966F;
        if (token.startsWith("\"") || token.startsWith("'")) return 0xFFCE9B75;
        if (Character.isDigit(token.charAt(0))) return 0xFFB69BE0;
        if (Character.isLetter(token.charAt(0)) || token.charAt(0) == '_') {
            String keyword = token.toLowerCase(Locale.ROOT);
            if (language == ScriptLanguage.LUA && LUA_KEYWORDS.contains(keyword)) return 0xFF78BCE8;
            if (language == ScriptLanguage.SFM && SFM_KEYWORDS.contains(keyword)) return 0xFF78BCE8;
            if (language == ScriptLanguage.LUA && token.startsWith("os")) return 0xFFE0BD79;
            return 0xFFE1E8F0;
        }
        return 0xFF9BAABD;
    }

    public static Matcher tokenize(String line) {
        return TOKEN_PATTERN.matcher(line);
    }
}
