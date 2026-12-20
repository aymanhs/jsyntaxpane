/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.Cursor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.JEditorPane;
import java.beans.PropertyChangeListener;
import javax.swing.event.CaretListener;
import javax.swing.event.ChangeListener;
import javax.swing.text.Element;
import jsyntaxpane.FoldingSyntaxView;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.fold.FoldModel;
import jsyntaxpane.util.Configuration;

/**
 * Keeps folding usable in an editor: a caret that lands in hidden lines (find, go to line, jump to a
 * definition, undo) expands what hides it, and a click on the {@code …} of a collapsed line expands it.
 * Installed for every grammar with a {@code fold} block; the gutter's fold lane is drawn by
 * {@link LineNumbersRuler}.
 */
public class FoldComponent implements SyntaxComponent {
    private CaretListener caretListener;
    private MouseAdapter mouse;
    private FoldModel watched;
    private JEditorPane editor;
    private final ChangeListener modelListener = e -> keepCaretVisible();
    private final PropertyChangeListener documentListener = e -> watch();

    private void watch() {
        if (watched != null) {
            watched.removeChangeListener(modelListener);
            watched = null;
        }
        if (editor.getDocument() instanceof SyntaxDocument doc) {
            watched = FoldModel.of(doc);
            watched.addChangeListener(modelListener);
        }
    }

    /** After a collapse the caret may be in hidden lines: it moves to the end of the header line. */
    private void keepCaretVisible() {
        FoldModel model = FoldingSyntaxView.modelOf(editor);
        if (model == null || !model.hasHidden()) {
            return;
        }
        Element root = editor.getDocument().getDefaultRootElement();
        int caretLine = root.getElementIndex(editor.getCaretPosition());
        if (model.isHidden(caretLine)) {
            Element h = root.getElement(model.lineOfRow(model.rowOf(caretLine)));
            editor.setCaretPosition(Math.max(h.getStartOffset(), h.getEndOffset() - 1));
        }
    }

    @Override
    public void config(Configuration config) {
        // nothing to configure
    }

    @Override
    public void install(JEditorPane editor) {
        this.editor = editor;
        watch();
        editor.addPropertyChangeListener("document", documentListener);
        caretListener = e -> {
            FoldModel model = FoldingSyntaxView.modelOf(editor);
            if (model != null && model.hasHidden()) {
                model.reveal(e.getDot());
            }
        };
        editor.addCaretListener(caretListener);
        mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                int[] range = placeholderAt(editor, e);
                if (range != null && e.getButton() == MouseEvent.BUTTON1) {
                    FoldModel model = FoldingSyntaxView.modelOf(editor);
                    Element root = editor.getDocument().getDefaultRootElement();
                    int line = root.getElementIndex(editor.viewToModel2D(e.getPoint()));
                    model.set(line, false);
                    e.consume();
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                if (placeholderAt(editor, e) != null) {
                    editor.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                } else if (editor.getCursor().getType() == Cursor.HAND_CURSOR && !e.isControlDown()) {
                    editor.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
                }
            }
        };
        editor.addMouseListener(mouse);
        editor.addMouseMotionListener(mouse);
    }

    private static int[] placeholderAt(JEditorPane editor, MouseEvent e) {
        FoldModel model = FoldingSyntaxView.modelOf(editor);
        if (model == null || !model.hasHidden() || !(editor.getDocument() instanceof SyntaxDocument doc)) {
            return null;
        }
        Element root = doc.getDefaultRootElement();
        int line = root.getElementIndex(editor.viewToModel2D(e.getPoint()));
        if (model.collapsedHeader(line) == null) {
            return null;
        }
        javax.swing.text.View v = editor.getUI().getRootView(editor).getView(0);
        if (v instanceof FoldingSyntaxView fv) {
            int[] range = fv.placeholderRange(line);
            if (range != null && e.getX() >= range[0] && e.getX() <= range[1]) {
                return range;
            }
        }
        return null;
    }

    @Override
    public void deinstall(JEditorPane editor) {
        editor.removePropertyChangeListener("document", documentListener);
        if (watched != null) {
            watched.removeChangeListener(modelListener);
            watched = null;
        }
        editor.removeCaretListener(caretListener);
        editor.removeMouseListener(mouse);
        editor.removeMouseMotionListener(mouse);
    }
}
