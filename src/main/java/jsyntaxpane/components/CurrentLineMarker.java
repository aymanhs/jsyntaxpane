/*
 * Copyright 2008 Ayman Al-Sairafi ayman.alsairafi@gmail.com
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.Rectangle2D;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.event.CaretEvent;
import javax.swing.event.CaretListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Highlighter;
import javax.swing.text.JTextComponent;
import jsyntaxpane.SyntaxStyles;
import jsyntaxpane.util.Configuration;

/**
 * Paints a subtle background behind the caret's line.
 */
public class CurrentLineMarker implements SyntaxComponent, CaretListener, PropertyChangeListener {
    private static final Logger LOG = Logger.getLogger(CurrentLineMarker.class.getName());
    private static final Color LIGHT_TINT = new Color(0, 0, 0, 10);
    private static final Color DARK_TINT = new Color(255, 255, 255, 10);

    private JEditorPane pane;
    private Highlighter highlighter;
    private Object highlight;
    private int caretLine = -1;
    private boolean installed;
    private boolean refreshPending;
    private final Highlighter.HighlightPainter painter = this::paintLine;

    @Override
    public void config(Configuration config) {
    }

    @Override
    public void install(JEditorPane editor) {
        pane = editor;
        installed = true;
        pane.addCaretListener(this);
        pane.addPropertyChangeListener(this);
        updateHighlight();
    }

    @Override
    public void deinstall(JEditorPane editor) {
        installed = false;
        pane.removeCaretListener(this);
        pane.removePropertyChangeListener(this);
        removeHighlight();
        pane.repaint(pane.getVisibleRect());
    }

    @Override
    public void caretUpdate(CaretEvent event) {
        int line = pane.getDocument().getDefaultRootElement().getElementIndex(event.getDot());
        if (line != caretLine) {
            caretLine = line;
            pane.repaint(pane.getVisibleRect());
        }
    }

    @Override
    public void propertyChange(PropertyChangeEvent event) {
        if ("document".equals(event.getPropertyName()) || "highlighter".equals(event.getPropertyName())) {
            if (!refreshPending) {
                refreshPending = true;
                SwingUtilities.invokeLater(() -> {
                    refreshPending = false;
                    if (installed) {
                        updateHighlight();
                    }
                });
            }
        }
    }

    private void updateHighlight() {
        removeHighlight();
        highlighter = pane.getHighlighter();
        if (highlighter != null) {
            try {
                highlight = highlighter.addHighlight(0, 0, painter);
            } catch (BadLocationException ex) {
                LOG.log(Level.WARNING, "Unable to highlight the current line", ex);
            }
        }
        caretLine = pane.getDocument().getDefaultRootElement().getElementIndex(pane.getCaretPosition());
        pane.repaint(pane.getVisibleRect());
    }

    private void removeHighlight() {
        if (highlighter != null && highlight != null) {
            highlighter.removeHighlight(highlight);
        }
        highlighter = null;
        highlight = null;
    }

    private void paintLine(Graphics graphics, int start, int end, Shape bounds, JTextComponent editor) {
        try {
            Rectangle2D line = editor.modelToView2D(editor.getCaretPosition());
            Rectangle clip = graphics.getClipBounds();
            if (line == null || clip == null) {
                return;
            }
            Color previous = graphics.getColor();
            graphics.setColor(SyntaxStyles.isDark(editor.getBackground()) ? DARK_TINT : LIGHT_TINT);
            graphics.fillRect(clip.x, (int) line.getY(), clip.width, (int) Math.ceil(line.getHeight()));
            graphics.setColor(previous);
        } catch (BadLocationException ex) {
            LOG.log(Level.WARNING, "Unable to locate the current line", ex);
        }
    }
}
