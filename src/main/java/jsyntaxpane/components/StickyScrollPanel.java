/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Element;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.outline.Outline;
import jsyntaxpane.outline.OutlineNode;

/**
 * The declarations around the top of the editor's view whose first line has scrolled out of it (the class and the
 * method the visible code is in), drawn over the top of the editor. Clicking one scrolls to it. It has no height
 * when there is nothing to show or the language has no outline. Dock it with {@link StickyScrollComponent}; call
 * {@link #dispose()} when it is no longer needed.
 */
public class StickyScrollPanel extends JComponent {
    private final JEditorPane target;
    private final int maxLines;
    private final Timer rebuild;
    private final ChangeListener scrolled = e -> update();
    private final DocumentListener documentListener;
    private final java.beans.PropertyChangeListener documentChange;
    private final java.beans.PropertyChangeListener appearanceChange = e -> repaint();
    private JViewport viewport;
    private SyntaxDocument bound;
    private List<OutlineNode> shown = List.of();
    private int hover = -1;
    private Runnable onResize = () -> { };

    public StickyScrollPanel(JEditorPane target, int maxLines) {
        this.target = target;
        this.maxLines = Math.max(1, maxLines);
        setOpaque(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        rebuild = new Timer(250, e -> update());
        rebuild.setRepeats(false);
        documentListener = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { rebuild.restart(); }
            public void removeUpdate(DocumentEvent e) { rebuild.restart(); }
            public void changedUpdate(DocumentEvent e) { }
        };
        documentChange = e -> bind();
        target.addPropertyChangeListener("document", documentChange);
        target.addPropertyChangeListener("background", appearanceChange);
        target.addPropertyChangeListener("foreground", appearanceChange);
        target.addPropertyChangeListener("font", appearanceChange);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int row = e.getY() / Math.max(1, rowHeight());
                if (row != hover) {
                    hover = row;
                    repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = -1;
                repaint();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                int row = e.getY() / Math.max(1, rowHeight());
                if (row >= 0 && row < shown.size()) {
                    goTo(row);
                }
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                // scrolling over the header scrolls the editor
                JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, target);
                if (scroll != null) {
                    scroll.dispatchEvent(SwingUtilities.convertMouseEvent(StickyScrollPanel.this, e, scroll));
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
        bind();
    }

    /** Called after the number of rows changed, so that whoever lays it out can give it its new height. */
    void onResize(Runnable r) {
        onResize = r;
    }

    private void bind() {
        if (bound != null) {
            bound.removeDocumentListener(documentListener);
            bound = null;
        }
        if (target.getDocument() instanceof SyntaxDocument syntax) {
            bound = syntax;
            syntax.addDocumentListener(documentListener);
        }
        JViewport now = target.getParent() instanceof JViewport v ? v : null;
        if (now != viewport) {
            if (viewport != null) {
                viewport.removeChangeListener(scrolled);
            }
            viewport = now;
            if (viewport != null) {
                viewport.addChangeListener(scrolled);
            }
        }
        update();
    }

    /** The entries shown now, outermost first. */
    public List<OutlineNode> getEntries() {
        return shown;
    }

    private int rowHeight() {
        FontMetrics fm = target.getFontMetrics(target.getFont());
        return fm.getHeight();
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(0, shown.size() * rowHeight());
    }

    /** Works out which entries to show for the top of the view. */
    public void update() {
        if (viewport == null && target.getParent() instanceof JViewport v) {
            bind();
            return;
        }
        List<OutlineNode> now = List.of();
        if (bound != null && viewport != null) {
            Outline outline = bound.getOutline();
            if (outline.supported() && !outline.roots().isEmpty()) {
                now = entriesAt(outline);
            }
        }
        boolean resized = now.size() != shown.size();
        boolean same = now.equals(shown);
        shown = now;
        hover = same ? hover : -1;
        if (resized) {
            onResize.run();
        }
        repaint(); // the pixels under the entries may have been scrolled or edited
    }

    /**
     * The entries around the line at the top of the view whose header is above it. The entries cover some lines
     * themselves, so the line under them is the one that counts: repeated until it settles.
     */
    private List<OutlineNode> entriesAt(Outline outline) {
        Document doc = target.getDocument();
        Element root = doc.getDefaultRootElement();
        int topLine = root.getElementIndex(target.viewToModel2D(new Point(0, viewport.getViewPosition().y)));
        List<OutlineNode> result = List.of();
        int rows = 0;
        for (int pass = 0; pass <= maxLines; pass++) {
            int line = Math.min(topLine + rows, root.getElementCount() - 1);
            List<OutlineNode> path = new ArrayList<>();
            for (OutlineNode node : outline.pathAt(root.getElement(line).getStartOffset())) {
                int header = root.getElementIndex(node.nameStart());
                if (header < line && root.getElementIndex(node.end()) > header) {
                    path.add(node);
                }
            }
            if (path.size() > maxLines) {
                path = path.subList(path.size() - maxLines, path.size());
            }
            if (path.size() == rows) {
                return path;
            }
            rows = path.size();
            result = path;
        }
        return result;
    }

    private void goTo(int row) {
        OutlineNode node = shown.get(row);
        try {
            int length = target.getDocument().getLength();
            target.setCaretPosition(Math.min(node.nameStart(), length));
            java.awt.geom.Rectangle2D at = target.modelToView2D(node.nameStart());
            if (at != null && viewport != null) {
                // the header's line goes just under the entries above it
                int y = (int) at.getY() - row * rowHeight();
                viewport.setViewPosition(new Point(viewport.getViewPosition().x, Math.max(0, y)));
            }
        } catch (BadLocationException ex) {
            // the document changed under us; nothing to go to
        }
        target.requestFocusInWindow();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        if (shown.isEmpty() || viewport == null) {
            return;
        }
        Graphics2D g = (Graphics2D) g0.create();
        try {
            Color fore = target.getForeground();
            int h = rowHeight();
            int vx = viewport.getViewPosition().x;
            for (int i = 0; i < shown.size(); i++) {
                int y = i * h;
                Graphics2D row = (Graphics2D) g.create(0, y, getWidth(), h);
                try {
                    // the header line as the editor paints it, so that the row looks like the line itself
                    java.awt.geom.Rectangle2D at = target.modelToView2D(shown.get(i).nameStart());
                    int lineY = at == null ? 0 : (int) at.getY();
                    row.translate(-vx, -lineY);
                    row.clipRect(vx, lineY, getWidth(), h);
                    target.paint(row);
                } catch (BadLocationException ex) {
                    // the document changed under us; the next update repaints
                } finally {
                    row.dispose();
                }
                // a slight tint of the text colour: darker on a light editor, lighter on a dark one
                g.setColor(fore);
                g.setComposite(java.awt.AlphaComposite.SrcOver.derive(i == hover ? 0.13f : 0.06f));
                g.fillRect(0, y, getWidth(), h);
                g.setComposite(java.awt.AlphaComposite.SrcOver);
            }
        } finally {
            g.dispose();
        }
    }

    /** Stops listening to the editor. */
    public void dispose() {
        rebuild.stop();
        if (bound != null) {
            bound.removeDocumentListener(documentListener);
            bound = null;
        }
        if (viewport != null) {
            viewport.removeChangeListener(scrolled);
            viewport = null;
        }
        target.removePropertyChangeListener("document", documentChange);
        target.removePropertyChangeListener("background", appearanceChange);
        target.removePropertyChangeListener("foreground", appearanceChange);
        target.removePropertyChangeListener("font", appearanceChange);
    }
}
