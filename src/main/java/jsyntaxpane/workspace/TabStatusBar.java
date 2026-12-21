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
package jsyntaxpane.workspace;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.ButtonGroup;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.text.PlainDocument;
import jsyntaxpane.DefaultSyntaxKit;
import jsyntaxpane.SyntaxDocument;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;
import javax.swing.text.Element;
import jsyntaxpane.actions.ActionUtils;

/**
 * The status line under a {@link Workspace} tab: cursor position, selection, indentation, language, line ending
 * and encoding. Applications can add their own items with {@link #addLeading} and {@link #addTrailing}.
 */
public final class TabStatusBar extends JPanel {

    private final EditorTab tab;
    private final JLabel position = label("Cursor line and column");
    private final JLabel selection = label("Selection");
    private final JLabel indent = label("Indentation");
    private final JLabel language = label("Language");
    private final JLabel eol = label("Line endings");
    private final JLabel encoding = label("Encoding");
    private final JPanel left = strip(FlowLayout.LEFT);
    private final JPanel right = strip(FlowLayout.RIGHT);

    TabStatusBar(EditorTab tab) {
        super(new BorderLayout());
        this.tab = tab;
        left.add(position);
        left.add(selection);
        right.add(indent);
        right.add(language);
        right.add(eol);
        right.add(encoding);
        add(left, BorderLayout.WEST);
        add(right, BorderLayout.EAST);
        Color line = UIManager.getColor("Separator.foreground");
        setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, line != null ? line : Color.GRAY));
        tab.editor.addCaretListener(e -> update());
        tab.editor.addPropertyChangeListener(SyntaxDocument.USE_TABS_PROPERTY, e -> update());
        clickable(position, "Go to line (Ctrl+G)", this::gotoLine);
        clickable(indent, "Change indentation", () -> showAbove(indent, indentMenu()));
        clickable(language, "Change the language of this file", () -> showAbove(language, languageMenu()));
        clickable(eol, "Change the line endings the file is saved with", () -> showAbove(eol, eolMenu()));
        update();
    }

    /**
     * Shows the popup above the label, moved left so that it stays inside the window (the status labels are at the
     * right edge, and a wide popup would otherwise stick out of it).
     */
    private static void showAbove(JComponent label, JPopupMenu menu) {
        java.awt.Dimension size = menu.getPreferredSize();
        int x = 0;
        java.awt.Window window = SwingUtilities.getWindowAncestor(label);
        if (window != null && label.isShowing()) {
            int right = window.getLocationOnScreen().x + window.getWidth();
            x = Math.min(0, right - size.width - label.getLocationOnScreen().x);
            x = Math.max(x, window.getLocationOnScreen().x - label.getLocationOnScreen().x);
        }
        menu.show(label, x, -size.height);
    }

    private static void clickable(JLabel label, String tip, Runnable action) {
        label.setToolTipText(tip);
        label.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        label.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                action.run();
            }
        });
    }

    private void gotoLine() {
        javax.swing.Action goTo = tab.editor.getActionMap().get("goto-line");
        if (goTo != null) {
            goTo.actionPerformed(new java.awt.event.ActionEvent(tab.editor, 0, "goto-line"));
        }
    }

    private JPopupMenu eolMenu() {
        JPopupMenu menu = new JPopupMenu();
        ButtonGroup group = new ButtonGroup();
        String[][] choices = {{"LF (Unix)", "\n"}, {"CRLF (Windows)", "\r\n"}, {"CR (old Mac)", "\r"}};
        for (String[] c : choices) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(c[0], tab.lineEnding().equals(c[1]));
            item.addActionListener(e -> tab.setLineEnding(c[1]));
            group.add(item);
            menu.add(item);
        }
        return menu;
    }

    JPopupMenu indentMenu() {
        JPopupMenu menu = new JPopupMenu();
        boolean tabs = ActionUtils.usesTabs(tab.editor);
        ButtonGroup kind = new ButtonGroup();
        JRadioButtonMenuItem spaces = new JRadioButtonMenuItem("Indent with spaces", !tabs);
        JRadioButtonMenuItem tabItem = new JRadioButtonMenuItem("Indent with tabs", tabs);
        spaces.addActionListener(e -> useTabs(false));
        tabItem.addActionListener(e -> useTabs(true));
        kind.add(spaces);
        kind.add(tabItem);
        menu.add(spaces);
        menu.add(tabItem);
        menu.addSeparator();
        ButtonGroup sizes = new ButtonGroup();
        for (int n : new int[] {2, 4, 8}) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem("Tab size " + n, ActionUtils.getTabSize(tab.editor) == n);
            item.addActionListener(e -> {
                tab.editor.getDocument().putProperty(PlainDocument.tabSizeAttribute, n);
                tab.editor.revalidate();
                tab.editor.repaint();
                update();
            });
            sizes.add(item);
            menu.add(item);
        }
        return menu;
    }

    private void useTabs(boolean value) {
        ActionUtils.setUseTabs(tab.editor, value);
    }

    JPopupMenu languageMenu() {
        JPopupMenu menu = new JPopupMenu();
        List<String> types = new ArrayList<>(List.of(DefaultSyntaxKit.getContentTypes()));
        types.sort((a, b) -> ContentTypes.displayName(a).compareToIgnoreCase(ContentTypes.displayName(b)));
        java.awt.GridLayout columns = new java.awt.GridLayout(0, 3);
        javax.swing.JPanel grid = new javax.swing.JPanel(columns);
        grid.setOpaque(false);
        // plain buttons, not menu items: menu items inside a panel break the menu's selection path, so the popup
        // closes as soon as the mouse enters one
        for (String type : types) {
            boolean current = type.equals(tab.editor.getContentType());
            javax.swing.JButton item = new javax.swing.JButton(ContentTypes.displayName(type));
            item.setHorizontalAlignment(javax.swing.SwingConstants.LEFT);
            // our own border: FlatLaf's pads one-letter buttons differently and moves their text ("C" in the list)
            item.setBorder(javax.swing.BorderFactory.createEmptyBorder(3, 12, 3, 12));
            item.setContentAreaFilled(false);
            item.setFocusPainted(false);
            item.setOpaque(false);
            if (current) {
                item.setFont(item.getFont().deriveFont(java.awt.Font.BOLD));
            }
            item.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    item.setContentAreaFilled(true);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    item.setContentAreaFilled(false);
                }
            });
            item.addActionListener(e -> {
                menu.setVisible(false);
                try {
                    tab.setContentType(type);
                } catch (UnsupportedOperationException ex) {
                    javax.swing.JOptionPane.showMessageDialog(this, ex.getMessage(), "Cannot change language",
                            javax.swing.JOptionPane.WARNING_MESSAGE);
                }
            });
            grid.add(item);
        }
        menu.add(grid);
        return menu;
    }

    /** Adds a component after the position and selection. */
    public void addLeading(JComponent c) {
        left.add(c);
        revalidate();
    }

    /** Adds a component before the indentation, language, line ending and encoding. */
    public void addTrailing(JComponent c) {
        right.add(c, 0);
        revalidate();
    }

    private JLabel label(String tip) {
        JLabel l = new JLabel(" ");
        l.setFont(l.getFont().deriveFont(l.getFont().getSize2D() - 1f));
        l.setToolTipText(tip);
        return l;
    }

    private static JPanel strip(int align) {
        JPanel p = new JPanel(new FlowLayout(align, 14, 2));
        p.setOpaque(false);
        return p;
    }

    /** Refreshes the labels (they follow the caret by themselves; call after changing indentation settings). */
    public void update() {
        JEditorPane e = tab.editor;
        Element root = e.getDocument().getDefaultRootElement();
        int dot = e.getCaret().getDot();
        int ln = root.getElementIndex(dot);
        int col = dot - root.getElement(ln).getStartOffset();
        position.setText("Ln " + (ln + 1) + ", Col " + (col + 1));

        int start = e.getSelectionStart();
        int end = e.getSelectionEnd();
        if (start == end) {
            selection.setText("");
        } else {
            int lines = root.getElementIndex(end) - root.getElementIndex(start) + 1;
            selection.setText((end - start) + " selected" + (lines > 1 ? ", " + lines + " lines" : ""));
        }
        indent.setText(ActionUtils.usesTabs(e) ? "Tabs" : "Spaces: " + ActionUtils.getTabSize(e));
        language.setText(ContentTypes.displayName(e.getContentType()));
        language.setToolTipText(e.getContentType());
        eol.setText(switch (tab.lineEnding()) {
            case "\r\n" -> "CRLF";
            case "\r" -> "CR";
            default -> "LF";
        });
        encoding.setText(tab.encodingName());
    }
}
