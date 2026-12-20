/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Shape;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import javax.swing.text.Position;
import javax.swing.text.Segment;
import javax.swing.text.Utilities;
import javax.swing.text.View;
import javax.swing.text.ViewFactory;
import jsyntaxpane.fold.Fold;
import jsyntaxpane.fold.FoldModel;
import jsyntaxpane.util.Configuration;

/**
 * A {@link SyntaxView} that can hide the lines of collapsed folds. It lays out the lines of a view of the
 * document's lines that leaves the hidden ones out (the "folded element"), so line geometry, painting and
 * hit testing are those of {@code PlainView}; the header line of a collapsed fold gets a placeholder
 * ({@code …}, or {@code …}} for a block) drawn after its text. Without collapsed folds it is exactly a
 * {@code SyntaxView}.
 */
public class FoldingSyntaxView extends SyntaxView {
    private final FoldModel model;
    private final ChangeListener modelListener = e -> refresh();
    private FoldedElement folded;
    private Object foldedFor;

    public FoldingSyntaxView(Element element, Configuration config) {
        super(element, config);
        model = FoldModel.of((SyntaxDocument) element.getDocument());
    }

    /** The fold model of the editor if its view folds, else null. */
    public static FoldModel modelOf(JTextComponent editor) {
        if (editor.getDocument() instanceof SyntaxDocument doc && editor.getUI() != null) {
            View root = editor.getUI().getRootView(editor);
            if (root != null && root.getViewCount() > 0 && root.getView(0) instanceof FoldingSyntaxView) {
                return FoldModel.of(doc);
            }
        }
        return null;
    }

    private void refresh() {
        Document doc = getDocument();
        if (doc == null || getContainer() == null) {
            return;
        }
        folded = null;
        preferenceChanged(null, true, true);
        getContainer().repaint();
    }

    @Override
    public void setParent(View parent) {
        super.setParent(parent);
        if (parent != null) {
            model.addChangeListener(modelListener);
        } else {
            model.removeChangeListener(modelListener);
        }
    }

    /** The lines the view lays out: the document's, less those hidden. */
    @Override
    public Element getElement() {
        Element real = super.getElement();
        if (model == null || !model.hasHidden()) {
            return real;
        }
        if (folded == null || foldedFor != real) {
            folded = new FoldedElement(real, model);
            foldedFor = real;
        }
        return folded;
    }

    private void damaged() {
        if (model.hasHidden()) {
            folded = null;
            preferenceChanged(null, true, true);
            if (getContainer() != null) {
                getContainer().repaint();
            }
        }
    }

    @Override
    public void insertUpdate(DocumentEvent e, Shape a, ViewFactory f) {
        folded = null;
        super.insertUpdate(e, a, f);
        damaged();
    }

    @Override
    public void removeUpdate(DocumentEvent e, Shape a, ViewFactory f) {
        folded = null;
        super.removeUpdate(e, a, f);
        damaged();
    }

    @Override
    public Shape modelToView(int pos, Shape a, Position.Bias b) throws BadLocationException {
        if (model.hasHidden()) {
            // a hidden position is shown at the end of its header line
            Element real = super.getElement();
            int line = real.getElementIndex(pos);
            if (model.isHidden(line)) {
                int header = model.lineOfRow(model.rowOf(line));
                pos = Math.max(real.getElement(header).getStartOffset(), real.getElement(header).getEndOffset() - 1);
            }
        }
        return super.modelToView(pos, a, b);
    }

    /** PlainView maps y to a line of the document directly: map the row to its line first. */
    @Override
    public int viewToModel(float fx, float fy, Shape a, Position.Bias[] bias) {
        if (model.hasHidden() && metrics != null && metrics.getHeight() > 0) {
            java.awt.Rectangle alloc = a instanceof java.awt.Rectangle r ? r : a.getBounds();
            if (fy < alloc.y || fy > (long) alloc.y + alloc.height) {
                return super.viewToModel(fx, fy, a, bias);
            }
            int h = metrics.getHeight();
            float rel = Math.max(0, fy - alloc.y);
            int row = (int) (rel / h);
            Element real = super.getElement();
            int rows = model.rows(real.getElementCount());
            if (row >= rows) {
                bias[0] = Position.Bias.Forward;
                return getEndOffset() - 1;
            }
            int line = Math.min(real.getElementCount() - 1,
                model.lineOfRow(row));
            fy = alloc.y + line * h + rel % h;
            // PlainView checks the remapped y against the allocation's height before finding the logical line.
            if (fy > (long) alloc.y + alloc.height) {
                alloc = new java.awt.Rectangle(alloc.x, alloc.y, alloc.width, (int) Math.ceil(fy - alloc.y));
            }
            return super.viewToModel(fx, fy, alloc, bias);
        }
        return super.viewToModel(fx, fy, a, bias);
    }

