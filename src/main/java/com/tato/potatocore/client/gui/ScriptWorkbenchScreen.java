package com.tato.potatocore.client.gui;

import com.tato.potatocore.client.script.PastebinClient;
import com.tato.potatocore.client.script.ScriptLanguage;
import com.tato.potatocore.client.script.ScriptLibrary;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.List;

/**
 * Lightweight in-game editor for SFM programs and ComputerCraft Lua scripts.
 */
public final class ScriptWorkbenchScreen extends Screen {
    private static final int EDITOR_MAX_LENGTH = 100000;
    private static final int LINE_HEIGHT = 10;

    private final Screen parent;
    private final StringBuilder code = new StringBuilder();
    private ScriptLanguage language = ScriptLanguage.LUA;
    private int cursor;
    private int firstVisibleLine;
    private int editorLeft;
    private int editorTop;
    private int editorWidth;
    private int editorHeight;
    private int snippetIndex;
    private List<ScriptLibrary.Snippet> snippets = List.of();
    private EditBox scriptNameInput;
    private EditBox pasteInput;
    private EditBox apiKeyInput;
    private Button languageButton;
    private Button snippetButton;
    private String status = "Ready";
    private boolean busy;

    public ScriptWorkbenchScreen(Screen parent) {
        super(Component.literal("PotatoCore | Script Workbench"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = Math.max(8, width / 2 - 300);
        int top = 12;
        int panelWidth = Math.min(600, width - 16);
        editorLeft = left + 12;
        editorTop = top + 100;
        editorWidth = panelWidth - 24;
        editorHeight = Math.max(100, height - 238);

        languageButton = addRenderableWidget(Button.builder(languageText(), button -> {
            language = language.next();
            button.setMessage(languageText());
            status = "Editing " + language.getDisplayName();
        }).bounds(left + 12, top + 8, 142, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Copy all"), button -> copyCode())
                .bounds(left + 160, top + 8, 88, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Paste"), button -> pasteCode())
                .bounds(left + 254, top + 8, 76, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Clear"), button -> {
            code.setLength(0);
            cursor = 0;
            status = "Editor cleared";
        }).bounds(left + 336, top + 8, 76, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Back"), button -> Minecraft.getInstance().setScreen(parent))
                .bounds(left + panelWidth - 96, top + 8, 84, 20).build());

        scriptNameInput = new EditBox(font, left + 12, top + 38, 180, 20, Component.literal("Script / snippet name"));
        scriptNameInput.setMaxLength(64);
        scriptNameInput.setValue("New script");
        addRenderableWidget(scriptNameInput);

        addRenderableWidget(Button.builder(Component.literal("Save snippet"), button -> saveSnippet())
                .bounds(left + 198, top + 38, 104, 20).build());
        snippetButton = addRenderableWidget(Button.builder(snippetText(), button -> insertNextSnippet())
                .bounds(left + 308, top + 38, 132, 20).build());

        pasteInput = new EditBox(font, left + 12, top + 66, 180, 20, Component.literal("Pastebin URL or ID"));
        pasteInput.setMaxLength(256);
        addRenderableWidget(pasteInput);
        addRenderableWidget(Button.builder(Component.literal("Import"), button -> importPaste())
                .bounds(left + 198, top + 66, 76, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Export"), button -> exportPaste())
                .bounds(left + 280, top + 66, 76, 20).build());

        apiKeyInput = new EditBox(font, left + 362, top + 66, panelWidth - 374, 20,
                Component.literal("Pastebin developer API key"));
        apiKeyInput.setMaxLength(128);
        try {
            apiKeyInput.setValue(ScriptLibrary.loadPastebinApiKey());
        } catch (IOException exception) {
            status = "Could not read Pastebin API key: " + exception.getMessage();
        }
        addRenderableWidget(apiKeyInput);

        reloadSnippets();
        setFocused(null);
    }

    private Component languageText() {
        return Component.literal("Language: " + language.getDisplayName());
    }

    private Component snippetText() {
        return Component.literal(snippets.isEmpty() ? "No saved snippets" : "Insert snippet (" + (snippetIndex + 1) + "/" + snippets.size() + ")");
    }

    private void reloadSnippets() {
        try {
            snippets = ScriptLibrary.loadSnippets();
            snippetIndex = snippets.isEmpty() ? 0 : Math.min(snippetIndex, snippets.size() - 1);
            if (snippetButton != null) {
                snippetButton.setMessage(snippetText());
            }
        } catch (IOException exception) {
            status = "Could not load snippets: " + exception.getMessage();
        }
    }

    private void saveSnippet() {
        String name = scriptNameInput.getValue().trim();
        if (name.isEmpty() || code.isEmpty()) {
            status = "Enter a name and some code before saving.";
            return;
        }

        try {
            ScriptLibrary.saveSnippet(new ScriptLibrary.Snippet(name, language, code.toString()));
            reloadSnippets();
            status = "Saved snippet: " + name;
        } catch (IOException exception) {
            status = "Snippet save failed: " + exception.getMessage();
        }
    }

    private void insertNextSnippet() {
        if (snippets.isEmpty()) {
            status = "No snippets saved yet.";
            return;
        }

        ScriptLibrary.Snippet snippet = snippets.get(snippetIndex);
        language = snippet.language();
        code.setLength(0);
        code.append(snippet.code());
        cursor = code.length();
        scriptNameInput.setValue(snippet.name());
        languageButton.setMessage(languageText());
        status = "Loaded snippet: " + snippet.name();
        snippetIndex = (snippetIndex + 1) % snippets.size();
        snippetButton.setMessage(snippetText());
    }

    private void copyCode() {
        Minecraft.getInstance().keyboardHandler.setClipboard(code.toString());
        status = "Copied " + code.length() + " characters.";
    }

    private void pasteCode() {
        insertText(Minecraft.getInstance().keyboardHandler.getClipboard());
        status = "Pasted from clipboard.";
    }

    private void importPaste() {
        if (busy) return;
        busy = true;
        status = "Importing from Pastebin...";
        PastebinClient.importPaste(pasteInput.getValue()).whenComplete((result, error) ->
                Minecraft.getInstance().execute(() -> {
                    busy = false;
                    if (error != null) {
                        status = rootMessage(error);
                        return;
                    }
                    code.setLength(0);
                    code.append(result);
                    cursor = code.length();
                    status = "Imported " + result.length() + " characters.";
                }));
    }

    private void exportPaste() {
        if (busy) return;
        try {
            ScriptLibrary.savePastebinApiKey(apiKeyInput.getValue());
        } catch (IOException exception) {
            status = "Could not save API key: " + exception.getMessage();
            return;
        }

        busy = true;
        status = "Uploading to Pastebin...";
        PastebinClient.exportPaste(apiKeyInput.getValue(), scriptNameInput.getValue(), code.toString(), language)
                .whenComplete((url, error) -> Minecraft.getInstance().execute(() -> {
                    busy = false;
                    if (error != null) {
                        status = rootMessage(error);
                        return;
                    }
                    pasteInput.setValue(url);
                    Minecraft.getInstance().keyboardHandler.setClipboard(url);
                    status = "Uploaded. URL copied to clipboard.";
                }));
    }

    private static String rootMessage(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage() == null ? "Network operation failed." : cause.getMessage();
    }

    private void insertText(String value) {
        if (value == null || value.isEmpty() || code.length() >= EDITOR_MAX_LENGTH) return;
        String normalized = value.replace("\r\n", "\n").replace('\r', '\n');
        int available = EDITOR_MAX_LENGTH - code.length();
        String insertion = normalized.substring(0, Math.min(available, normalized.length()));
        code.insert(cursor, insertion);
        cursor += insertion.length();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (super.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }

        if (hasControlDown()) {
            if (keyCode == GLFW.GLFW_KEY_A) {
                cursor = code.length();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_C) {
                copyCode();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_V) {
                pasteCode();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_X) {
                copyCode();
                code.setLength(0);
                cursor = 0;
                status = "Cut editor contents.";
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_S) {
                saveSnippet();
                return true;
            }
        }

        switch (keyCode) {
            case GLFW.GLFW_KEY_LEFT -> cursor = Math.max(0, cursor - 1);
            case GLFW.GLFW_KEY_RIGHT -> cursor = Math.min(code.length(), cursor + 1);
            case GLFW.GLFW_KEY_HOME -> cursor = lineStart(cursor);
            case GLFW.GLFW_KEY_END -> cursor = lineEnd(cursor);
            case GLFW.GLFW_KEY_UP -> moveVertical(-1);
            case GLFW.GLFW_KEY_DOWN -> moveVertical(1);
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (cursor > 0) code.deleteCharAt(--cursor);
            }
            case GLFW.GLFW_KEY_DELETE -> {
                if (cursor < code.length()) code.deleteCharAt(cursor);
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> insertText("\n");
            case GLFW.GLFW_KEY_TAB -> insertText("    ");
            case GLFW.GLFW_KEY_PAGE_UP -> firstVisibleLine = Math.max(0, firstVisibleLine - visibleLineCount());
            case GLFW.GLFW_KEY_PAGE_DOWN -> firstVisibleLine += visibleLineCount();
            default -> {
                return false;
            }
        }
        keepCursorVisible();
        return true;
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        if (super.charTyped(character, modifiers)) {
            return true;
        }
        if (!Character.isISOControl(character) && !hasControlDown()) {
            insertText(Character.toString(character));
            keepCursorVisible();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button == 0 && mouseX >= editorLeft && mouseX <= editorLeft + editorWidth
                && mouseY >= editorTop && mouseY <= editorTop + editorHeight) {
            setFocused(null);
            int targetLine = firstVisibleLine + Math.max(0, (int) ((mouseY - editorTop - 4) / LINE_HEIGHT));
            int targetColumn = Math.max(0, (int) ((mouseX - editorLeft - 42) / 6));
            cursor = indexAt(targetLine, targetColumn);
            return true;
        }
        return false;
    }

    private int indexAt(int targetLine, int targetColumn) {
        int line = 0;
        int index = 0;
        while (index < code.length() && line < targetLine) {
            if (code.charAt(index++) == '\n') line++;
        }
        int column = 0;
        while (index < code.length() && code.charAt(index) != '\n' && column < targetColumn) {
            index++;
            column++;
        }
        return index;
    }

    private int lineStart(int index) {
        int start = Math.min(index, code.length()) - 1;
        while (start >= 0 && code.charAt(start) != '\n') start--;
        return start + 1;
    }

    private int lineEnd(int index) {
        int end = Math.min(index, code.length());
        while (end < code.length() && code.charAt(end) != '\n') end++;
        return end;
    }

    private void moveVertical(int direction) {
        int start = lineStart(cursor);
        int column = cursor - start;
        if (direction < 0) {
            if (start == 0) return;
            int previousEnd = start - 1;
            int previousStart = lineStart(previousEnd);
            cursor = Math.min(previousStart + column, previousEnd);
        } else {
            int end = lineEnd(cursor);
            if (end >= code.length()) return;
            int nextStart = end + 1;
            cursor = Math.min(nextStart + column, lineEnd(nextStart));
        }
    }

    private int visibleLineCount() {
        return Math.max(1, (editorHeight - 8) / LINE_HEIGHT);
    }

    private void keepCursorVisible() {
        int currentLine = 0;
        for (int i = 0; i < cursor; i++) {
            if (code.charAt(i) == '\n') currentLine++;
        }
        if (currentLine < firstVisibleLine) firstVisibleLine = currentLine;
        if (currentLine >= firstVisibleLine + visibleLineCount()) {
            firstVisibleLine = currentLine - visibleLineCount() + 1;
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics) {
        // Keep the world visible behind the workbench.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = editorLeft - 12;
        int top = 8;
        graphics.fill(left, top, left + editorWidth + 24, height - 12, 0xD9101827);
        graphics.fill(left, top, left + editorWidth + 24, top + 3, 0xFFB77B36);
        super.render(graphics, mouseX, mouseY, partialTick);

        graphics.fill(editorLeft, editorTop, editorLeft + editorWidth, editorTop + editorHeight, 0xF5080D14);
        graphics.enableScissor(editorLeft, editorTop, editorLeft + editorWidth, editorTop + editorHeight);
        String[] lines = code.toString().split("\n", -1);
        int visible = visibleLineCount();
        for (int i = 0; i < visible && firstVisibleLine + i < lines.length; i++) {
            int lineNumber = firstVisibleLine + i;
            int y = editorTop + 4 + i * LINE_HEIGHT;
            graphics.drawString(font, Integer.toString(lineNumber + 1), editorLeft + 5, y, 0xFF68798D, false);
            graphics.drawString(font, lines[lineNumber], editorLeft + 42, y, 0xFFE1E8F0, false);
        }

        int line = 0;
        int column = 0;
        for (int i = 0; i < cursor; i++) {
            if (code.charAt(i) == '\n') {
                line++;
                column = 0;
            } else {
                column++;
            }
        }
        if (line >= firstVisibleLine && line < firstVisibleLine + visible) {
            int cursorX = editorLeft + 42 + column * 6;
            int cursorY = editorTop + 3 + (line - firstVisibleLine) * LINE_HEIGHT;
            graphics.fill(cursorX, cursorY, cursorX + 1, cursorY + 10, 0xFFFFD28A);
        }
        graphics.disableScissor();

        graphics.drawString(font, language.getDisplayName() + "  |  " + code.length() + " characters",
                editorLeft, editorTop + editorHeight + 7, 0xFFB9C7D6);
        graphics.drawString(font, busy ? "Working..." : status, editorLeft, height - 23, 0xFFF1D5A5);
        graphics.drawString(font, "Ctrl+A select all  Ctrl+C copy  Ctrl+V paste  Ctrl+S save snippet  Tab inserts spaces",
                editorLeft, height - 11, 0xFF8496AA);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
