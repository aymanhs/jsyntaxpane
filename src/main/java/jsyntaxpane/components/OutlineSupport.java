/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import javax.swing.BoxLayout;
import javax.swing.GroupLayout;
import javax.swing.JEditorPane;
import javax.swing.JSplitPane;
import javax.swing.text.BadLocationException;
import jsyntaxpane.outline.OutlineNode;

/** What the outline components share: moving the caret to an entry and docking next to an editor. */
final class OutlineSupport {
    private OutlineSupport() {}

    /** Selects the name of the entry in the editor and scrolls to it. */
    static void goTo(JEditorPane editor, OutlineNode node) throws BadLocationException {
        int length = editor.getDocument().getLength();
        editor.setCaretPosition(Math.min(node.nameStart(), length));
        editor.moveCaretPosition(Math.min(node.nameEnd(), length));
        java.awt.geom.Rectangle2D view = editor.modelToView2D(node.nameStart());
        if (view != null) { // null while the editor is not laid out
            editor.scrollRectToVisible(view.getBounds());
        }
    }

    /** Puts {@code with} where {@code old} is in {@code parent}; false if the layout cannot do that. */
    static boolean swap(Container parent, Component old, Component with) {
        java.awt.LayoutManager layout = parent.getLayout();
        if (parent instanceof JSplitPane pane) {
            if (pane.getLeftComponent() == old) {
                pane.setLeftComponent(with);
            } else {
                pane.setRightComponent(with);
            }
        } else if (layout instanceof GroupLayout group) {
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
