/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.actions;

import java.awt.event.ActionEvent;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import jsyntaxpane.FoldingSyntaxView;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.fold.Fold;
import jsyntaxpane.fold.FoldModel;

/** The folding actions: toggle the fold at the caret, collapse everything, expand everything. */
public final class FoldActions {
    private FoldActions() {
    }

    /** Collapses or expands the fold on the caret's line, else collapses the innermost fold around the caret. */
    public static class Toggle extends DefaultSyntaxAction {
        public Toggle() {
            super("toggle-fold");
        }

        @Override
        public void actionPerformed(JTextComponent target, SyntaxDocument sDoc, int dot, ActionEvent e) {
            FoldModel model = FoldingSyntaxView.modelOf(target);
            if (model == null) {
                return;
            }
            Element root = sDoc.getDefaultRootElement();
            int line = root.getElementIndex(dot);
            if (model.foldAt(line) != null) {
                model.set(line, !model.isCollapsed(line));
                return;
            }
            Fold best = null;
            for (Fold f : model.folds()) {
                if (f.headerLine() < line && line <= f.lastHidden() && !model.isCollapsed(f.headerLine())
                        && (best == null || f.headerLine() > best.headerLine())) {
                    best = f;
                }
            }
            if (best != null) {
                model.set(best.headerLine(), true);
            }
        }
    }

    public static class CollapseAll extends DefaultSyntaxAction {
        public CollapseAll() {
            super("fold-all");
        }

        @Override
        public void actionPerformed(JTextComponent target, SyntaxDocument sDoc, int dot, ActionEvent e) {
            FoldModel model = FoldingSyntaxView.modelOf(target);
            if (model != null) {
                model.collapseAll();
            }
        }
    }

    public static class ExpandAll extends DefaultSyntaxAction {
        public ExpandAll() {
            super("unfold-all");
        }

        @Override
        public void actionPerformed(JTextComponent target, SyntaxDocument sDoc, int dot, ActionEvent e) {
            FoldModel model = FoldingSyntaxView.modelOf(target);
            if (model != null) {
                model.expandAll();
            }
        }
    }
}
