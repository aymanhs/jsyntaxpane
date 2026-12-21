/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.Container;
import java.awt.Point;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.HierarchyBoundsAdapter;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import javax.swing.JEditorPane;
import javax.swing.JLayeredPane;
import javax.swing.JRootPane;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import jsyntaxpane.util.Configuration;

/**
 * Shows the class and method the top of the view is in, over the top of the editor, once their first line has
 * scrolled away (see {@link StickyScrollPanel}). The panel is put on the layered pane of the editor's window,
 * over the editor's viewport, so the editor's own containers are not touched and it works together with the
 * other docked components. It waits until the editor is in a scroll pane in a window. Toggle it with the
 * {@code toggle-sticky-scroll} action. Config: {@code StickyScroll.MaxLines} (default 4).
 */
public class StickyScrollComponent implements SyntaxComponent {
    private int maxLines = 4;
    private JEditorPane editor;
    private StickyScrollPanel panel;
    private JLayeredPane layers;
    private JViewport viewport;
    private int previousScrollMode;
    private final HierarchyListener hierarchy = e -> {
        if ((e.getChangeFlags() & (HierarchyEvent.PARENT_CHANGED | HierarchyEvent.DISPLAYABILITY_CHANGED
                | HierarchyEvent.SHOWING_CHANGED)) != 0) {
            attach();
            place();
        }
    };
    private final ComponentAdapter viewportMoved = new ComponentAdapter() {
        @Override
        public void componentResized(ComponentEvent e) {
            place();
        }

        @Override
        public void componentMoved(ComponentEvent e) {
            place();
        }
    };
    private final HierarchyBoundsAdapter ancestorMoved = new HierarchyBoundsAdapter() {
        @Override
        public void ancestorMoved(HierarchyEvent e) {
            place();
        }

        @Override
        public void ancestorResized(HierarchyEvent e) {
            place();
        }
    };

    @Override
    public void config(Configuration config) {
        maxLines = config.getInteger("StickyScroll.MaxLines", 4);
    }

    @Override
    public void install(JEditorPane editor) {
        this.editor = editor;
        editor.addHierarchyListener(hierarchy);
        attach();
    }

    @Override
    public void deinstall(JEditorPane editor) {
        editor.removeHierarchyListener(hierarchy);
        detach();
        this.editor = null;
    }

    /** Puts the panel over the viewport once the editor is in a scroll pane in a window. */
    private void attach() {
        if (editor == null) {
            return;
        }
        if (panel != null) {
            JRootPane now = SwingUtilities.getRootPane(editor);
            if (now == null || now.getLayeredPane() == layers) {
                return;
            }
            detach(); // moved to another window
        }
        JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, editor);
        JRootPane root = SwingUtilities.getRootPane(editor);
        if (scroll == null || root == null || !(editor.getParent() instanceof JViewport view) || view != scroll.getViewport()) {
            return;
        }
        viewport = view;
        layers = root.getLayeredPane();
        // blitting would copy the pixels of the panel along with the text, and nothing would paint it again
        previousScrollMode = viewport.getScrollMode();
        viewport.setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        panel = new StickyScrollPanel(editor, maxLines);
        panel.onResize(this::place);
        layers.add(panel, JLayeredPane.PALETTE_LAYER);
        viewport.addComponentListener(viewportMoved);
        viewport.addHierarchyBoundsListener(ancestorMoved);
        panel.update();
        place();
    }

    private void detach() {
        if (panel == null) {
            return;
        }
        viewport.removeComponentListener(viewportMoved);
        viewport.removeHierarchyBoundsListener(ancestorMoved);
        viewport.setScrollMode(previousScrollMode);
        Container parent = panel.getParent();
        panel.dispose();
        if (parent != null) {
            parent.remove(panel);
            parent.repaint();
        }
        panel = null;
        viewport = null;
        layers = null;
    }

    /** Sizes and places the panel at the top of the viewport, in the window's coordinates. */
    private void place() {
        if (panel == null) {
            return;
        }
        if (layers == null || !viewport.isShowing() || SwingUtilities.getRootPane(viewport) == null) {
            panel.setVisible(false);
            return;
        }
        Point at = SwingUtilities.convertPoint(viewport, 0, 0, layers);
        panel.setVisible(true);
        panel.setBounds(at.x, at.y, viewport.getWidth(), panel.getPreferredSize().height);
    }

    /** The panel while attached to a window, else null. */
    public StickyScrollPanel getPanel() {
        return panel;
    }
}
