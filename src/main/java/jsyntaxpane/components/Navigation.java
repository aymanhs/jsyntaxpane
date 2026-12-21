/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.util.ArrayDeque;
import java.util.Deque;
import javax.swing.JEditorPane;

/** Moving the caret to a place and coming back: the history of the jumps made with go to definition. */
public final class Navigation {
    private static final String HISTORY = "jsyntaxpane.navigation.history";
    private static final int LIMIT = 50;

    private Navigation() {}

    /**
     * Remembers and returns to places for editors that belong together, such as the tabs of a workspace, so that
     * back can return to another file. Install it on each editor with {@link #setHistory}.
     */
    public interface History {
        /** Remembers the place the editor is at. */
        void remember(JEditorPane editor);

        /** Goes back to the last remembered place (it may be in another editor); false if there is none. */
        boolean back(JEditorPane editor);
    }

    private static final String SHARED = "jsyntaxpane.navigation.shared";

    /** Uses the history for the editor instead of its own; null goes back to its own. */
    public static void setHistory(JEditorPane editor, History history) {
        editor.putClientProperty(SHARED, history);
    }

    /** Remembers the caret, so that {@link #back} can return to it. */
    @SuppressWarnings("unchecked")
    public static void remember(JEditorPane editor) {
        if (editor.getClientProperty(SHARED) instanceof History shared) {
            shared.remember(editor);
            return;
        }
        Deque<Integer> history = (Deque<Integer>) editor.getClientProperty(HISTORY);
        if (history == null) {
            history = new ArrayDeque<>();
            editor.putClientProperty(HISTORY, history);
        }
        int at = editor.getCaretPosition();
        if (history.isEmpty() || history.peek() != at) {
            history.push(at);
            while (history.size() > LIMIT) {
                history.removeLast();
            }
        }
    }

    /** Moves the caret back to the last remembered place; false if there is none. */
    @SuppressWarnings("unchecked")
    public static boolean back(JEditorPane editor) {
        if (editor.getClientProperty(SHARED) instanceof History shared) {
            return shared.back(editor);
        }
        Deque<Integer> history = (Deque<Integer>) editor.getClientProperty(HISTORY);
        if (history == null || history.isEmpty()) {
            return false;
        }
        int at = Math.min(history.pop(), editor.getDocument().getLength());
        editor.setCaretPosition(at);
        scrollTo(editor, at);
        return true;
    }

    /** Remembers the caret, then selects {@code start..end} and scrolls to it. */
    public static void jump(JEditorPane editor, int start, int end) {
        remember(editor);
        select(editor, start, end);
    }

    /** Selects {@code start..end}, scrolls to it and gives the editor the focus, without remembering anything. */
    public static void select(JEditorPane editor, int start, int end) {
        int length = editor.getDocument().getLength();
        editor.setCaretPosition(Math.min(start, length));
        editor.moveCaretPosition(Math.min(end, length));
        scrollTo(editor, start);
        editor.requestFocusInWindow();
    }

    /** Moves the caret to the offset and scrolls to it, without remembering anything. */
    public static void moveTo(JEditorPane editor, int offset) {
        int at = Math.min(Math.max(0, offset), editor.getDocument().getLength());
        editor.setCaretPosition(at);
        scrollTo(editor, at);
    }

    private static void scrollTo(JEditorPane editor, int offset) {
        try {
            java.awt.geom.Rectangle2D view = editor.modelToView2D(offset);
            if (view != null) { // null while the editor is not laid out
                editor.scrollRectToVisible(view.getBounds());
            }
        } catch (javax.swing.text.BadLocationException ex) {
            // the offset is gone: stay where we are
        }
    }
}