    @Override
    protected void drawLine(int lineIndex, Graphics2D g, float x, float y) {
        super.drawLine(lineIndex, g, x, y);
        Element line = getElement().getElement(lineIndex);
        int logical = super.getElement().getElementIndex(line.getStartOffset());
        Fold fold = model.collapsedHeader(logical);
        if (fold == null) {
            return;
        }
        try {
            int p0 = line.getStartOffset();
            int p1 = line.getEndOffset() - 1;
            Segment text = new Segment();
            getDocument().getText(p0, p1 - p0, text);
            float end = Utilities.getTabbedTextWidth(text, metrics, x, this, p0);
            String label = fold.placeholder();
            int pad = 3;
            int w = metrics.stringWidth(label) + 2 * pad;
            int left = Math.round(x + end) + metrics.charWidth(' ');
            Color fg = getContainer().getForeground();
            Color bg = getContainer().getBackground();
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setColor(SyntaxStyles.blend(bg, fg, 0.12f));
                g2.fillRoundRect(left, Math.round(y) - metrics.getAscent() + 1, w, metrics.getHeight() - 2, 6, 6);
                g2.setColor(SyntaxStyles.blend(bg, fg, 0.35f));
                g2.drawRoundRect(left, Math.round(y) - metrics.getAscent() + 1, w, metrics.getHeight() - 2, 6, 6);
                g2.setColor(SyntaxStyles.blend(bg, fg, 0.75f));
                g2.drawString(label, left + pad, Math.round(y));
            } finally {
                g2.dispose();
            }
        } catch (BadLocationException ex) {
            // nothing to draw
        }
    }

    /**
     * The x range, relative to the view, where the placeholder of the collapsed fold on the logical line is
     * drawn, as {@code {from, to}}; null if the line has none.
     */
    public int[] placeholderRange(int logicalLine) {
        Fold fold = model.collapsedHeader(logicalLine);
        if (fold == null || getContainer() == null) {
            return null;
        }
        try {
            Element real = super.getElement();
            Element line = real.getElement(logicalLine);
            int p1 = line.getEndOffset() - 1;
            float x0 = getContainer().getInsets().left;
            Segment text = new Segment();
            getDocument().getText(line.getStartOffset(), p1 - line.getStartOffset(), text);
            float end = Utilities.getTabbedTextWidth(text, metrics, x0, this, line.getStartOffset());
            int left = Math.round(x0 + end) + metrics.charWidth(' ');
            return new int[] {left, left + metrics.stringWidth(fold.placeholder()) + 6};
        } catch (BadLocationException ex) {
            return null;
        }
    }

    /** The document's lines without the hidden ones. */
    static final class FoldedElement implements Element {
        private final Element root;
        private final FoldModel model;
        private final int count;

        FoldedElement(Element root, FoldModel model) {
            this.root = root;
            this.model = model;
            this.count = model.rows(root.getElementCount());
        }

        @Override
        public Document getDocument() {
            return root.getDocument();
        }

        @Override
        public Element getParentElement() {
            return root.getParentElement();
        }

        @Override
        public String getName() {
            return root.getName();
        }

        @Override
        public AttributeSet getAttributes() {
            return root.getAttributes();
        }

        @Override
        public int getStartOffset() {
            return root.getStartOffset();
        }

        @Override
        public int getEndOffset() {
            return root.getEndOffset();
        }

        @Override
        public int getElementIndex(int offset) {
            return Math.min(count - 1, model.rowOf(root.getElementIndex(offset)));
        }

        @Override
        public int getElementCount() {
            return count;
        }

        @Override
        public Element getElement(int index) {
            return root.getElement(model.lineOfRow(Math.min(index, count - 1)));
        }

        @Override
        public boolean isLeaf() {
            return false;
        }
    }
}
