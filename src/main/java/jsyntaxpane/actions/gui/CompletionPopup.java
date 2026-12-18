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
package jsyntaxpane.actions.gui;

import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.GraphicsConfiguration;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.Component;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.JLayeredPane;
import javax.swing.JRootPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.CaretListener;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.JTextComponent;
import jsyntaxpane.Completion;
import jsyntaxpane.actions.ActionUtils;
import jsyntaxpane.util.StringUtils;

/**
 * The completion popup: a list under the caret that never takes the focus, so the user keeps typing in the editor
 * and the list narrows as the prefix grows. Up/Down/PageUp/PageDown move, Enter or Tab accept, Esc closes; the
 * popup also closes when the caret leaves the word, the editor loses focus or its window moves.
 *
 * <p>A session is opened with {@link #open}; candidates may be added later ({@link #addItems}) for providers that
 * answer asynchronously. The list is only visible while at least one candidate matches.
 */
public final class CompletionPopup {

    /** Client property set on the editor while the list is visible (other key handlers then step aside). */
    public static final String SHOWING_PROPERTY = "jsyntaxpane.completion.popup";
    private static final int MAX_ROWS = 10;

    private final JTextComponent editor;
    private final JList<Completion> list = new JList<>();
    private final JScrollPane scroll = new JScrollPane(list);
    private List<Completion> items = List.of();
    private int prefixStart;
    private boolean open;
    private int generation;
    /** The layered pane the list is drawn in (it is part of the editor window: no OS window, no focus issues). */
    private JLayeredPane layer;
    private JViewport viewport;
    private boolean visible;
    private boolean swallowTyped;
    private Window ownerWindow;

    private final KeyAdapter keys = new KeyAdapter() {
        @Override
        public void keyPressed(KeyEvent e) {
            if (!visible || e.isControlDown() || e.isAltDown() || e.isMetaDown()) {
                return;
            }
            switch (e.getKeyCode()) {
                case KeyEvent.VK_UP -> move(-1);
                case KeyEvent.VK_DOWN -> move(1);
                case KeyEvent.VK_PAGE_UP -> move(-MAX_ROWS);
                case KeyEvent.VK_PAGE_DOWN -> move(MAX_ROWS);
                case KeyEvent.VK_ENTER, KeyEvent.VK_TAB -> {
                    swallowTyped = true;
                    acceptSelected();
                }
                case KeyEvent.VK_ESCAPE -> close();
                default -> {
                    return;
                }
            }
            e.consume();
        }

        @Override
        public void keyTyped(KeyEvent e) {
            if (swallowTyped && (e.getKeyChar() == '\n' || e.getKeyChar() == '\t' || e.getKeyChar() == '\r')) {
                e.consume();
            }
        }

        @Override
        public void keyReleased(KeyEvent e) {
            swallowTyped = false;
        }
    };
    private final DocumentListener docListener = new DocumentListener() {
        @Override public void insertUpdate(DocumentEvent e) { later(); }
        @Override public void removeUpdate(DocumentEvent e) { later(); }
        @Override public void changedUpdate(DocumentEvent e) { }
    };
    private final CaretListener caretListener = e -> later();
    private final FocusAdapter focusListener = new FocusAdapter() {
        @Override
        public void focusLost(FocusEvent e) {
            if (!e.isTemporary()) {
                close();
            }
        }
    };
    private final ComponentAdapter windowListener = new ComponentAdapter() {
        @Override public void componentHidden(ComponentEvent e) { close(); }
    };
    /** Scrolling moves the word under the list: put the list back under it. */
    private final ChangeListener scrolled = e -> later();
    private final PropertyChangeListener documentSwapped = e -> close();

