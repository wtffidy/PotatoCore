package com.tato.potatocore.client.gui;

import com.tato.potatocore.client.script.ScriptLanguage;
import com.tato.potatocore.client.script.ScriptLibrary;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Searchable, language-filtered browser for locally saved script snippets. */
public final class SnippetLibraryScreen extends Screen {
    private final ScriptWorkbenchScreen parent;
    private final List<ScriptLibrary.Snippet> snippets = new ArrayList<>();
    private final List<Button> entries = new ArrayList<>();
    private EditBox search;
    private ScriptLanguage filter = ScriptLanguage.LUA;
    private String status = "Choose a snippet to insert it into the editor.";

    public SnippetLibraryScreen(ScriptWorkbenchScreen parent) {
        super(Component.literal("PotatoCore | Snippet Library"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int panelWidth = Math.min(520, width - 20);
        int left = (width - panelWidth) / 2;
        int top = 18;
        search = addRenderableWidget(new EditBox(font, left + 12, top + 24, panelWidth - 150, 20, Component.literal("Search snippets")));
        search.setMaxLength(80);
        addRenderableWidget(Button.builder(languageText(), button -> {
            filter = filter.next();
            button.setMessage(languageText());
            refreshEntries();
        }).bounds(left + panelWidth - 130, top + 24, 118, 20).build());
        for (int index = 0; index < 8; index++) {
            final int entryIndex = index;
            Button entry = Button.builder(Component.empty(), button -> insert(entryIndex))
                    .bounds(left + 12, top + 54 + index * 25, panelWidth - 24, 22).build();
            entries.add(addRenderableWidget(entry));
        }
        addRenderableWidget(Button.builder(Component.literal("Back"), button -> Minecraft.getInstance().setScreen(parent))
                .bounds(left + panelWidth - 92, top + 54 + 8 * 25, 80, 20).build());
        try {
            snippets.addAll(ScriptLibrary.loadSnippets());
        } catch (IOException exception) {
            status = "Could not load snippets: " + exception.getMessage();
        }
        refreshEntries();
        setFocused(search);
    }

    private Component languageText() {
        return Component.literal("Language: " + filter.getDisplayName());
    }

    private List<ScriptLibrary.Snippet> filtered() {
        String query = search.getValue().trim().toLowerCase(Locale.ROOT);
        return snippets.stream()
                .filter(snippet -> snippet.language() == filter)
                .filter(snippet -> query.isEmpty() || (snippet.name() + " " + snippet.category() + " " + snippet.code())
                        .toLowerCase(Locale.ROOT).contains(query))
                .toList();
    }

    private void refreshEntries() {
        List<ScriptLibrary.Snippet> matches = filtered();
        for (int index = 0; index < entries.size(); index++) {
            Button button = entries.get(index);
            if (index < matches.size()) {
                ScriptLibrary.Snippet snippet = matches.get(index);
                button.setMessage(Component.literal(snippet.name() + "  [" + snippet.category() + "]"));
                button.visible = true;
                button.active = true;
            } else {
                button.visible = false;
                button.active = false;
            }
        }
        status = matches.size() + " matching snippet(s). Search includes names, categories and code.";
    }

    private void insert(int index) {
        List<ScriptLibrary.Snippet> matches = filtered();
        if (index >= matches.size()) return;
        ScriptLibrary.Snippet snippet = matches.get(index);
        Minecraft.getInstance().setScreen(parent);
        if (snippet.code().contains("${")) {
            Minecraft.getInstance().setScreen(new SnippetTemplateScreen(parent, snippet));
        } else {
            parent.insertTemplate(snippet.name(), snippet.language(), snippet.code());
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics) {
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        refreshEntries();
        int panelWidth = Math.min(520, width - 20);
        int panelHeight = 54 + 8 * 25 + 54;
        int left = (width - panelWidth) / 2;
        int top = (height - panelHeight) / 2;
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xF0101827);
        graphics.fill(left, top, left + panelWidth, top + 3, 0xFFB77B36);
        graphics.drawCenteredString(font, "SNIPPET LIBRARY", width / 2, top + 9, 0xFFF1D5A5);
        graphics.drawString(font, status, left + 12, top + panelHeight - 15, 0xFFB9C7D6);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (super.keyPressed(keyCode, scanCode, modifiers)) return true;
        if (keyCode == 256) {
            Minecraft.getInstance().setScreen(parent);
            return true;
        }
        return false;
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        boolean handled = super.charTyped(character, modifiers);
        if (handled) refreshEntries();
        return handled;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
