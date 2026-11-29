package com.tato.potatocore.client.script;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Small editor document with cursor selection and bounded undo/redo history.
 */
public final class ScriptEditorBuffer {
    private static final int MAX_LENGTH = 100000;
    private static final int HISTORY_LIMIT = 100;

    private final StringBuilder text = new StringBuilder();
    private final Deque<Snapshot> undo = new ArrayDeque<>();
    private final Deque<Snapshot> redo = new ArrayDeque<>();
    private int cursor;
    private int anchor;

    public String getText() {
        return text.toString();
    }

    public int length() {
        return text.length();
    }

    public int getCursor() {
        return cursor;
    }

    public int getSelectionStart() {
        return Math.min(cursor, anchor);
    }

    public int getSelectionEnd() {
        return Math.max(cursor, anchor);
    }

    public boolean hasSelection() {
        return cursor != anchor;
    }

    public void setCursor(int position, boolean extendSelection) {
        cursor = clamp(position);
        if (!extendSelection) anchor = cursor;
    }

    public void selectAll() {
        anchor = 0;
        cursor = text.length();
    }

    public void moveCursor(int position, boolean extendSelection) {
        setCursor(position, extendSelection);
    }

    public void insert(String value) {
        if (value == null || value.isEmpty()) return;
        String normalized = value.replace("\r\n", "\n").replace('\r', '\n');
        int selectedLength = getSelectionEnd() - getSelectionStart();
        int available = MAX_LENGTH - (text.length() - selectedLength);
        if (available <= 0) return;

        String insertion = normalized.substring(0, Math.min(available, normalized.length()));
        saveUndo();
        deleteSelectionInternal();
        text.insert(cursor, insertion);
        cursor += insertion.length();
        anchor = cursor;
    }

    public void backspace() {
        if (hasSelection()) {
            saveUndo();
            deleteSelectionInternal();
            return;
        }
        if (cursor == 0) return;
        saveUndo();
        text.deleteCharAt(--cursor);
        anchor = cursor;
    }

    public void delete() {
        if (hasSelection()) {
            saveUndo();
            deleteSelectionInternal();
            return;
        }
        if (cursor >= text.length()) return;
        saveUndo();
        text.deleteCharAt(cursor);
        anchor = cursor;
    }

    public void setText(String value) {
        saveUndo();
        text.setLength(0);
        if (value != null) text.append(value, 0, Math.min(value.length(), MAX_LENGTH));
        cursor = text.length();
        anchor = cursor;
    }

    public void cutSelection() {
        if (!hasSelection()) return;
        saveUndo();
        deleteSelectionInternal();
    }

    public String getSelectedText() {
        return hasSelection() ? text.substring(getSelectionStart(), getSelectionEnd()) : "";
    }

    public boolean undo() {
        if (undo.isEmpty()) return false;
        redo.push(snapshot());
        restore(undo.pop());
        return true;
    }

    public boolean redo() {
        if (redo.isEmpty()) return false;
        undo.push(snapshot());
        restore(redo.pop());
        return true;
    }

    public int lineStart(int position) {
        int index = Math.min(clamp(position), text.length()) - 1;
        while (index >= 0 && text.charAt(index) != '\n') index--;
        return index + 1;
    }

    public int lineEnd(int position) {
        int index = clamp(position);
        while (index < text.length() && text.charAt(index) != '\n') index++;
        return index;
    }

    public int lineNumberAt(int position) {
        int line = 0;
        for (int index = 0; index < clamp(position); index++) {
            if (text.charAt(index) == '\n') line++;
        }
        return line;
    }

    public int indexAtLineColumn(int targetLine, int targetColumn) {
        int line = 0;
        int index = 0;
        while (index < text.length() && line < targetLine) {
            if (text.charAt(index++) == '\n') line++;
        }
        int column = 0;
        while (index < text.length() && text.charAt(index) != '\n' && column < targetColumn) {
            index++;
            column++;
        }
        return index;
    }

    public void moveVertical(int direction, boolean extendSelection) {
        int start = lineStart(cursor);
        int column = cursor - start;
        int target;
        if (direction < 0) {
            if (start == 0) return;
            int previousEnd = start - 1;
            target = Math.min(lineStart(previousEnd) + column, previousEnd);
        } else {
            int end = lineEnd(cursor);
            if (end >= text.length()) return;
            int nextStart = end + 1;
            target = Math.min(nextStart + column, lineEnd(nextStart));
        }
        setCursor(target, extendSelection);
    }

    private void saveUndo() {
        undo.push(snapshot());
        while (undo.size() > HISTORY_LIMIT) undo.removeLast();
        redo.clear();
    }

    private Snapshot snapshot() {
        return new Snapshot(text.toString(), cursor, anchor);
    }

    private void restore(Snapshot snapshot) {
        text.setLength(0);
        text.append(snapshot.text());
        cursor = clamp(snapshot.cursor());
        anchor = clamp(snapshot.anchor());
    }

    private void deleteSelectionInternal() {
        int start = getSelectionStart();
        int end = getSelectionEnd();
        text.delete(start, end);
        cursor = start;
        anchor = start;
    }

    private int clamp(int position) {
        return Math.max(0, Math.min(position, text.length()));
    }

    private record Snapshot(String text, int cursor, int anchor) {
    }
}
