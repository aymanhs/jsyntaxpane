/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRootPane;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import jsyntaxpane.SyntaxStyles;
import jsyntaxpane.outline.OutlineKind;

/**
 * A list of places in the document in a popup: Up and Down choose, Enter or a double click go there (and
 * remember where the caret was, see {@link Navigation}), Escape closes. Used for several definitions and for
 * usages.
 */
public final class LocationPopup {
    /**
     * A place in the document.
     *
     * @param start where the name starts
     * @param end where the name ends
     * @param label the line shown
     * @param kind the outline kind for the badge, or null for none
     * @param open what to do when it is chosen, or null to select {@code start..end} in the editor
     */
    public record Location(int start, int end, String label, OutlineKind kind, Runnable open) {
        public Location(int start, int end, String label, OutlineKind kind) {
            this(start, end, label, kind, null);
        }
    }

    private LocationPopup() {}

    public static void show(JEditorPane editor, String title, List<Location> places) {
        show(editor, title, places, editor.getCaretPosition());
    }

    public static void show(JEditorPane editor, String title, List<Location> places, int offset) {
        DefaultListModel<Location> model = new DefaultListModel<>();
        places.forEach(model::addElement);
        JList<Location> list = new JList<>(model);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        Color back = editor.getBackground();
        Color fore = editor.getForeground();
        list.setBackground(back);
        list.setForeground(fore);
        list.setSelectionBackground(editor.getSelectionColor());
        list.setSelectionForeground(editor.getSelectedTextColor());
        list.setFont(editor.getFont());
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected,
                    boolean focus) {
                super.getListCellRendererComponent(l, value, index, selected, false);
                Location location = (Location) value;
                setText(location.label());
                setIcon(location.kind() == null ? null : OutlineIcons.icon(location.kind()));
                setBackground(selected ? editor.getSelectionColor() : back);
                setForeground(selected ? editor.getSelectedTextColor() : fore);
                return this;
            }
        });
        list.setSelectedIndex(0);

        JLabel header = new JLabel(" " + title + " (" + places.size() + ")");
        header.setOpaque(true);
        header.setBackground(SyntaxStyles.blend(back, fore, 0.08f));
        header.setForeground(SyntaxStyles.blend(fore, back, 0.3f));
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(back);
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(header, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        int height = Math.min(360, 40 + places.size() * (list.getFontMetrics(list.getFont()).getHeight() + 4));
        JPopupMenu popup = new JPopupMenu();
        popup.setName("locationPopup");
        popup.add(panel);
        Runnable go = () -> {
            Location chosen = list.getSelectedValue();
            if (chosen != null) {
                popup.setVisible(false);
                if (chosen.open() != null) {
                    chosen.open().run();
                } else {
                    Navigation.jump(editor, chosen.start(), chosen.end());
                }
            }
        };
        list.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    go.run();
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    popup.setVisible(false);
                    editor.requestFocusInWindow();
                    e.consume();
                }
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    go.run();
                }
            }
        });
        Rectangle visible = editor.getVisibleRect();
        Rectangle anchor;
        try {
            var position = editor.modelToView2D(offset);
            anchor = position == null ? new Rectangle(visible.x, visible.y, 0, 0) : position.getBounds();
        } catch (BadLocationException ex) {
            throw new IllegalArgumentException("Invalid popup offset: " + offset, ex);
        }
        Point at = new Point(anchor.x, anchor.y + anchor.height);
        Dimension size = new Dimension(560, height);
        JRootPane root = SwingUtilities.getRootPane(editor);
        if (root != null) {
            JLayeredPane layer = root.getLayeredPane();
            Point inLayer = SwingUtilities.convertPoint(editor, at, layer);
            size.width = Math.min(size.width, layer.getWidth());
            size.height = Math.min(size.height, layer.getHeight());
            inLayer.x = Math.max(0, Math.min(inLayer.x, layer.getWidth() - size.width));
            if (inLayer.y + size.height > layer.getHeight()) {
                int above = inLayer.y - anchor.height - size.height;
                if (above >= 0) inLayer.y = above;
            }
            inLayer.y = Math.max(0, Math.min(inLayer.y, layer.getHeight() - size.height));
            at = SwingUtilities.convertPoint(layer, inLayer, editor);
        }
        popup.setPopupSize(size);
        popup.show(editor, at.x, at.y);
        SwingUtilities.invokeLater(() -> {
            if (popup.isShowing()) list.requestFocusInWindow();
        });
    }
}
