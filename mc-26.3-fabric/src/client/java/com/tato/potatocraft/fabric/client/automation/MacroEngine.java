package com.tato.potatocraft.fabric.client.automation;


import com.tato.potatocraft.fabric.client.BaritoneFeatureController;
import com.tato.potatocraft.fabric.client.survival.SurvivalController;
import com.tato.potatocraft.fabric.client.survival.ThreatHandlingController;
import com.tato.potatocraft.fabric.client.ClientConfig;
import com.tato.potatocraft.fabric.client.MovementController;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MacroEngine {
    private static final int MAX_STEPS = 128;
    private static final int MIN_DELAY_MS = 50;
    private static final int MAX_DELAY_MS = 60000;

    private static List<MacroStep> steps = List.of();
    private static int currentStep;
    private static long nextStepAt;
    private static long activeHoldUntil;
    private static KeyMapping activeHoldKey;
    private static String activeHoldAction;
    private static boolean running;

    private MacroEngine() {
    }

    public static boolean start() {
        stop();
        List<MacroStep> parsedSteps = parse(ClientConfig.macroSequence);
        if (parsedSteps.isEmpty()) {
            return false;
        }
        steps = parsedSteps;
        currentStep = 0;
        nextStepAt = 0L;
        running = true;
        return true;
    }

    public static void tick(Minecraft minecraft, long now) {
        if (!running) {
            return;
        }

        if (minecraft == null || minecraft.player == null || minecraft.level == null
            || minecraft.gui.screen() != null || minecraft.isPaused()
            || ThreatHandlingController.hasCurrentThreat()
            || ThreatHandlingController.isRetreating()
            || SurvivalController.isCriticalHealthMode()
            || SurvivalController.isAutoEatingActive()
            || BaritoneFeatureController.isAutoEatingActive()) {
            stop();
            return;
        }

        if (activeHoldKey != null || activeHoldAction != null) {
            if (now < activeHoldUntil) {
                return;
            }

            releaseActiveHold();
        }

        if (now < nextStepAt) {
            return;
        }

        if (currentStep >= steps.size()) {
            if (!ClientConfig.loopMacro) {
                stop();
                return;
            }

            currentStep = 0;
        }

        MacroStep step = steps.get(currentStep++);
        startStep(minecraft, step, now);
    }

    public static void stop() {
        releaseActiveHold();
        running = false;
        currentStep = 0;
        nextStepAt = 0L;
        activeHoldUntil = 0L;
        steps = List.of();
    }

    public static boolean isRunning() {
        return running;
    }

    private static void startStep(Minecraft minecraft, MacroStep step, long now) {
        KeyMapping holdKey = getHoldKey(minecraft, step.action());

        if (holdKey != null) {
            holdKey.setDown(true);
            activeHoldKey = holdKey;
            activeHoldUntil = now + step.durationMs();
            nextStepAt = activeHoldUntil;
            return;
        }

        if (step.action().equals("SPRINT")) {
            MovementController.setMacroSprint(true);
            activeHoldAction = "SPRINT";
            activeHoldUntil = now + step.durationMs();
            nextStepAt = activeHoldUntil;
            return;
        }

        if (step.action().equals("SNEAK")) {
            MovementController.setMacroSneak(true);
            activeHoldAction = "SNEAK";
            activeHoldUntil = now + step.durationMs();
            nextStepAt = activeHoldUntil;
            return;
        }

        executeTap(minecraft, step.action());
        nextStepAt = now + step.durationMs();
    }

    private static void releaseActiveHold() {
        if (activeHoldKey != null) {
            activeHoldKey.setDown(false);
            activeHoldKey = null;
        }

        if ("SPRINT".equals(activeHoldAction)) {
            MovementController.setMacroSprint(false);
        } else if ("SNEAK".equals(activeHoldAction)) {
            MovementController.setMacroSneak(false);
        }

        activeHoldAction = null;
        activeHoldUntil = 0L;
    }

    private static List<MacroStep> parse(String sequence) {
        if (sequence == null || sequence.isBlank()) {
            return List.of();
        }

        List<MacroStep> parsed = new ArrayList<>();
        String[] entries = sequence.split(",");

        for (String entry : entries) {
            if (parsed.size() >= MAX_STEPS) {
                break;
            }

            String[] parts = entry.trim().split(":", 2);
            if (parts.length != 2) {
                continue;
            }

            String action = parts[0].trim().toUpperCase(Locale.ROOT);
            if (!isSupportedAction(action)) {
                continue;
            }

            try {
                int duration = Integer.parseInt(parts[1].trim());
                parsed.add(new MacroStep(action, Math.max(MIN_DELAY_MS, Math.min(MAX_DELAY_MS, duration))));
            } catch (NumberFormatException ignored) {
                // Ignore malformed steps.
            }
        }

        return List.copyOf(parsed);
    }

    private static boolean isSupportedAction(String action) {
        return switch (action) {
            case "ATTACK", "USE", "JUMP", "FORWARD", "BACK", "LEFT", "RIGHT",
                "SPRINT", "SNEAK", "DROP", "OFFHAND", "WAIT" -> true;
            default -> false;
        };
    }

    private static KeyMapping getHoldKey(Minecraft minecraft, String action) {
        return switch (action) {
            case "JUMP" -> minecraft.options.keyJump;
            case "FORWARD" -> minecraft.options.keyUp;
            case "BACK" -> minecraft.options.keyDown;
            case "LEFT" -> minecraft.options.keyLeft;
            case "RIGHT" -> minecraft.options.keyRight;
            default -> null;
        };
    }

    private static void executeTap(Minecraft minecraft, String action) {
        KeyMapping mapping = switch (action) {
            case "ATTACK" -> minecraft.options.keyAttack;
            case "USE" -> minecraft.options.keyUse;
            case "DROP" -> minecraft.options.keyDrop;
            case "OFFHAND" -> minecraft.options.keySwapOffhand;
            default -> null;
        };

        if (mapping != null) {
            KeyMapping.click(KeyMappingHelper.getBoundKeyOf(mapping));
        }
    }

    private record MacroStep(String action, int durationMs) {
    }
}
