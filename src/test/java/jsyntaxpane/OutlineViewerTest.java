/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import jsyntaxpane.outline.OutlineNode;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** The tester's outline window: it shows the tree, moves the caret and follows it. */
public class OutlineViewerTest {
    private static final String TEXT = "class A {\n  int f;\n  void m() {}\n}\nclass B {}\n";

    @Test
    public void showsSelectsAndFollows() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = new JEditorPane();
            editor.setContentType("text/java");
            editor.setText(TEXT);
            OutlineViewer viewer = new OutlineViewer(editor);
            try {
                DefaultMutableTreeNode root = (DefaultMutableTreeNode) viewer.panel.getTree().getModel().getRoot();
                assertEquals(2, root.getChildCount());
                assertEquals(3, viewer.panel.getTree().getRowCount(), "fields are hidden by default: A, m, B");

                // picking an entry moves the caret to its name
                viewer.panel.getTree().setSelectionRow(1);
                assertEquals(TEXT.indexOf("m()"), editor.getSelectionStart());
                assertEquals(TEXT.indexOf("m()") + 1, editor.getSelectionEnd());

                // moving the caret selects the innermost entry around it
                editor.setCaretPosition(TEXT.indexOf("class B") + 2);
                viewer.panel.followCaret();
                Object selected = ((DefaultMutableTreeNode) viewer.panel.getTree().getSelectionPath().getLastPathComponent())
                        .getUserObject();
                assertEquals("B", ((OutlineNode) selected).name());

                // a hidden entry selects the entry around it
                editor.setCaretPosition(TEXT.indexOf("int f"));
                viewer.panel.followCaret();
                assertEquals("A", ((OutlineNode) ((DefaultMutableTreeNode) viewer.panel.getTree().getSelectionPath()
                        .getLastPathComponent()).getUserObject()).name());
                viewer.panel.setShown(jsyntaxpane.components.OutlinePanel.Group.FIELDS, true);
                assertEquals(4, viewer.panel.getTree().getRowCount(), "with fields: A, f, m, B");
                viewer.panel.setShown(jsyntaxpane.components.OutlinePanel.Group.FIELDS, false);

                // the filter keeps matches and their parents
                viewer.panel.setFilter("m");
                assertEquals(2, viewer.panel.getTree().getRowCount(), "A (parent of m) and m");
                viewer.panel.setFilter("");

                // an edit rebuilds the tree
                editor.getDocument().insertString(0, "class Z {}\n", null);
                viewer.panel.refresh();
                assertEquals(3, ((DefaultMutableTreeNode) viewer.panel.getTree().getModel().getRoot()).getChildCount());

                // a language without an outline says so
                editor.setContentType("text/plain");
                assertTrue(viewer.panel.getTree().getModel().getRoot().toString().contains("no outline"));
            } catch (javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            } finally {
                viewer.dispose();
            }
        });
    }

    @Test
    public void showOutlineActionOpensAFilterPopupForLanguagesWithAnOutline() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = new JEditorPane();
            editor.setContentType("text/java");
            editor.setText(TEXT);
            assertTrue(editor.getActionMap().get("show-outline") != null, "java has an outline action");
            editor.getActionMap().get("show-outline").actionPerformed(
                    new java.awt.event.ActionEvent(editor, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
            javax.swing.JDialog popup = null;
            for (java.awt.Window w : java.awt.Window.getWindows()) {
                if (w instanceof javax.swing.JDialog d && d.getContentPane() instanceof jsyntaxpane.components.OutlinePanel) {
                    popup = d;
                }
            }
            assertTrue(popup != null && popup.isVisible());
            popup.dispose();

            JEditorPane plain = new JEditorPane();
            plain.setContentType("text/plain");
            assertTrue(plain.getActionMap().get("show-outline") == null, "plain text has none");
        });
    }
}
