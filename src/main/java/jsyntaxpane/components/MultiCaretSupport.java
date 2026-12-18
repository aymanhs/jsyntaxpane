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
package jsyntaxpane.components;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.Action;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.event.CaretEvent;
import javax.swing.event.CaretListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Highlighter;
import javax.swing.text.JTextComponent;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.util.Configuration;

/**
 * A deliberately small multiple-caret and block-selection feature.
 *
 * <ul>
 * <li>Alt+click adds a caret; Alt+drag selects a rectangular block (one caret
 *     per line, each with a selection when the block has width).</li>
 * <li>Typing, Backspace and Delete are applied at every caret, as one undo step.
 *     Copy and Cut work on the block (one line per caret).</li>
 * <li>Anything else (arrow keys, Enter, paste, a plain click, any other edit)
 *     goes back to a single caret first, and then behaves as usual. Esc does
 *     the same.</li>
 * </ul>
 * Input methods and accessibility only see the primary (real) caret.
 * Configuration: {@code MultiCaret.Enabled} (default true).
 */
public final class MultiCaretSupport implements KeyListener, CaretListener, DocumentListener, PropertyChangeListener {
    private static final Logger LOG = Logger.getLogger(MultiCaretSupport.class.getName());

    /** A selection range; start == end is a plain caret. */
    private record Range(int start, int end) {
        boolean isEmpty() {
            return start == end;
        }
    }

    private final JEditorPane pane;
    /** The additional carets; the primary one is the editor's own caret. */
    private List<Range> extras = new ArrayList<>();
    private Document document;
    private Object highlight;
    private Highlighter highlighter;
    /** True while this class itself moves the caret or edits the document. */
    private boolean busy;
    // state of an Alt gesture (press .. release)
    private boolean gesture;
    private boolean dragged;
    private Point2D anchor;
    private Range beforePrimary;
    private List<Range> beforeExtras;

    private final MouseListener preMouse = new MouseListener() {
        @Override
        public void mousePressed(MouseEvent e) {
            if (isAltGesture(e)) {
                gesture = true;
                dragged = false;
                anchor = e.getPoint();
                beforePrimary = primary();
                beforeExtras = new ArrayList<>(extras);
            }
        }

        @Override
        public void mouseReleased(MouseEvent e) {
        }

        @Override
        public void mouseClicked(MouseEvent e) {
        }

        @Override
        public void mouseEntered(MouseEvent e) {
        }

        @Override
        public void mouseExited(MouseEvent e) {
        }
    };

    private final MouseListener postMouse = new MouseListener() {
        @Override
        public void mouseReleased(MouseEvent e) {
            if (gesture) {
                gesture = false;
                if (!dragged) {
                    // Alt+click: keep what was there and add the previous caret
                    List<Range> all = new ArrayList<>(beforeExtras);
                    all.add(beforePrimary);
                    setExtras(without(all, primary()));
                }
            }
        }

        @Override
        public void mousePressed(MouseEvent e) {
        }

        @Override
        public void mouseClicked(MouseEvent e) {
        }

        @Override
        public void mouseEntered(MouseEvent e) {
        }

        @Override
        public void mouseExited(MouseEvent e) {
        }
    };

    private final MouseMotionListener postMotion = new MouseMotionListener() {
        @Override
        public void mouseDragged(MouseEvent e) {
            if (gesture) {
                dragged = true;
                selectBlock(anchor, e.getPoint());
            }
        }

        @Override
        public void mouseMoved(MouseEvent e) {
        }
    };

    private MultiCaretSupport(JEditorPane pane) {
        this.pane = pane;
    }

    /** Installs multiple-caret support on the editor unless disabled in the configuration. */
    public static void install(JEditorPane pane, Configuration config) {
        if (!config.getBoolean("MultiCaret.Enabled", true)) {
            return;
        }
        MultiCaretSupport support = new MultiCaretSupport(pane);
        pane.addKeyListener(support);
        pane.addCaretListener(support);
        pane.addPropertyChangeListener(support);
        support.attachDocument();
        support.orderMouseListeners();
        support.wrapClipboardActions();
    }

    /** Removes everything {@link #install} added (the kit clears the action map itself). */
    public static void deinstall(JEditorPane pane) {
        for (java.awt.event.KeyListener l : pane.getKeyListeners()) {
            if (l instanceof MultiCaretSupport support) {
                support.dispose();
            }
        }
    }

    private void dispose() {
        clear();
        pane.removeKeyListener(this);
        pane.removeCaretListener(this);
        pane.removePropertyChangeListener(this);
        pane.removeMouseListener(preMouse);
        pane.removeMouseListener(postMouse);
        pane.removeMouseMotionListener(postMotion);
        if (document != null) {
            document.removeDocumentListener(this);
        }
    }

