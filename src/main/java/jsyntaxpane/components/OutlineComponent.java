/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.logging.Logger;
import javax.swing.BoxLayout;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.util.Configuration;

/**
 * Docks an {@link OutlinePanel} next to the editor: the editor's scroll pane is replaced, where it is, by a
 * split pane with the editor and the outline, and put back when the component is removed. Toggle it with the
 * {@code toggle-outline} action. The configuration keys are {@code Outline.Side} ({@code right}, the default,
 * or {@code left}) and {@code Outline.Width} (the initial width in pixels, 260).
 *
 * <p>This works where the scroll pane is in a container with a {@code BorderLayout} or {@code GroupLayout}, a split pane, or a
 * simple flow, box or grid layout; elsewhere the component does nothing.
 */
public class OutlineComponent implements SyntaxComponent {
    private static final Logger LOG = Logger.getLogger(OutlineComponent.class.getName());
    private boolean left;
    private int width = 260;
    private OutlinePanel panel;
    private JSplitPane split;
    private JScrollPane scroll;

    @Override
    public void config(Configuration config) {
        left = "left".equalsIgnoreCase(config.getString("Outline.Side", "right"));
        width = config.getInteger("Outline.Width", 260);
    }

    @Override
    public void install(JEditorPane editor) {
        scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, editor);
        Container parent = scroll == null ? null : scroll.getParent();
        if (parent == null) {
            LOG.warning("The outline needs the editor in a scroll pane that is in a container");
            return;
        }
        panel = new OutlinePanel(editor);
        panel.setPreferredSize(new Dimension(width, 100));
        split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        split.setResizeWeight(left ? 0 : 1);
        split.setContinuousLayout(true);
        split.setBorder(null);
        if (!swap(parent, scroll, split)) {
            LOG.warning("The outline cannot be docked in a " + parent.getLayout().getClass().getSimpleName());
            panel.dispose();
            panel = null;
            split = null;
            return;
        }
        if (left) {
            split.setLeftComponent(panel);
            split.setRightComponent(scroll);
        } else {
            split.setLeftComponent(scroll);
            split.setRightComponent(panel);
        }
        JSplitPane docked = split;
        SwingUtilities.invokeLater(() -> {
            if (docked.getWidth() > width) {
                docked.setDividerLocation(left ? width : docked.getWidth() - width - docked.getDividerSize());
            }
        });
    }

    @Override
    public void deinstall(JEditorPane editor) {
        if (split == null) {
            return;
        }
        Container parent = split.getParent();
        split.removeAll(); // frees the scroll pane for the swap back
        if (parent != null) {
            swap(parent, split, scroll);
        }
        panel.dispose();
        panel = null;
        split = null;
    }

    /** The outline panel while docked, else null. */
    public OutlinePanel getPanel() {
        return panel;
    }

    /** Puts {@code with} where {@code old} is in {@code parent}; false if the layout cannot do that. */
    private static boolean swap(Container parent, Component old, Component with) {
        java.awt.LayoutManager layout = parent.getLayout();
        if (parent instanceof JSplitPane pane) {
            Component[] before = {pane.getLeftComponent(), pane.getRightComponent()};
            boolean first = before[0] == old;
            if (first) {
                pane.setLeftComponent(with);
            } else {
                pane.setRightComponent(with);
            }
        } else if (layout instanceof javax.swing.GroupLayout group) {
            group.replace(old, with);
        } else if (layout instanceof BorderLayout border) {
            Object constraint = border.getConstraints(old);
            parent.remove(old);
            parent.add(with, constraint);
        } else if (layout instanceof FlowLayout || layout instanceof GridLayout || layout instanceof BoxLayout) {
            int index = parent.getComponentZOrder(old);
            parent.remove(old);
            parent.add(with, index);
        } else {
            return false;
        }
        parent.revalidate();
        parent.repaint();
        return true;
    }
}
