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
                DefaultMutableTreeNode root = (DefaultMutableTreeNode) viewer.tree.getModel().getRoot();
                assertEquals(2, root.getChildCount());
                assertEquals(3, viewer.tree.getRowCount(), "fields are hidden by default: A, m, B");

                // picking an entry moves the caret to its name
                viewer.tree.setSelectionRow(1);
                assertEquals(TEXT.indexOf("m()"), editor.getSelectionStart());
                assertEquals(TEXT.indexOf("m()") + 1, editor.getSelectionEnd());

                // moving the caret selects the innermost entry around it
                editor.setCaretPosition(TEXT.indexOf("class B") + 2);
                viewer.followCaret();
                Object selected = ((DefaultMutableTreeNode) viewer.tree.getSelectionPath().getLastPathComponent())
                        .getUserObject();
                assertEquals("B", ((OutlineNode) selected).name());

                // a hidden entry selects the entry around it
                editor.setCaretPosition(TEXT.indexOf("int f"));
                viewer.followCaret();
                assertEquals("A", ((OutlineNode) ((DefaultMutableTreeNode) viewer.tree.getSelectionPath()
                        .getLastPathComponent()).getUserObject()).name());
                viewer.setShowFields(true);
                assertEquals(4, viewer.tree.getRowCount(), "with fields: A, f, m, B");
                viewer.setShowFields(false);

                // an edit rebuilds the tree
                editor.getDocument().insertString(0, "class Z {}\n", null);
                viewer.refresh();
                assertEquals(3, ((DefaultMutableTreeNode) viewer.tree.getModel().getRoot()).getChildCount());

                // a language without an outline says so
                editor.setContentType("text/plain");
                assertTrue(viewer.tree.getModel().getRoot().toString().contains("no outline"));
            } catch (javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            } finally {
                viewer.dispose();
            }
        });
    }
}
