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

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.JTextComponent;
import jsyntaxpane.Completion;
import jsyntaxpane.actions.ActionUtils;
import jsyntaxpane.util.StringUtils;
import jsyntaxpane.util.SwingUtils;

/**
 * The completion popup: a text field (initially the typed prefix) over a filtered list. The target's selection is
 * what gets replaced, so callers select the prefix first. Type to refine, Up/Down to move, Enter / Tab / one of
 * {@link #escapeChars} to accept (the character is inserted after the item), double-click to accept, Escape to
 * keep what was typed.
 */
public class CompletionDialog extends JDialog implements EscapeListener {

    public String escapeChars = ";(= \t\n\r";
    private final JTextField txtItem = new JTextField();
    private final JList<Completion> lstItems = new JList<>();
    private final JTextComponent target;
    private List<Completion> items = List.of();

    public CompletionDialog(JTextComponent target) {
        super(SwingUtilities.getWindowAncestor(target), ModalityType.APPLICATION_MODAL);
        this.target = target;
        setUndecorated(true);
        setResizable(false);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        txtItem.setBorder(null);
        // allow the field to receive TAB
        txtItem.setFocusTraversalKeysEnabled(false);
        txtItem.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { refilter(); }
            @Override public void removeUpdate(DocumentEvent e) { refilter(); }
            @Override public void changedUpdate(DocumentEvent e) { refilter(); }
        });
        txtItem.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent evt) {
                onKey(evt);
            }
        });

        lstItems.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        lstItems.setFocusable(false);
        lstItems.setCellRenderer(new Renderer());
        lstItems.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent evt) {
                if (evt.getClickCount() == 2 && lstItems.getSelectedValue() != null) {
                    accept(lstItems.getSelectedValue());
                }
            }
        });

        JScrollPane scroll = new JScrollPane(lstItems);
        scroll.setPreferredSize(new Dimension(400, 140));
        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(txtItem, BorderLayout.NORTH);
        getContentPane().add(scroll, BorderLayout.CENTER);
        pack();
        SwingUtils.addEscapeListener(this);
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

    /** Shows the popup at the start of the target's selection. Blocks (modal) until it is closed. */
    public void displayFor(String prefix, List<Completion> items) {
        this.items = items;
        try {
            Window window = SwingUtilities.getWindowAncestor(target);
            setLocationRelativeTo(window);
            Rectangle2D rt = target.modelToView2D(target.getSelectionStart());
            if (rt != null) {
                Point loc = SwingUtilities.convertPoint(target, rt.getBounds().getLocation(), window);
                SwingUtilities.convertPointToScreen(loc, window);
                setLocation(loc);
            }
        } catch (BadLocationException ex) {
            // leave it centered
        }
        Font font = target.getFont();
        txtItem.setFont(font);
        lstItems.setFont(font);
        txtItem.setText(prefix);
        refilter();
        setVisible(true);
    }

    private void refilter() {
        Completion selected = lstItems.getSelectedValue();
        List<Completion> filtered = filter(items, txtItem.getText());
        lstItems.setListData(filtered.toArray(new Completion[0]));
        if (selected != null && filtered.contains(selected)) {
            lstItems.setSelectedValue(selected, true);
        } else {
            lstItems.setSelectedIndex(0);
        }
    }

    private void onKey(KeyEvent evt) {
        int i = lstItems.getSelectedIndex();
        int last = lstItems.getModel().getSize() - 1;
        switch (evt.getKeyCode()) {
            case KeyEvent.VK_ESCAPE -> {
                accept(txtItem.getText());
                return;
            }
            case KeyEvent.VK_DOWN -> i = Math.min(i + 1, last);
            case KeyEvent.VK_UP -> i = Math.max(i - 1, 0);
            case KeyEvent.VK_PAGE_DOWN -> i = Math.min(i + lstItems.getVisibleRowCount(), last);
            case KeyEvent.VK_PAGE_UP -> i = Math.max(i - lstItems.getVisibleRowCount(), 0);
            default -> { }
        }
        if (evt.getKeyChar() != KeyEvent.CHAR_UNDEFINED && escapeChars.indexOf(evt.getKeyChar()) >= 0) {
            Completion c = lstItems.getSelectedValue();
            if (c != null && c.snippet()) {
                accept(c);
                return;
            }
            String result = c != null ? c.insertText() : txtItem.getText();
            char pressed = evt.getKeyChar();
            // ENTER is just accepted, TAB becomes a single space
            if (pressed != '\n' && pressed != '\r') {
                result += pressed == '\t' ? ' ' : pressed;
            }
            accept(result);
        } else if (i >= 0 && i != lstItems.getSelectedIndex()) {
            lstItems.setSelectedIndex(i);
            lstItems.ensureIndexIsVisible(i);
        }
    }

    /** Replaces the target's selection with the completion, expanding it if it is a template. */
    public static void apply(JTextComponent target, Completion c) {
        if (c.snippet()) {
            ActionUtils.insertTemplate(target, c.insertText());
        } else {
            target.replaceSelection(c.insertText());
        }
    }

    private void accept(Completion c) {
        apply(target, c);
        setVisible(false);
    }

    private void accept(String text) {
        target.replaceSelection(text);
        setVisible(false);
    }

    @Override
    public void escapePressed() {
        setVisible(false);
    }

    /** Label, then the detail. */
    private static final class Renderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof Completion c) {
                setText(c.detail() == null ? c.label() : c.label() + "  \u2014 " + c.detail());
            }
            return this;
        }
    }
}