    public CompletionPopup(JTextComponent editor) {
        this.editor = editor;
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFocusable(false);
        list.setCellRenderer(new Renderer());
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    acceptSelected();
                }
            }
        });
        scroll.setFocusable(false);
        scroll.getVerticalScrollBar().setFocusable(false);
        scroll.setBorder(BorderFactory.createLineBorder(UIManager.getColor("Component.borderColor") != null
                ? UIManager.getColor("Component.borderColor") : java.awt.Color.GRAY));
    }

    /** Keeps the candidates whose label matches {@code prefix} (camel-case aware). */
    public static List<Completion> filter(List<Completion> items, String prefix) {
        List<Completion> out = new ArrayList<>();
        for (Completion c : items) {
            if (!c.label().isEmpty() && StringUtils.camelCaseMatch(c.label(), prefix)) {
                out.add(c);
            }
        }
        return out;
    }

    /** Replaces the target's selection with the completion, expanding it if it is a template. */
    public static void apply(JTextComponent target, Completion c) {
        if (c.snippet()) {
            ActionUtils.insertTemplate(target, c.insertText());
        } else {
            target.replaceSelection(c.insertText());
        }
    }

    /** True while the editor's completion list is visible. */
    public static boolean isShowing(JTextComponent editor) {
        return Boolean.TRUE.equals(editor.getClientProperty(SHOWING_PROPERTY));
    }

    /**
     * Starts a session for the word that begins at {@code prefixStart} and ends at the caret. The list appears
     * if some candidate matches. Returns a token for {@link #addItems}.
     */
    public int open(int prefixStart, List<Completion> candidates) {
        close();
        this.prefixStart = prefixStart;
        this.items = new ArrayList<>(candidates);
        this.open = true;
        generation++;
        editor.addKeyListener(keys);
        editor.addFocusListener(focusListener);
        editor.addCaretListener(caretListener);
        editor.getDocument().addDocumentListener(docListener);
        editor.addPropertyChangeListener("document", documentSwapped);
        ownerWindow = SwingUtilities.getWindowAncestor(editor);
        if (ownerWindow != null) {
            ownerWindow.addComponentListener(windowListener);
        }
        viewport = SwingUtilities.getAncestorOfClass(JViewport.class, editor) instanceof JViewport v ? v : null;
        if (viewport != null) {
            viewport.addChangeListener(scrolled);
        }
        refilter();
        return generation;
    }

    /** Adds late candidates to the session {@code token} came from; ignored if that session is over. */
    public void addItems(int token, List<Completion> more) {
        if (open && token == generation && more != null && !more.isEmpty()) {
            for (Completion c : more) {
                if (!items.contains(c)) {
                    items.add(c);
                }
            }
            refilter();
        }
    }

    public boolean isOpen() {
        return open;
    }

    /** True if the list is on screen (a session can be open with nothing matching yet). */
    public boolean isVisible() {
        return visible;
    }

    public List<Completion> visibleItems() {
        List<Completion> out = new ArrayList<>();
        for (int i = 0; i < list.getModel().getSize(); i++) {
            out.add(list.getModel().getElementAt(i));
        }
        return out;
    }

    /** Ends the session and hides the list. */
    public void close() {
        if (!open && !visible) {
            return;
        }
        open = false;
        generation++;
        hide();
        editor.removeKeyListener(keys);
        editor.removeFocusListener(focusListener);
        editor.removeCaretListener(caretListener);
        editor.getDocument().removeDocumentListener(docListener);
        editor.removePropertyChangeListener("document", documentSwapped);
        if (ownerWindow != null) {
            ownerWindow.removeComponentListener(windowListener);
            ownerWindow = null;
        }
        if (viewport != null) {
            viewport.removeChangeListener(scrolled);
            viewport = null;
        }
    }

    /** Inserts the selected candidate in place of the typed prefix and ends the session. */
    public void acceptSelected() {
        Completion c = list.getSelectedValue();
        int start = prefixStart;
        int caret = editor.getCaretPosition();
        close();
        if (c != null && start <= caret) {
            editor.select(start, caret);
            apply(editor, c);
        }
    }

    private void move(int delta) {
        int n = list.getModel().getSize();
        if (n == 0) {
            return;
        }
        int i = Math.max(0, Math.min(n - 1, list.getSelectedIndex() + delta));
        list.setSelectedIndex(i);
        list.ensureIndexIsVisible(i);
    }

    private void later() {
        if (open) {
            SwingUtilities.invokeLater(this::onEdit);
        }
    }

    private void onEdit() {
        if (!open) {
            return;
        }
        int caret = editor.getCaretPosition();
        if (caret < prefixStart || prefixOf(caret) == null) {
            close();
        } else {
            refilter();
        }
    }

    /** The typed prefix, or null if it is no longer a plain word (the user typed a space, a bracket...). */
    private String prefixOf(int caret) {
        try {
            String s = editor.getDocument().getText(prefixStart, caret - prefixStart);
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (!(Character.isLetterOrDigit(c) || c == '_' || c == '$')) {
                    return null;
                }
            }
            return s;
        } catch (BadLocationException ex) {
            return null;
        }
    }

    private void refilter() {
        String prefix = prefixOf(editor.getCaretPosition());
        if (prefix == null) {
            close();
            return;
        }
        Completion selected = list.getSelectedValue();
        List<Completion> filtered = filter(items, prefix);
        list.setListData(filtered.toArray(new Completion[0]));
        if (filtered.isEmpty()) {
            hide();
            return;
        }
        if (selected != null && filtered.contains(selected)) {
            list.setSelectedValue(selected, true);
        } else {
            list.setSelectedIndex(0);
        }
        show(filtered);
    }

    private void show(List<Completion> filtered) {
        hide();
        JRootPane root = SwingUtilities.getRootPane(editor);
        if (root == null || !editor.isShowing()) {
            return;
        }
        layer = root.getLayeredPane();
        FontMetrics fm = editor.getFontMetrics(editor.getFont());
        list.setFont(editor.getFont());
        int rowHeight = fm.getHeight() + 2;
        list.setFixedCellHeight(rowHeight);
        int width = 220;
        for (int i = 0; i < Math.min(items.size(), 500); i++) {
            width = Math.max(width, fm.stringWidth(Renderer.text(items.get(i))) + 24);
        }
        width = Math.min(width, 600) + scroll.getVerticalScrollBar().getPreferredSize().width;
        width = Math.min(width, layer.getWidth());
        int rows = Math.min(MAX_ROWS, filtered.size());
        try {
            Rectangle2D line = editor.modelToView2D(prefixStart);
            if (line == null) {
                return;
            }
            Point p = SwingUtilities.convertPoint(editor, new Point((int) line.getX(), (int) (line.getY() + line.getHeight())), layer);
            // below the line, with fewer rows if need be; above only when there is room for less than 4 rows below
            int below = layer.getHeight() - p.y;
            int above = p.y - (int) line.getHeight();
            int height = rows * rowHeight + 4;
            if (height > below && below < 4 * rowHeight + 4 && above > below) {
                rows = Math.max(1, Math.min(rows, (above - 4) / rowHeight));
                height = rows * rowHeight + 4;
                p.y -= (int) line.getHeight() + height;
            } else if (height > below) {
                rows = Math.max(1, Math.min(rows, (below - 4) / rowHeight));
                height = rows * rowHeight + 4;
            }
            p.x = Math.max(0, Math.min(p.x, layer.getWidth() - width));
            list.setVisibleRowCount(rows);
            scroll.setBounds(p.x, Math.max(0, p.y), width, height);
            layer.add(scroll, JLayeredPane.POPUP_LAYER);
            layer.repaint(scroll.getBounds());
            scroll.revalidate();
            visible = true;
            editor.putClientProperty(SHOWING_PROPERTY, Boolean.TRUE);
        } catch (BadLocationException ex) {
            visible = false;
        }
    }

    private void hide() {
        if (layer != null && visible) {
            Rectangle area = scroll.getBounds();
            layer.remove(scroll);
            layer.repaint(area);
        }
        visible = false;
        layer = null;
        editor.putClientProperty(SHOWING_PROPERTY, null);
    }

    /** Label, then the detail. */
    private static final class Renderer extends DefaultListCellRenderer {

        static String text(Completion c) {
            return c.detail() == null ? c.label() : c.label() + "  \u2014 " + c.detail();
        }

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof Completion c) {
                setText(text(c));
            }
            return this;
        }
    }
}