    // ---- listener plumbing -------------------------------------------------

    /**
     * Swing's caret is itself the mouse listener that moves the caret. Our
     * listeners must run just before and just after it: before, to remember the
     * caret an Alt+click is about to move; after, to undo what it did to the selection.
     */
    private void orderMouseListeners() {
        pane.removeMouseListener(preMouse);
        pane.removeMouseListener(postMouse);
        pane.removeMouseMotionListener(postMotion);
        Object caret = pane.getCaret();
        if (caret instanceof MouseListener ml) {
            pane.removeMouseListener(ml);
            pane.addMouseListener(preMouse);
            pane.addMouseListener(ml);
            pane.addMouseListener(postMouse);
        } else {
            pane.addMouseListener(preMouse);
            pane.addMouseListener(postMouse);
        }
        if (caret instanceof MouseMotionListener mml) {
            pane.removeMouseMotionListener(mml);
            pane.addMouseMotionListener(mml);
        }
        pane.addMouseMotionListener(postMotion);
    }

    private void attachDocument() {
        if (document != null) {
            document.removeDocumentListener(this);
        }
        document = pane.getDocument();
        document.addDocumentListener(this);
    }

    @Override
    public void propertyChange(PropertyChangeEvent e) {
        switch (e.getPropertyName()) {
            case "document" -> {
                clear();
                attachDocument();
            }
            case "caret" -> orderMouseListeners();
            default -> {
            }
        }
    }

    @Override
    public void caretUpdate(CaretEvent e) {
        if (!busy && !gesture && !extras.isEmpty()) {
            clear();
        }
    }

    @Override
    public void insertUpdate(DocumentEvent e) {
        documentChanged();
    }

    @Override
    public void removeUpdate(DocumentEvent e) {
        documentChanged();
    }

    @Override
    public void changedUpdate(DocumentEvent e) {
    }

    private void documentChanged() {
        if (!busy && !extras.isEmpty()) {
            // an edit we did not make: offsets are stale
            SwingUtilities.invokeLater(this::clear);
            extras = new ArrayList<>();
        }
    }

    private static boolean isAltGesture(MouseEvent e) {
        return SwingUtilities.isLeftMouseButton(e) && e.isAltDown() && !e.isControlDown() && !e.isShiftDown()
                && !e.isMetaDown();
    }

    // ---- keys --------------------------------------------------------------

    @Override
    public void keyTyped(KeyEvent e) {
        if (extras.isEmpty() || e.isConsumed()) {
            return;
        }
        char c = e.getKeyChar();
        boolean altGr = e.isControlDown() && e.isAltDown();
        boolean modified = (e.isControlDown() || e.isAltDown()) && !altGr || e.isMetaDown();
        if (modified || c < ' ' || c == 0x7f || c == KeyEvent.CHAR_UNDEFINED) {
            return;
        }
        e.consume();
        edit(String.valueOf(c), 0);
    }

    @Override
    public void keyPressed(KeyEvent e) {
        if (extras.isEmpty() || e.isConsumed()) {
            return;
        }
        int mods = e.getModifiersEx();
        if (e.getKeyCode() == KeyEvent.VK_ESCAPE && mods == 0) {
            e.consume();
            clear();
        } else if (mods == 0 && e.getKeyCode() == KeyEvent.VK_BACK_SPACE) {
            e.consume();
            edit("", -1);
        } else if (mods == 0 && e.getKeyCode() == KeyEvent.VK_DELETE) {
            e.consume();
            edit("", 1);
        }
    }

    @Override
    public void keyReleased(KeyEvent e) {
    }

    // ---- model -------------------------------------------------------------

    private Range primary() {
        int a = Math.min(pane.getCaret().getDot(), pane.getCaret().getMark());
        int b = Math.max(pane.getCaret().getDot(), pane.getCaret().getMark());
        return new Range(a, b);
    }

    private static List<Range> without(List<Range> ranges, Range primary) {
        List<Range> result = new ArrayList<>();
        for (Range r : ranges) {
            boolean overlaps = r.start() <= primary.end() && primary.start() <= r.end();
            if (!overlaps) {
                result.add(r);
            }
        }
        return result;
    }

    private void setExtras(List<Range> ranges) {
        int length = pane.getDocument().getLength();
        List<Range> clamped = new ArrayList<>();
        for (Range r : ranges) {
            clamped.add(new Range(Math.min(r.start(), length), Math.min(r.end(), length)));
        }
        extras = clamped;
        updateHighlight();
    }

    /** Back to a single caret. */
    private void clear() {
        if (extras.isEmpty() && highlight == null) {
            return;
        }
        extras = new ArrayList<>();
        updateHighlight();
    }

