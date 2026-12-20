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

    /** Remembers the caret, so that {@link #back} can return to it. */
    @SuppressWarnings("unchecked")
    public static void remember(JEditorPane editor) {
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
        int length = editor.getDocument().getLength();
        editor.setCaretPosition(Math.min(start, length));
        editor.moveCaretPosition(Math.min(end, length));
        scrollTo(editor, start);
        editor.requestFocusInWindow();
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
