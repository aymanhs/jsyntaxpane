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

/** The outline panel: it shows the tree, moves the caret and follows it. */
public class OutlinePanelTest {
    private static final String TEXT = "class A {\n  int f;\n  void m() {}\n}\nclass B {}\n";

    @Test
    public void showsSelectsAndFollows() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = new JEditorPane();
            editor.setContentType("text/java");
            editor.setText(TEXT);
            jsyntaxpane.components.OutlinePanel viewer = new jsyntaxpane.components.OutlinePanel(editor);
            try {
                DefaultMutableTreeNode root = (DefaultMutableTreeNode) viewer.getTree().getModel().getRoot();
                assertEquals(2, root.getChildCount());
                assertEquals(3, viewer.getTree().getRowCount(), "fields are hidden by default: A, m, B");

                // picking an entry moves the caret to its name
                viewer.getTree().setSelectionRow(1);
                assertEquals(TEXT.indexOf("m()"), editor.getSelectionStart());
                assertEquals(TEXT.indexOf("m()") + 1, editor.getSelectionEnd());

                // moving the caret selects the innermost entry around it
                editor.setCaretPosition(TEXT.indexOf("class B") + 2);
                viewer.followCaret();
                Object selected = ((DefaultMutableTreeNode) viewer.getTree().getSelectionPath().getLastPathComponent())
                        .getUserObject();
                assertEquals("B", ((OutlineNode) selected).name());

                // a hidden entry selects the entry around it
                editor.setCaretPosition(TEXT.indexOf("int f"));
                viewer.followCaret();
                assertEquals("A", ((OutlineNode) ((DefaultMutableTreeNode) viewer.getTree().getSelectionPath()
                        .getLastPathComponent()).getUserObject()).name());
                viewer.setShown(jsyntaxpane.components.OutlinePanel.Group.FIELDS, true);
                assertEquals(4, viewer.getTree().getRowCount(), "with fields: A, f, m, B");
                viewer.setShown(jsyntaxpane.components.OutlinePanel.Group.FIELDS, false);

                // the filter keeps matches and their parents
                viewer.setFilter("m");
                assertEquals(2, viewer.getTree().getRowCount(), "A (parent of m) and m");
                viewer.setFilter("");

                // an edit rebuilds the tree
                editor.getDocument().insertString(0, "class Z {}\n", null);
                viewer.refresh();
                assertEquals(3, ((DefaultMutableTreeNode) viewer.getTree().getModel().getRoot()).getChildCount());

                // a language without an outline says so
                editor.setContentType("text/plain");
                assertTrue(viewer.getTree().getModel().getRoot().toString().contains("no outline"));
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

    @Test
    public void dockedPanelSplitsTheEditorAndRestoresIt() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = new JEditorPane();
            javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(editor);
            javax.swing.JPanel host = new javax.swing.JPanel(new java.awt.BorderLayout());
            host.add(scroll, java.awt.BorderLayout.CENTER);
            editor.setContentType("text/java");
            editor.setText(TEXT);
            DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
            assertTrue(kit.toggleComponent(editor, "jsyntaxpane.components.OutlineComponent"));
            javax.swing.JSplitPane split = (javax.swing.JSplitPane) host.getComponent(0);
            assertEquals(scroll, split.getLeftComponent());
            assertTrue(split.getRightComponent() instanceof jsyntaxpane.components.OutlinePanel);
            assertTrue(!kit.toggleComponent(editor, "jsyntaxpane.components.OutlineComponent"));
            assertEquals(scroll, host.getComponent(0));
            assertEquals(java.awt.BorderLayout.CENTER, ((java.awt.BorderLayout) host.getLayout()).getConstraints(scroll));
        });
    }

    @Test
    public void dockingWorksInAGroupLayout() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = new JEditorPane();
            javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(editor);
            javax.swing.JPanel host = new javax.swing.JPanel();
            javax.swing.GroupLayout layout = new javax.swing.GroupLayout(host);
            host.setLayout(layout);
            layout.setHorizontalGroup(layout.createParallelGroup().addComponent(scroll));
            layout.setVerticalGroup(layout.createParallelGroup().addComponent(scroll));
            editor.setContentType("text/java");
            DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
            assertTrue(kit.toggleComponent(editor, "jsyntaxpane.components.OutlineComponent"));
            assertTrue(host.getComponent(0) instanceof javax.swing.JSplitPane);
            assertTrue(!kit.toggleComponent(editor, "jsyntaxpane.components.OutlineComponent"));
            assertEquals(scroll, host.getComponent(0));
        });
    }

    @Test
    public void breadcrumbsShowTheCaretPathAndNavigate() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = new JEditorPane();
            javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(editor);
            javax.swing.JPanel host = new javax.swing.JPanel(new java.awt.BorderLayout());
            host.add(scroll, java.awt.BorderLayout.CENTER);
            editor.setContentType("text/java");
            editor.setText(TEXT);
            DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
            assertTrue(kit.toggleComponent(editor, "jsyntaxpane.components.BreadcrumbComponent"));
            jsyntaxpane.components.BreadcrumbBar bar = null;
            for (java.awt.Component c : ((java.awt.Container) host.getComponent(0)).getComponents()) {
                if (c instanceof jsyntaxpane.components.BreadcrumbBar b) {
                    bar = b;
                }
            }
            assertTrue(bar != null, "the bar is docked above the editor");
            editor.setCaretPosition(TEXT.indexOf("void m") + 6);
            bar.update(false);
            assertEquals(java.util.List.of("A", "m"), bar.getPath().stream().map(OutlineNode::name).toList());
            editor.setCaretPosition(TEXT.indexOf("class B") + 8);
            bar.update(false);
            assertEquals(java.util.List.of("B"), bar.getPath().stream().map(OutlineNode::name).toList());
            // clicking the first segment selects its name
            javax.swing.JLabel first = null;
            for (java.awt.Component c : bar.getComponents()) {
                if (c instanceof javax.swing.JLabel l && l.getIcon() != null) {
                    first = l;
                    break;
                }
            }
            for (java.awt.event.MouseListener l : first.getMouseListeners()) {
                l.mouseClicked(new java.awt.event.MouseEvent(first, java.awt.event.MouseEvent.MOUSE_CLICKED, 0, 0, 1, 1, 1, false));
            }
            assertEquals("B", editor.getSelectedText());
            assertTrue(!kit.toggleComponent(editor, "jsyntaxpane.components.BreadcrumbComponent"));
            assertEquals(scroll, host.getComponent(0));
        });
    }

    @Test
    public void outlinePanelAndBreadcrumbsCanBeToggledInAnyOrder() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        String outline = "jsyntaxpane.components.OutlineComponent";
        String crumbs = "jsyntaxpane.components.BreadcrumbComponent";
        for (boolean outlineFirst : new boolean[] {true, false}) {
            SwingUtilities.invokeAndWait(() -> {
                JEditorPane editor = new JEditorPane();
                javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(editor);
                javax.swing.JPanel host = new javax.swing.JPanel(new java.awt.BorderLayout());
                host.add(scroll, java.awt.BorderLayout.CENTER);
                editor.setContentType("text/java");
                DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
                kit.toggleComponent(editor, outlineFirst ? outline : crumbs);
                kit.toggleComponent(editor, outlineFirst ? crumbs : outline);
                kit.toggleComponent(editor, outlineFirst ? outline : crumbs);
                kit.toggleComponent(editor, outlineFirst ? crumbs : outline);
                assertEquals(scroll, host.getComponent(0), "the scroll pane is back after both are removed");
                assertEquals(1, host.getComponentCount());
            });
        }
    }

    @Test
    public void panelFollowsTheEditorColors() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = new JEditorPane();
            editor.setContentType("text/java");
            editor.setText(TEXT);
            editor.setBackground(new java.awt.Color(0x1e1e1e));
            editor.setForeground(new java.awt.Color(0xdddddd));
            jsyntaxpane.components.OutlinePanel panel = new jsyntaxpane.components.OutlinePanel(editor);
            try {
                assertEquals(new java.awt.Color(0x1e1e1e), panel.getTree().getBackground());
                assertEquals(new java.awt.Color(0xdddddd), panel.getTree().getForeground());
                editor.setBackground(java.awt.Color.WHITE);
                assertEquals(java.awt.Color.WHITE, panel.getTree().getBackground(), "a theme switch is followed");
            } finally {
                panel.dispose();
            }
        });
    }
}
