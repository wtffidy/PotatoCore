package com.tato.potatocore.client.script;

public enum ScriptLanguage {
    SFM("SFM", "sfm"),
    LUA("ComputerCraft Lua", "lua");

    private final String displayName;
    private final String id;

    ScriptLanguage(String displayName, String id) {
        this.displayName = displayName;
        this.id = id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getId() {
        return id;
    }

    public ScriptLanguage next() {
        return this == SFM ? LUA : SFM;
    }

    public static ScriptLanguage fromId(String id) {
        return "sfm".equalsIgnoreCase(id) ? SFM : LUA;
    }
}
