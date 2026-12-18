/*
 * Copyright 2008 Ayman Al-Sairafi ayman.alsairafi@gmail.com
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License
 *       at http://www.apache.org/licenses/LICENSE-2.0
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package jsyntaxpane.actions;

import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;
import javax.swing.event.CaretListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.JTextComponent;
import jsyntaxpane.actions.gui.CompletionPopup;

/**
 * Tab-stops of an expanded template. The placeholders ({@code #{p:default}}) become stops: the first one is
 * selected, Tab moves to the next (Shift+Tab back), and Tab after the last one moves the caret to the end of the
 * snippet. Placeholders with the same non-empty default text are mirrors: typing in the first one fills the others.
 * Esc, or moving the caret out of the snippet, ends the session.
 */
final class SnippetSession {

    private static final String PROPERTY = "jsyntaxpane.snippet";

    private final JTextComponent editor;
    /** Tab stops in order; each {start, end}. */
    private final List<int[]> stops = new ArrayList<>();
    /** Mirrors: {start, end, index of the stop they copy}. */
    private final List<int[]> mirrors = new ArrayList<>();
    /** Where the caret goes after the last stop: {pos, pos}. */
    private final int[] end = new int[2];
    private int current = -1;
    private int[] syncing;
    private boolean ended;

    private final KeyAdapter keys = new KeyAdapter() {
        @Override
        public void keyPressed(KeyEvent e) {
            if (e.isControlDown() || e.isAltDown() || e.isMetaDown() || CompletionPopup.isShowing(editor)) {
                return;
            }
            if (e.getKeyCode() == KeyEvent.VK_TAB) {
                if (e.isShiftDown()) {
                    goTo(Math.max(0, current - 1));
                } else if (current + 1 < stops.size()) {
                    goTo(current + 1);
                } else {
                    editor.setCaretPosition(end[0]);
                    end();
                }
                e.consume();
            } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                end();
                e.consume();
            }
        }
    };
    private final DocumentListener docListener = new DocumentListener() {
        @Override
        public void insertUpdate(DocumentEvent e) {
            int o = e.getOffset(), n = e.getLength();
            boolean inActive = current >= 0 && o >= stops.get(current)[0] && o <= stops.get(current)[1];
            for (int[] r : all()) {
                if (r == end) {
                    if (o <= r[0]) {
                        r[0] += n;
                        r[1] += n;
                    }
                } else if (r == active() || r == syncing) {
                    if (o < r[0]) {
                        r[0] += n;
                    }
                    if (o <= r[1]) {
                        r[1] += n;
                    }
                } else if (o <= r[0]) {
                    r[0] += n;
                    r[1] += n;
                } else if (o < r[1]) {
                    r[1] += n;
                }
            }
            if (inActive) {
                sync();
            }
        }

        @Override
        public void removeUpdate(DocumentEvent e) {
            int o = e.getOffset(), n = e.getLength();
            for (int[] r : all()) {
                r[0] = shrink(r[0], o, n);
                r[1] = shrink(r[1], o, n);
            }
            if (current >= 0) {
                sync();
            }
        }

        @Override
        public void changedUpdate(DocumentEvent e) {
        }
    };
    private final CaretListener caretListener;

    private SnippetSession(JTextComponent editor) {
        this.editor = editor;
        this.caretListener = e -> SwingUtilities.invokeLater(() -> {
            if (!ended && syncing == null) {
                int dot = editor.getCaretPosition();
                if (dot < firstStart() || dot > end[0]) {
                    end();
                }
            }
        });
    }

    /**
     * Starts tab-stops for a template just inserted at {@code base}.
     *
     * @param base         document offset of the start of the inserted text
     * @param length       length of the inserted text
     * @param placeholders {start, end} of each placeholder, relative to {@code base}, in order
     * @param names        their default texts
     */
    static void start(JTextComponent editor, int base, int length, List<int[]> placeholders, List<String> names) {
        if (editor.getClientProperty(PROPERTY) instanceof SnippetSession previous) {
            previous.end();
        }
        if (placeholders.isEmpty()) {
            return;
        }
        SnippetSession s = new SnippetSession(editor);
        for (int i = 0; i < placeholders.size(); i++) {
            int[] r = {base + placeholders.get(i)[0], base + placeholders.get(i)[1]};
            int twin = names.get(i).isEmpty() ? -1 : s.stopNamed(names, placeholders, i);
            if (twin >= 0) {
                s.mirrors.add(new int[] {r[0], r[1], twin});
            } else {
                s.stops.add(r);
            }
        }
        s.end[0] = s.end[1] = base + length;
        editor.putClientProperty(PROPERTY, s);
        editor.addKeyListener(s.keys);
        editor.getDocument().addDocumentListener(s.docListener);
        editor.addCaretListener(s.caretListener);
        s.goTo(0);
    }

    /** Index in {@link #stops} of an earlier placeholder with the same default text, or -1. */
    private int stopNamed(List<String> names, List<int[]> placeholders, int i) {
        int stopIndex = 0;
        for (int j = 0; j < i; j++) {
            if (names.get(j).equals(names.get(i)) && isStop(names, j)) {
                return stopIndex;
            }
            if (isStop(names, j)) {
                stopIndex++;
            }
        }
        return -1;
    }

    /** True if placeholder j became a stop (it is empty, or the first with its text). */
    private static boolean isStop(List<String> names, int j) {
        return names.get(j).isEmpty() || !names.subList(0, j).contains(names.get(j));
    }

    private int[] active() {
        return current >= 0 ? stops.get(current) : null;
    }

    private List<int[]> all() {
        List<int[]> l = new ArrayList<>(stops);
        l.addAll(mirrors);
        l.add(end);
        return l;
    }

    private int firstStart() {
        int min = end[0];
        for (int[] r : all()) {
            min = Math.min(min, r[0]);
        }
        return min;
    }

    private static int shrink(int pos, int o, int n) {
        if (pos >= o + n) {
            return pos - n;
        }
        return Math.min(pos, o) == pos ? pos : o;
    }

    private void goTo(int i) {
        current = i;
        int[] r = stops.get(i);
        if (r[0] == r[1]) {
            editor.setCaretPosition(r[0]);
        } else {
            editor.select(r[0], r[1]);
        }
    }

    /** Copies the text of the active stop into its mirrors (after the current edit completes). */
    private void sync() {
        if (mirrors.isEmpty()) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            if (ended || current < 0 || syncing != null) {
                return;
            }
            int[] src = stops.get(current);
            try {
                String text = editor.getDocument().getText(src[0], src[1] - src[0]);
                for (int[] m : new ArrayList<>(mirrors)) {
                    if (m[2] == current && !text.equals(editor.getDocument().getText(m[0], m[1] - m[0]))) {
                        syncing = m;
                        int caret = editor.getCaretPosition();
                        ((javax.swing.text.AbstractDocument) editor.getDocument()).replace(m[0], m[1] - m[0], text, null);
                        syncing = null;
                        if (editor.getCaretPosition() != caret) {
                            editor.setCaretPosition(Math.min(caret, editor.getDocument().getLength()));
                        }
                    }
                }
            } catch (BadLocationException ex) {
                end();
            } finally {
                syncing = null;
            }
        });
    }

    private void end() {
        if (ended) {
            return;
        }
        ended = true;
        editor.removeKeyListener(keys);
        editor.getDocument().removeDocumentListener(docListener);
        editor.removeCaretListener(caretListener);
        if (editor.getClientProperty(PROPERTY) == this) {
            editor.putClientProperty(PROPERTY, null);
        }
    }
}