    /** All carets, primary included, sorted and with overlapping ranges merged. */
    private List<Range> allRanges(Range primary) {
        List<Range> all = new ArrayList<>(extras);
        all.add(primary);
        return merge(all);
    }

    private static List<Range> merge(List<Range> ranges) {
        List<Range> all = new ArrayList<>(ranges);
        all.sort(Comparator.comparingInt(Range::start).thenComparingInt(Range::end));
        List<Range> merged = new ArrayList<>();
        for (Range r : all) {
            Range last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
            boolean touches = last != null && (r.start() < last.end() || (r.start() == last.end() && (r.isEmpty() || last.isEmpty())));
            if (touches) {
                merged.set(merged.size() - 1, new Range(last.start(), Math.max(last.end(), r.end())));
            } else {
                merged.add(r);
            }
        }
        return merged;
    }

    // ---- editing -----------------------------------------------------------

    /**
     * Replaces every selection with the text, or, for an empty text and a
     * direction, deletes the character before (-1) or after (1) every caret.
     */
    private void edit(String text, int direction) {
        if (!pane.isEditable()) {
            return;
        }
        Document doc = pane.getDocument();
        Range primary = primary();
        List<Range> ranges = allRanges(primary);
        if (direction != 0) {
            List<Range> expanded = new ArrayList<>();
            for (Range r : ranges) {
                expanded.add(r.isEmpty() ? expand(doc, r.start(), direction) : r);
            }
            ranges = merge(expanded);
        }
        if (ranges.stream().allMatch(r -> r.isEmpty() && text.isEmpty())) {
            return;
        }
        int primaryIndex = indexOfPrimary(ranges, primary, direction, doc);
        List<Range> finalRanges = ranges;
        busy = true;
        try {
            Runnable work = () -> apply(doc, finalRanges, text, primaryIndex);
            if (doc instanceof SyntaxDocument syntaxDocument) {
                syntaxDocument.runAsSingleUndo(work);
            } else {
                work.run();
            }
        } finally {
            busy = false;
        }
        updateHighlight();
    }

    private static Range expand(Document doc, int at, int direction) {
        try {
            if (direction < 0) {
                if (at == 0) {
                    return new Range(at, at);
                }
                int width = Character.isLowSurrogate(doc.getText(at - 1, 1).charAt(0)) && at > 1 ? 2 : 1;
                return new Range(at - width, at);
            }
            if (at >= doc.getLength()) {
                return new Range(at, at);
            }
            int width = Character.isHighSurrogate(doc.getText(at, 1).charAt(0)) && at + 1 < doc.getLength() ? 2 : 1;
            return new Range(at, at + width);
        } catch (BadLocationException ex) {
            return new Range(at, at);
        }
    }

    /** Which merged range contains the primary caret. */
    private static int indexOfPrimary(List<Range> ranges, Range primary, int direction, Document doc) {
        Range wanted = primary.isEmpty() && direction != 0 ? expand(doc, primary.start(), direction) : primary;
        for (int i = 0; i < ranges.size(); i++) {
            Range r = ranges.get(i);
            if (r.start() <= wanted.start() && wanted.end() <= r.end()) {
                return i;
            }
        }
        return ranges.size() - 1;
    }

    private void apply(Document doc, List<Range> ranges, String text, int primaryIndex) {
        try {
            for (int i = ranges.size() - 1; i >= 0; i--) {
                Range r = ranges.get(i);
                if (r.end() > r.start()) {
                    doc.remove(r.start(), r.end() - r.start());
                }
                if (!text.isEmpty()) {
                    doc.insertString(r.start(), text, null);
                }
            }
        } catch (BadLocationException ex) {
            LOG.log(Level.WARNING, "Multi-caret edit failed", ex);
        }
        List<Range> carets = new ArrayList<>();
        int shift = 0;
        for (Range r : ranges) {
            int at = r.start() + shift + text.length();
            carets.add(new Range(at, at));
            shift += text.length() - (r.end() - r.start());
        }
        Range main = carets.get(primaryIndex);
        carets.remove(primaryIndex);
        pane.getCaret().setDot(main.start());
        extras = carets;
    }

    // ---- block selection ---------------------------------------------------

