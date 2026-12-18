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

import java.awt.event.ActionEvent;
import java.util.function.UnaryOperator;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import jsyntaxpane.SyntaxDocument;

/**
 * Small text edits, one class configured by {@code Action.name.Mode}: {@code move-up}, {@code move-down},
 * {@code join}, {@code sort}, {@code trim}, {@code tabs-to-spaces}, {@code spaces-to-tabs}, {@code final-newline}.
 * The first four work on the selected lines; the others on the selected lines, or the whole document if nothing
 * is selected.
 */
public class TextEditAction extends DefaultSyntaxAction {

    private String mode = "";

    public TextEditAction() {
        super("TEXT_EDIT");
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    @Override
    public void actionPerformed(JTextComponent target, SyntaxDocument sdoc, int dot, ActionEvent e) {
        try {
            switch (mode) {
                case "move-up" -> move(target, -1);
                case "move-down" -> move(target, 1);
                case "join" -> join(target);
                case "sort" -> lines(target, false, TextEdits::sortLines);
                case "trim" -> lines(target, true, TextEdits::trimTrailing);
                case "tabs-to-spaces" -> lines(target, true, t -> TextEdits.tabsToSpaces(t, ActionUtils.getTabSize(target)));
                case "spaces-to-tabs" -> lines(target, true, t -> TextEdits.spacesToTabs(t, ActionUtils.getTabSize(target)));
                case "final-newline" -> TextEdits.cleanUp(target.getDocument(), false, true);
                default -> throw new IllegalStateException("Unknown mode: " + mode);
            }
        } catch (BadLocationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Start of the first and end (after its \n) of the last selected line; a selection ending at a line start excludes that line. */
    private static int[] range(JTextComponent t) {
        Element root = t.getDocument().getDefaultRootElement();
        int s = t.getSelectionStart();
        int e = t.getSelectionEnd();
        int last = e > s ? e - 1 : e;
        return new int[] {root.getElement(root.getElementIndex(s)).getStartOffset(),
            Math.min(t.getDocument().getLength(), root.getElement(root.getElementIndex(last)).getEndOffset())};
    }

    private static void replace(JTextComponent t, int start, int end, String text, int selStart, int selEnd)
            throws BadLocationException {
        if (t.getDocument() instanceof SyntaxDocument sd) {
            sd.replace(start, end - start, text, null);
        } else {
            t.getDocument().remove(start, end - start);
            t.getDocument().insertString(start, text, null);
        }
        t.select(selStart, selEnd);
    }

    private void lines(JTextComponent t, boolean wholeIfNoSelection, UnaryOperator<String> op) throws BadLocationException {
        int[] r = t.getSelectionStart() == t.getSelectionEnd() && wholeIfNoSelection
                ? new int[] {0, t.getDocument().getLength()} : range(t);
        int caret = t.getCaretPosition();
        boolean whole = t.getSelectionStart() == t.getSelectionEnd();
        String old = t.getDocument().getText(r[0], r[1] - r[0]);
        String text = op.apply(old);
        if (!text.equals(old)) {
            replace(t, r[0], r[1], text, whole ? Math.min(caret, r[0] + text.length()) : r[0], whole ? Math.min(caret, r[0] + text.length()) : r[0] + text.length());
        }
    }

    private void join(JTextComponent t) throws BadLocationException {
        Element root = t.getDocument().getDefaultRootElement();
        int[] r = range(t);
        // nothing selected: join this line with the next
        if (t.getSelectionStart() == t.getSelectionEnd()) {
            int i = root.getElementIndex(r[0]);
            if (i + 1 >= root.getElementCount()) {
                return;
            }
            r[1] = Math.min(t.getDocument().getLength(), root.getElement(i + 1).getEndOffset());
        }
        String old = t.getDocument().getText(r[0], r[1] - r[0]);
        String text = TextEdits.joinLines(old);
        int caret = r[0] + TextEdits.joinLines(old.split("\n", -1)[0]).length();
        replace(t, r[0], r[1], text, caret, caret);
    }

    private void move(JTextComponent t, int dir) throws BadLocationException {
        Element root = t.getDocument().getDefaultRootElement();
        int[] r = range(t);
        int first = root.getElementIndex(r[0]);
        int count = root.getElementCount();
        int neighbour = dir < 0 ? first - 1 : root.getElementIndex(Math.max(r[0], r[1] - 1)) + 1;
        if (neighbour < 0 || neighbour >= count) {
            return;
        }
        Element n = root.getElement(neighbour);
        int ns = n.getStartOffset();
        int ne = Math.min(t.getDocument().getLength(), n.getEndOffset());
        int selS = t.getSelectionStart() - r[0];
        int selE = t.getSelectionEnd() - r[0];
        int lo = Math.min(r[0], ns);
        int hi = Math.max(r[1], ne);
        String block = strip(t.getDocument().getText(r[0], r[1] - r[0]));
        String other = strip(t.getDocument().getText(ns, ne - ns));
        boolean endsWithNewline = t.getDocument().getText(hi - 1, 1).equals("\n");
        String text = (dir < 0 ? block + "\n" + other : other + "\n" + block) + (endsWithNewline ? "\n" : "");
        int blockStart = dir < 0 ? lo : lo + other.length() + 1;
        replace(t, lo, hi, text, blockStart + selS, blockStart + selE);
    }

    private static String strip(String s) {
        return s.endsWith("\n") ? s.substring(0, s.length() - 1) : s;
    }
}
