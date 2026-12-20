/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.Highlighter;
import javax.swing.text.JTextComponent;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.actions.GoToDefinitionAction;
import jsyntaxpane.outline.Symbols;
import jsyntaxpane.util.Configuration;

/**
 * Ctrl+click on a name goes to its definition: while Ctrl is held, a name that has one is underlined and the
 * cursor is a hand. See {@link GoToDefinitionAction}.
 */
public class DefinitionLinks implements SyntaxComponent {
    private JEditorPane editor;
    private Object highlight;
    private int shownStart = -1;
    private final MouseAdapter mouse = new MouseAdapter() {
        @Override
        public void mouseMoved(MouseEvent e) {
            update(e);
        }

        @Override
        public void mouseExited(MouseEvent e) {
            clear();
        }

        @Override
        public void mouseClicked(MouseEvent e) {
            if (SwingUtilities.isLeftMouseButton(e) && linkModifier(e) && editor.getDocument() instanceof SyntaxDocument doc) {
                clear();
                int offset = editor.viewToModel2D(e.getPoint());
                GoToDefinitionAction.jump(editor, doc, offset);
            }
        }
    };
    private final KeyAdapter keys = new KeyAdapter() {
        @Override
        public void keyReleased(KeyEvent e) {
            if (e.getKeyCode() == KeyEvent.VK_CONTROL || e.getKeyCode() == KeyEvent.VK_META) {
                clear();
            }
        }
    };

    private static boolean linkModifier(MouseEvent e) {
        return (e.isControlDown() || e.isMetaDown()) && !e.isAltDown() && !e.isShiftDown();
    }

    @Override
    public void config(Configuration config) {
        // nothing to configure
    }

    @Override
    public void install(JEditorPane editor) {
        this.editor = editor;
        editor.addMouseListener(mouse);
        editor.addMouseMotionListener(mouse);
        editor.addKeyListener(keys);
    }

    @Override
    public void deinstall(JEditorPane editor) {
        clear();
        editor.removeMouseListener(mouse);
        editor.removeMouseMotionListener(mouse);
        editor.removeKeyListener(keys);
        this.editor = null;
    }

    private void update(MouseEvent e) {
        if (!linkModifier(e) || !(editor.getDocument() instanceof SyntaxDocument doc)) {
            clear();
            return;
        }
        int offset = editor.viewToModel2D(e.getPoint());
        Symbols.Target at = offset < 0 ? null : Symbols.resolve(doc, offset);
        // only when the pointer is on the name itself, not on blank space after it
        boolean linked = at != null && !at.definitions().isEmpty()
                && offset >= at.token().start() && offset <= at.token().end();
        if (!linked) {
            clear();
            return;
        }
        if (shownStart != at.token().start()) {
            clear();
            try {
                highlight = editor.getHighlighter().addHighlight(at.token().start(), at.token().end(), new Underline());
                shownStart = at.token().start();
            } catch (BadLocationException ex) {
                highlight = null;
            }
        }
        editor.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    private void clear() {
        if (editor == null) {
            return;
        }
        if (highlight != null) {
            editor.getHighlighter().removeHighlight(highlight);
            highlight = null;
        }
        if (shownStart >= 0) {
            shownStart = -1;
            editor.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        }
    }

    /** Underlines a range of text in the editor's foreground color. */
    private static final class Underline implements Highlighter.HighlightPainter {
        @Override
        public void paint(Graphics g, int p0, int p1, Shape bounds, JTextComponent c) {
            try {
                java.awt.geom.Rectangle2D from = c.modelToView2D(p0);
                java.awt.geom.Rectangle2D to = c.modelToView2D(p1);
                if (from == null || to == null) {
                    return;
                }
                Rectangle start = from.getBounds();
                int y = start.y + start.height - 1;
                g.setColor(c.getForeground());
                g.drawLine(start.x, y, to.getBounds().x, y);
            } catch (BadLocationException ex) {
                // not painted this time
            }
        }
    }
}