    private void selectBlock(Point2D from, Point2D to) {
        busy = true;
        try {
            int fromOffset = pane.viewToModel2D(from);
            int toOffset = pane.viewToModel2D(to);
            javax.swing.text.Element root = pane.getDocument().getDefaultRootElement();
            int firstLine = root.getElementIndex(fromOffset);
            int lastLine = root.getElementIndex(toOffset);
            double left = Math.min(from.getX(), to.getX());
            double right = Math.max(from.getX(), to.getX());
            int step = firstLine <= lastLine ? 1 : -1;
            List<Range> block = new ArrayList<>();
            Range last = null;
            for (int line = firstLine; line != lastLine + step; line += step) {
                int lineStart = root.getElement(line).getStartOffset();
                Rectangle2D lineBox = pane.modelToView2D(lineStart);
                if (lineBox == null) {
                    continue;
                }
                double y = lineBox.getCenterY();
                int a = pane.viewToModel2D(new Point2D.Double(left, y));
                int b = pane.viewToModel2D(new Point2D.Double(right, y));
                int lineEnd = root.getElement(line).getEndOffset() - 1;
                a = Math.max(lineStart, Math.min(a, lineEnd));
                b = Math.max(lineStart, Math.min(b, lineEnd));
                last = new Range(Math.min(a, b), Math.max(a, b));
                block.add(last);
            }
            if (last != null) {
                block.remove(block.size() - 1);
                pane.getCaret().setDot(last.start());
                pane.getCaret().moveDot(last.end());
                setExtras(block);
            }
        } catch (BadLocationException ex) {
            LOG.log(Level.FINE, "Unable to select the block", ex);
        } finally {
            busy = false;
        }
    }

    // ---- clipboard ---------------------------------------------------------

    private void wrapClipboardActions() {
        for (String name : new String[] {"copy-to-clipboard", "cut-to-clipboard"}) {
            Action original = pane.getActionMap().get(name);
            boolean cut = name.startsWith("cut");
            javax.swing.AbstractAction wrapper = new javax.swing.AbstractAction(name) {
                @Override
                public void actionPerformed(ActionEvent e) {
                    if (extras.isEmpty() || !copyRanges(cut)) {
                        if (original != null) {
                            original.actionPerformed(e);
                        }
                    }
                }
            };
            if (original != null) {         // keep what the kit configured: menu text, tool tip, key
                for (String key : new String[] {Action.NAME, Action.SHORT_DESCRIPTION, Action.ACCELERATOR_KEY, "MenuText"}) {
                    if (original.getValue(key) != null) {
                        wrapper.putValue(key, original.getValue(key));
                    }
                }
            }
            pane.getActionMap().put(name, wrapper);
        }
    }

    /** Copies the selections, one line each. Returns false when there is nothing selected. */
    private boolean copyRanges(boolean cut) {
        List<Range> ranges = allRanges(primary());
        if (ranges.stream().allMatch(Range::isEmpty)) {
            return false;
        }
        StringBuilder text = new StringBuilder();
        try {
            for (Range r : ranges) {
                if (text.length() > 0 || r != ranges.get(0)) {
                    text.append('\n');
                }
                text.append(pane.getDocument().getText(r.start(), r.end() - r.start()));
            }
            pane.getToolkit().getSystemClipboard().setContents(new StringSelection(text.toString()), null);
        } catch (BadLocationException | IllegalStateException | SecurityException ex) {
            LOG.log(Level.FINE, "Unable to copy", ex);
            return true;
        }
        if (cut) {
            edit("", 0);
        }
        return true;
    }

    // ---- painting ----------------------------------------------------------

    private void updateHighlight() {
        Highlighter current = pane.getHighlighter();
        if (highlight != null && highlighter != null) {
            highlighter.removeHighlight(highlight);
        }
        highlight = null;
        highlighter = null;
        if (!extras.isEmpty() && current != null) {
            try {
                highlight = current.addHighlight(0, 0, this::paintExtras);
                highlighter = current;
            } catch (BadLocationException ex) {
                LOG.log(Level.WARNING, "Unable to paint carets", ex);
            }
        }
        pane.repaint();
    }

    private void paintExtras(Graphics g, int p0, int p1, java.awt.Shape bounds, JTextComponent editor) {
        Color selection = editor.getSelectionColor();
        Color caret = editor.getCaretColor();
        for (Range r : extras) {
            try {
                Rectangle2D start = editor.modelToView2D(r.start());
                if (start == null) {
                    continue;
                }
                if (r.isEmpty()) {
                    g.setColor(caret);
                    g.fillRect((int) start.getX(), (int) start.getY(), 1, (int) Math.ceil(start.getHeight()));
                } else {
                    Rectangle2D end = editor.modelToView2D(r.end());
                    g.setColor(selection);
                    g.fillRect((int) start.getX(), (int) start.getY(),
                            Math.max(1, (int) (end.getX() - start.getX())), (int) Math.ceil(start.getHeight()));
                }
            } catch (BadLocationException ex) {
                // the range is stale; it is cleared on the next change
            }
        }
    }

    /** Test hook: the offsets of the extra carets (start only). */
    List<Integer> extraOffsets() {
        return extras.stream().map(Range::start).toList();
    }
}
