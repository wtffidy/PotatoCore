package com.tato.potatocore.client.gui;

import com.tato.potatocore.client.script.PastebinClient;
import com.tato.potatocore.client.script.ScriptEditorBuffer;
import com.tato.potatocore.client.script.ScriptCompletionCatalog;
import com.tato.potatocore.client.script.ScriptLanguage;
import com.tato.potatocore.client.script.ScriptLibrary;
import com.tato.potatocore.client.script.ScriptSyntaxHighlighter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.List;
import java.util.regex.Matcher;

/**
 * In-game editor for Super Factory Manager programs and ComputerCraft Lua scripts.
 */
public final class ScriptWorkbenchScreen extends Screen {
    private static final int LINE_HEIGHT = 10;
    private static final int GUTTER_WIDTH = 34;
    private final Screen parent;
    private final ScriptEditorBuffer document = new ScriptEditorBuffer();
    private ScriptLanguage language = ScriptLanguage.LUA;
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
    private EditBox findInput;
    private Button languageButton;
    private Button snippetButton;
    private String status = "Ready";
    private boolean busy;
    private List<String> completions = List.of();
    private int completionIndex;
    private int completionStart;


    public ScriptWorkbenchScreen(Screen parent) {
        super(Component.literal("PotatoCore | Script Workbench"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = Math.max(8, width / 2 - 310);
        int top = 8;
        int panelWidth = Math.min(620, width - 16);
        editorLeft = left + 12;
        editorTop = top + 126;
        editorWidth = panelWidth - 24;
        editorHeight = Math.max(72, height - 260);

        languageButton = addRenderableWidget(Button.builder(languageText(), button -> {
            language = language.next();
            button.setMessage(languageText());
            status = "Editing " + language.getDisplayName();
        }).bounds(left + 12, top + 6, 142, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Undo"), button -> undo())
                .bounds(left + 160, top + 6, 58, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Redo"), button -> redo())
                .bounds(left + 222, top + 6, 58, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Copy"), button -> copySelectionOrAll())
                .bounds(left + 284, top + 6, 58, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Paste"), button -> pasteCode())
                .bounds(left + 346, top + 6, 58, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Back"), button -> Minecraft.getInstance().setScreen(parent))
                .bounds(left + panelWidth - 96, top + 6, 84, 20).build());

        scriptNameInput = new EditBox(font, left + 12, top + 32, 160, 20, Component.literal("Script name"));
        scriptNameInput.setMaxLength(64);
        scriptNameInput.setValue("New script");
        addRenderableWidget(scriptNameInput);
        addRenderableWidget(Button.builder(Component.literal("Save file"), button -> saveScript())
                .bounds(left + 178, top + 32, 76, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Load file"), button -> loadScript())
                .bounds(left + 260, top + 32, 76, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Save snippet"), button -> saveSnippet())
                .bounds(left + 342, top + 32, 100, 20).build());
        snippetButton = addRenderableWidget(Button.builder(Component.literal("Browse snippets"), button ->
                Minecraft.getInstance().setScreen(new SnippetLibraryScreen(this)))
                .bounds(left + 448, top + 32, panelWidth - 460, 20).build());

        pasteInput = new EditBox(font, left + 12, top + 58, 160, 20, Component.literal("Pastebin URL or ID"));
        pasteInput.setMaxLength(256);
        addRenderableWidget(pasteInput);
        addRenderableWidget(Button.builder(Component.literal("Import"), button -> importPaste())
                .bounds(left + 178, top + 58, 68, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Export"), button -> exportPaste())
                .bounds(left + 252, top + 58, 68, 20).build());
        apiKeyInput = new EditBox(font, left + 326, top + 58, panelWidth - 338, 20,
                Component.literal("Pastebin developer API key (unlisted exports)"));
        apiKeyInput.setMaxLength(128);
        apiKeyInput.setHint(Component.literal("Pastebin API key | unlisted export"));
        try {
            apiKeyInput.setValue(ScriptLibrary.loadPastebinApiKey());
        } catch (IOException exception) {
            status = "Could not read Pastebin API key: " + exception.getMessage();
        }
        addRenderableWidget(apiKeyInput);

        findInput = new EditBox(font, left + 12, top + 84, 200, 20, Component.literal("Find text"));
        findInput.setMaxLength(128);
        addRenderableWidget(findInput);
        addRenderableWidget(Button.builder(Component.literal("Find next"), button -> findNext())
                .bounds(left + 218, top + 84, 82, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Select all"), button -> document.selectAll())
                .bounds(left + 306, top + 84, 82, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Clear"), button -> {
            document.setText("");
            firstVisibleLine = 0;
            status = "Editor cleared";
        }).bounds(left + 394, top + 84, 64, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Copy all"), button -> {
            Minecraft.getInstance().keyboardHandler.setClipboard(document.getText());
            status = "Copied entire script.";
        }).bounds(left + 464, top + 84, 76, 20).build());

        reloadSnippets();
        setFocused(null);
    }

    private Component languageText() {
        return Component.literal("Language: " + language.getDisplayName());
    }

    private Component snippetText() {
        return Component.literal(snippets.isEmpty() ? "No snippets saved" : "Load snippet " + (snippetIndex + 1) + "/" + snippets.size());
    }

    private void reloadSnippets() {
        try {
            snippets = ScriptLibrary.loadSnippets();
            snippetIndex = snippets.isEmpty() ? 0 : Math.min(snippetIndex, snippets.size() - 1);
            if (snippetButton != null) snippetButton.setMessage(snippetText());
        } catch (IOException exception) {
            status = "Could not load snippets: " + exception.getMessage();
        }
    }

    private void saveSnippet() {
        String name = scriptNameInput.getValue().trim();
        if (name.isEmpty() || document.length() == 0) {
            status = "Enter a name and some code before saving.";
            return;
        }
        try {
            ScriptLibrary.saveSnippet(new ScriptLibrary.Snippet(name, language, document.getText()));
            reloadSnippets();
            status = "Saved reusable snippet: " + name;
        } catch (IOException exception) {
            status = "Snippet save failed: " + exception.getMessage();
        }
    }

    private void insertNextSnippet() {
        if (snippets.isEmpty()) {
            status = "No snippets saved yet. Save a snippet with ${placeholder} values to make a template.";
            return;
        }
        ScriptLibrary.Snippet snippet = snippets.get(snippetIndex);
        snippetIndex = (snippetIndex + 1) % snippets.size();
        snippetButton.setMessage(snippetText());
        Matcher matcher = java.util.regex.Pattern.compile("\\$\\{([A-Za-z][A-Za-z0-9 _-]{0,31})}").matcher(snippet.code());
        if (matcher.find()) {
            Minecraft.getInstance().setScreen(new SnippetTemplateScreen(this, snippet));
            return;
        }
        insertTemplate(snippet.name(), snippet.language(), snippet.code());
    }

    public void insertTemplate(String name, ScriptLanguage templateLanguage, String templateCode) {
        language = templateLanguage;
        languageButton.setMessage(languageText());
        scriptNameInput.setValue(name);
        document.insert(templateCode);
        keepCursorVisible();
        status = "Inserted template: " + name;
    }

    private void saveScript() {
        try {
            java.nio.file.Path path = ScriptLibrary.saveScript(scriptNameInput.getValue(), language, document.getText());
            status = "Saved " + path.getFileName();
        } catch (IOException exception) {
            status = "Save failed: " + exception.getMessage();
        }
    }

    private void loadScript() {
        try {
            document.setText(ScriptLibrary.loadScript(scriptNameInput.getValue(), language));
            firstVisibleLine = 0;
            keepCursorVisible();
            status = "Loaded " + scriptNameInput.getValue() + "." + language.getId();
        } catch (IOException exception) {
            status = "Load failed: " + exception.getMessage();
        }
    }

    private void copySelectionOrAll() {
        String selected = document.getSelectedText();
        String value = selected.isEmpty() ? document.getText() : selected;
        Minecraft.getInstance().keyboardHandler.setClipboard(value);
        status = selected.isEmpty() ? "Copied entire script." : "Copied selection.";
    }

    private void pasteCode() {
        document.insert(Minecraft.getInstance().keyboardHandler.getClipboard());
        keepCursorVisible();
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
                    document.setText(result);
                    keepCursorVisible();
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
        status = "Uploading unlisted paste to Pastebin...";
        PastebinClient.exportPaste(apiKeyInput.getValue(), scriptNameInput.getValue(), document.getText(), language)
                .whenComplete((url, error) -> Minecraft.getInstance().execute(() -> {
                    busy = false;
                    if (error != null) {
                        status = rootMessage(error);
                        return;
                    }
                    pasteInput.setValue(url);
                    Minecraft.getInstance().keyboardHandler.setClipboard(url);
                    status = "Uploaded unlisted paste. URL copied to clipboard.";
                }));
    }

    private void refreshCompletions() {
        String text = document.getText();
        int cursor = document.getCursor();
        int start = cursor;
        while (start > 0) {
            char character = text.charAt(start - 1);
            if (!Character.isLetterOrDigit(character) && character != '_' && character != '.') break;
            start--;
        }
        completionStart = start;
        completions = ScriptCompletionCatalog.find(language, text.substring(start, cursor));
        completionIndex = 0;
        status = completions.isEmpty() ? "No suggestions for this prefix." : completions.size() + " suggestions. Tab accepts the selected entry.";
    }

    private void applyCompletion() {
        if (completions.isEmpty()) return;
        String completion = completions.get(completionIndex);
        int cursor = document.getCursor();
        document.moveCursor(cursor, false);
        document.moveCursor(completionStart, true);
        document.insert(completion);
        completions = List.of();
        keepCursorVisible();
        status = "Inserted " + completion;
    }

    private void findNext() {
        String query = findInput.getValue();
        if (query.isEmpty()) {
            status = "Enter text to search for.";
            return;
        }
        String text = document.getText();
        int start = document.getCursor();
        int found = text.indexOf(query, start);
        if (found < 0) found = text.indexOf(query);
        if (found < 0) {
            status = "Text not found: " + query;
            return;
        }
        document.moveCursor(found + query.length(), false);
        document.moveCursor(found, true);
        keepCursorVisible();
        status = "Found: " + query;
    }

    private void undo() {
        status = document.undo() ? "Undo" : "Nothing to undo.";
        keepCursorVisible();
    }

    private void redo() {
        status = document.redo() ? "Redo" : "Nothing to redo.";
        keepCursorVisible();
    }

    private static String rootMessage(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) cause = cause.getCause();
        return cause.getMessage() == null ? "Network operation failed." : cause.getMessage();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (super.keyPressed(keyCode, scanCode, modifiers)) return true;

        boolean control = hasControlDown();
        boolean shift = hasShiftDown();
        if (control && keyCode == GLFW.GLFW_KEY_SPACE) {
            refreshCompletions();
            return true;
        }
        if (!completions.isEmpty()) {
            if (keyCode == GLFW.GLFW_KEY_UP) { completionIndex = Math.max(0, completionIndex - 1); return true; }
            if (keyCode == GLFW.GLFW_KEY_DOWN) { completionIndex = Math.min(completions.size() - 1, completionIndex + 1); return true; }
            if (keyCode == GLFW.GLFW_KEY_TAB || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) { applyCompletion(); return true; }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) { completions = List.of(); return true; }
        }
        if (control) {
            if (keyCode == GLFW.GLFW_KEY_A) {
                document.selectAll();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_C) {
                copySelectionOrAll();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_X) {
                if (document.hasSelection()) {
                    Minecraft.getInstance().keyboardHandler.setClipboard(document.getSelectedText());
                    document.cutSelection();
                } else {
                    Minecraft.getInstance().keyboardHandler.setClipboard(document.getText());
                    document.setText("");
                }
                status = "Cut selection.";
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_V) {
                pasteCode();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_S) {
                saveScript();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_Z) {
                undo();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_Y) {
                redo();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_F) {
                setFocused(findInput);
                findInput.setFocused(true);
                return true;
            }
        }

        int cursor = document.getCursor();
        switch (keyCode) {
            case GLFW.GLFW_KEY_LEFT -> document.moveCursor(shift ? cursor - 1 : cursor - 1, shift);
            case GLFW.GLFW_KEY_RIGHT -> document.moveCursor(cursor + 1, shift);
            case GLFW.GLFW_KEY_HOME -> document.moveCursor(document.lineStart(cursor), shift);
            case GLFW.GLFW_KEY_END -> document.moveCursor(document.lineEnd(cursor), shift);
            case GLFW.GLFW_KEY_UP -> document.moveVertical(-1, shift);
            case GLFW.GLFW_KEY_DOWN -> document.moveVertical(1, shift);
            case GLFW.GLFW_KEY_BACKSPACE -> document.backspace();
            case GLFW.GLFW_KEY_DELETE -> document.delete();
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> document.insert("\n");
            case GLFW.GLFW_KEY_TAB -> document.insert("    ");
            case GLFW.GLFW_KEY_PAGE_UP -> firstVisibleLine = Math.max(0, firstVisibleLine - visibleLineCount());
            case GLFW.GLFW_KEY_PAGE_DOWN -> firstVisibleLine += visibleLineCount();
            default -> {
                return false;
            }
        }
        if (!completions.isEmpty()) refreshCompletions();
        keepCursorVisible();
        return true;
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        if (super.charTyped(character, modifiers)) return true;
        if (!Character.isISOControl(character) && !hasControlDown()) {
            document.insert(Character.toString(character));
            if (!completions.isEmpty()) refreshCompletions();
            keepCursorVisible();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button == 0 && mouseX >= editorLeft && mouseX <= editorLeft + editorWidth
                && mouseY >= editorTop && mouseY <= editorTop + editorHeight) {
            setFocused(null);
            int line = firstVisibleLine + Math.max(0, (int) ((mouseY - editorTop - 4) / LINE_HEIGHT));
            int index = indexAtMouse(line, (int) mouseX);
            document.moveCursor(index, hasShiftDown());
            return true;
        }
        return false;
    }

    private int indexAtMouse(int line, int mouseX) {
        int index = document.indexAtLineColumn(line, 0);
        int lineEnd = document.lineEnd(index);
        int x = editorLeft + GUTTER_WIDTH + 8;
        while (index < lineEnd) {
            int characterWidth = font.width(String.valueOf(document.getText().charAt(index)));
            if (mouseX < x + characterWidth / 2) break;
            x += characterWidth;
            index++;
        }
        return index;
    }

    private int visibleLineCount() {
        return Math.max(1, (editorHeight - 8) / LINE_HEIGHT);
    }

    private void keepCursorVisible() {
        int line = document.lineNumberAt(document.getCursor());
        if (line < firstVisibleLine) firstVisibleLine = line;
        if (line >= firstVisibleLine + visibleLineCount()) firstVisibleLine = line - visibleLineCount() + 1;
    }

    @Override
    public void renderBackground(GuiGraphics graphics) {
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = editorLeft - 12;
        graphics.fill(left, 4, left + editorWidth + 24, height - 8, 0xD9101827);
        graphics.fill(left, 4, left + editorWidth + 24, 7, 0xFFB77B36);
        super.render(graphics, mouseX, mouseY, partialTick);

        graphics.fill(editorLeft, editorTop, editorLeft + editorWidth, editorTop + editorHeight, 0xF5080D14);
        graphics.enableScissor(editorLeft, editorTop, editorLeft + editorWidth, editorTop + editorHeight);
        String[] lines = document.getText().split("\n", -1);
        int visible = visibleLineCount();
        int selectionStart = document.getSelectionStart();
        int selectionEnd = document.getSelectionEnd();
        int absoluteIndex = document.indexAtLineColumn(firstVisibleLine, 0);

        for (int visibleIndex = 0; visibleIndex < visible && firstVisibleLine + visibleIndex < lines.length; visibleIndex++) {
            int lineNumber = firstVisibleLine + visibleIndex;
            String line = lines[lineNumber];
            int y = editorTop + 4 + visibleIndex * LINE_HEIGHT;
            int lineStart = absoluteIndex;
            int lineEnd = lineStart + line.length();
            graphics.drawString(font, Integer.toString(lineNumber + 1), editorLeft + 4, y, 0xFF68798D, false);

            int selectedStart = Math.max(selectionStart, lineStart);
            int selectedEnd = Math.min(selectionEnd, lineEnd);
            if (selectedEnd > selectedStart) {
                String before = line.substring(0, selectedStart - lineStart);
                String selected = line.substring(selectedStart - lineStart, selectedEnd - lineStart);
                int x = editorLeft + GUTTER_WIDTH + 8 + font.width(before);
                graphics.fill(x, y - 1, x + font.width(selected), y + 9, 0xFF34516F);
            }

            Matcher matcher = ScriptSyntaxHighlighter.tokenize(line);
            int x = editorLeft + GUTTER_WIDTH + 8;
            while (matcher.find()) {
                String token = matcher.group();
                graphics.drawString(font, token, x, y, ScriptSyntaxHighlighter.colorFor(token, language), false);
                x += font.width(token);
            }

            absoluteIndex = lineEnd + 1;
        }

        int cursorLine = document.lineNumberAt(document.getCursor());
        if (cursorLine >= firstVisibleLine && cursorLine < firstVisibleLine + visible) {
            int lineStart = document.lineStart(document.getCursor());
            int columnEnd = document.getCursor();
            String linePrefix = document.getText().substring(lineStart, columnEnd);
            int cursorX = editorLeft + GUTTER_WIDTH + 8 + font.width(linePrefix);
            int cursorY = editorTop + 3 + (cursorLine - firstVisibleLine) * LINE_HEIGHT;
            graphics.fill(cursorX, cursorY, cursorX + 1, cursorY + 10, 0xFFFFD28A);
        }
        if (!completions.isEmpty()) {
            int popupY = Math.max(editorTop + 4, Math.min(editorTop + editorHeight - 66, editorTop + 4 + (document.lineNumberAt(document.getCursor()) - firstVisibleLine + 1) * LINE_HEIGHT));
            int popupX = editorLeft + GUTTER_WIDTH + 8;
            graphics.fill(popupX, popupY, popupX + 190, popupY + Math.min(6, completions.size()) * 11 + 4, 0xF0182638);
            for (int index = 0; index < Math.min(6, completions.size()); index++) graphics.drawString(font, completions.get(index), popupX + 5, popupY + 3 + index * 11, index == completionIndex ? 0xFFFFD28A : 0xFFE1E8F0, false);
        }
        graphics.disableScissor();

        graphics.drawString(font, language.getDisplayName() + " | " + document.length() + " characters | "
                + lines.length + " lines", editorLeft, editorTop + editorHeight + 6, 0xFFB9C7D6);
        graphics.drawString(font, busy ? "Working..." : status, editorLeft, height - 25, 0xFFF1D5A5);
        graphics.drawString(font, "Ctrl+Space autocomplete | Tab accept | Ctrl+A select | Ctrl+Z undo | Ctrl+S save",
                editorLeft, height - 13, 0xFF8496AA);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
