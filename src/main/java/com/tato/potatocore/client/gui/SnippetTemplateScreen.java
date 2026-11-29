package com.tato.potatocore.client.gui;

import com.tato.potatocore.client.script.ScriptLibrary;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Collects values for ${placeholder} tokens in a saved snippet template.
 */
public final class SnippetTemplateScreen extends Screen {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Za-z][A-Za-z0-9 _-]{0,31})}");
    private final Screen parent;
    private final ScriptLibrary.Snippet snippet;
    private final List<String> placeholders = new ArrayList<>();
    private final List<EditBox> inputs = new ArrayList<>();

    public SnippetTemplateScreen(Screen parent, ScriptLibrary.Snippet snippet) {
        super(Component.literal("Configure snippet template"));
        this.parent = parent;
        this.snippet = snippet;
        Matcher matcher = PLACEHOLDER.matcher(snippet.code());
        Set<String> unique = new LinkedHashSet<>();
        while (matcher.find()) unique.add(matcher.group(1));
        placeholders.addAll(unique);
    }

    @Override
    protected void init() {
        int panelWidth = Math.min(360, width - 24);
        int left = (width - panelWidth) / 2;
        int top = Math.max(16, (height - (placeholders.size() * 34 + 74)) / 2);
        for (int index = 0; index < placeholders.size(); index++) {
            String placeholder = placeholders.get(index);
            EditBox input = new EditBox(font, left + 12, top + 30 + index * 34, panelWidth - 24, 20,
                    Component.literal(placeholder));
            input.setMaxLength(256);
            input.setValue("");
            inputs.add(addRenderableWidget(input));
        }

        addRenderableWidget(Button.builder(Component.literal("Insert template"), button -> apply())
                .bounds(left + 12, top + 40 + placeholders.size() * 34, 150, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), button -> Minecraft.getInstance().setScreen(parent))
                .bounds(left + panelWidth - 102, top + 40 + placeholders.size() * 34, 90, 20).build());
        if (!inputs.isEmpty()) setFocused(inputs.get(0));
    }

    private void apply() {
        String code = snippet.code();
        for (int index = 0; index < placeholders.size(); index++) {
            code = code.replace("${" + placeholders.get(index) + "}", inputs.get(index).getValue());
        }
        if (parent instanceof ScriptWorkbenchScreen workbench) {
            workbench.insertTemplate(snippet.name(), snippet.language(), code);
        }
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public void renderBackground(GuiGraphics graphics) {
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        int panelWidth = Math.min(360, width - 24);
        int panelHeight = placeholders.size() * 34 + 78;
        int left = (width - panelWidth) / 2;
        int top = (height - panelHeight) / 2;
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xF0101827);
        graphics.fill(left, top, left + panelWidth, top + 3, 0xFFB77B36);
        graphics.drawCenteredString(font, snippet.name(), width / 2, top + 10, 0xFFF1D5A5);
        if (placeholders.isEmpty()) {
            graphics.drawCenteredString(font, "No template values to configure.", width / 2, top + 32, 0xFFE1E8F0);
        } else {
            for (int index = 0; index < placeholders.size(); index++) {
                graphics.drawString(font, placeholders.get(index), left + 12, top + 20 + index * 34, 0xFFB9C7D6);
            }
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
