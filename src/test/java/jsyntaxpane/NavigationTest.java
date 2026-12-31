/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.actions.GoToDefinitionAction;
import jsyntaxpane.lexers.RuleLexer;
import jsyntaxpane.outline.OutlineNode;
import jsyntaxpane.outline.Symbols;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Go to definition, usages and navigating back, which work from the outline and the tokens. */
public class NavigationTest {
    private static final String TEXT = """
            class A {
              void run() { helper(); }
              void helper() {}
            }
            class B {
              void run() { new A().run(); }
            }
            """;

    private static SyntaxDocument doc(String text) throws Exception {
        SyntaxDocument doc = new SyntaxDocument(RuleLexer.bundled("java").newLexer());
        doc.insertString(0, text, null);
        return doc;
    }

    @Test
    public void definitionsAreFoundByNameAndTheNearestScopeComesFirst() throws Exception {
        SyntaxDocument doc = doc(TEXT);
        Symbols.Target helper = Symbols.resolve(doc, TEXT.indexOf("helper();") + 2);
        assertEquals("helper", helper.name());
        assertEquals(1, helper.definitions().size());
        assertEquals(TEXT.indexOf("helper() {}"), helper.definitions().get(0).nameStart());
        assertFalse(helper.onDeclaration());

        // run is declared in A and in B; from inside B the B one is first
        Symbols.Target run = Symbols.resolve(doc, TEXT.indexOf(".run()") + 2);
        assertEquals("run", run.name(), "the call new A().run()");
        List<OutlineNode> found = run.definitions();
        assertEquals(2, found.size());
        assertEquals(TEXT.indexOf("run()", TEXT.indexOf("class B")), found.get(0).nameStart(), "B.run is nearer");

        // on a declaration the entry itself is left out
        Symbols.Target onDeclaration = Symbols.resolve(doc, TEXT.indexOf("helper() {}") + 1);
        assertTrue(onDeclaration.onDeclaration());
        assertTrue(onDeclaration.definitions().isEmpty());

        assertEquals(null, Symbols.resolve(doc, TEXT.indexOf("{")), "a brace is not a name");
    }

    @Test
    public void usagesListEveryTokenOfThatName() throws Exception {
        SyntaxDocument doc = doc(TEXT);
        assertEquals(List.of(TEXT.indexOf("helper();"), TEXT.indexOf("helper() {}")), Symbols.usages(doc, "helper"));
        assertEquals(3, Symbols.usages(doc, "run").size());
    }

    @Test
    public void actionsJumpAndComeBack() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = new JEditorPane();
            editor.setContentType("text/java");
            editor.setText(TEXT);
            int call = TEXT.indexOf("helper();") + 1;
            editor.setCaretPosition(call);
            assertNotNull(editor.getActionMap().get("goto-definition"));
            fire(editor, "goto-definition");
            assertEquals("helper", editor.getSelectedText());
            assertEquals(TEXT.indexOf("helper() {}"), editor.getSelectionStart());
            fire(editor, "navigate-back");
            assertEquals(call, editor.getCaretPosition());

            JEditorPane plain = new JEditorPane();
            plain.setContentType("text/plain");
            assertEquals(null, plain.getActionMap().get("goto-definition"), "no outline, no navigation");
        });
    }

    @Test
    public void ctrlClickJumpsToTheDefinition() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            javax.swing.JFrame frame = new javax.swing.JFrame();
            JEditorPane editor = new JEditorPane();
            editor.setContentType("text/java");
            editor.setText(TEXT);
            frame.add(new javax.swing.JScrollPane(editor));
            frame.setSize(500, 300);
            frame.setVisible(true);
            try {
                java.awt.geom.Rectangle2D at = editor.modelToView2D(TEXT.indexOf("helper();") + 2);
                java.awt.Point point = new java.awt.Point((int) at.getCenterX(), (int) at.getCenterY());
                java.awt.event.MouseEvent click = new java.awt.event.MouseEvent(editor,
                        java.awt.event.MouseEvent.MOUSE_CLICKED, 0, java.awt.event.InputEvent.CTRL_DOWN_MASK,
                        point.x, point.y, 1, false, java.awt.event.MouseEvent.BUTTON1);
                for (java.awt.event.MouseListener l : editor.getMouseListeners()) {
                    l.mouseClicked(click);
                }
                assertEquals(TEXT.indexOf("helper() {}"), editor.getSelectionStart());
            } catch (javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    public void definitionPopupStaysAtVisibleEditorWhenScrolled() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            javax.swing.JFrame frame = new javax.swing.JFrame();
            JEditorPane editor = new JEditorPane();
            editor.setContentType("text/java");
            String text = "class A { void helper() {} void helper(int n) {}\n"
                    + "\n".repeat(150) + " ".repeat(120) + "void run() { helper(); }\n}" + "\n".repeat(150);
            editor.setText(text);
            frame.add(new javax.swing.JScrollPane(editor));
            frame.setBounds(100, 100, 800, 300);
            frame.setVisible(true);
            try {
                int call = text.indexOf("helper();") + 2;
                java.awt.Rectangle at = editor.modelToView2D(call).getBounds();
                editor.scrollRectToVisible(at);
                assertTrue(editor.getVisibleRect().y > 100);
                assertTrue(editor.getVisibleRect().x > 100);
                var viewport = (javax.swing.JViewport) editor.getParent();
                viewport.setViewPosition(new java.awt.Point(editor.getVisibleRect().x, at.y - 120));
                java.awt.Point point = new java.awt.Point((int) at.getCenterX(), (int) at.getCenterY());
                java.awt.event.MouseEvent click = new java.awt.event.MouseEvent(editor,
                        java.awt.event.MouseEvent.MOUSE_CLICKED, 0, java.awt.event.InputEvent.CTRL_DOWN_MASK,
                        point.x, point.y, 1, false, java.awt.event.MouseEvent.BUTTON1);
                for (java.awt.event.MouseListener listener : editor.getMouseListeners()) {
                    listener.mouseClicked(click);
                }
                javax.swing.JPopupMenu popup = (javax.swing.JPopupMenu) java.util.Arrays.stream(
                        javax.swing.MenuSelectionManager.defaultManager().getSelectedPath())
                        .filter(javax.swing.JPopupMenu.class::isInstance).findFirst().orElseThrow();
                java.awt.Rectangle clicked = editor.modelToView2D(editor.viewToModel2D(point)).getBounds();
                java.awt.Point anchor = new java.awt.Point(clicked.x, clicked.y + clicked.height);
                SwingUtilities.convertPointToScreen(anchor, editor);
                java.awt.Point layer = frame.getLayeredPane().getLocationOnScreen();
                java.awt.Point popupAt = popup.getLocationOnScreen();
                assertEquals(Math.min(anchor.x, layer.x + frame.getLayeredPane().getWidth() - popup.getWidth()),
                        popupAt.x);
                assertEquals(anchor.y, popupAt.y);
                assertTrue(new java.awt.Rectangle(frame.getLayeredPane().getLocationOnScreen(),
                        frame.getLayeredPane().getSize()).contains(
                        new java.awt.Rectangle(popup.getLocationOnScreen(), popup.getPreferredSize())),
                        "the popup stays inside the editor's window");
                popup.setVisible(false);

                editor.scrollRectToVisible(at);
                viewport.setViewPosition(new java.awt.Point(editor.getVisibleRect().x,
                        at.y - editor.getVisibleRect().height + at.height));
                for (java.awt.event.MouseListener listener : editor.getMouseListeners()) {
                    listener.mouseClicked(click);
                }
                popup = currentPopup();
                popupAt = popup.getLocationOnScreen();
                anchor = new java.awt.Point(clicked.x, clicked.y);
                SwingUtilities.convertPointToScreen(anchor, editor);
                assertEquals(anchor.y - popup.getHeight(), popupAt.y);
                popup.setVisible(false);
            } catch (javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    public void definitionPopupSupportsKeyboardNavigationAndDismissal() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            javax.swing.JFrame frame = new javax.swing.JFrame();
            JEditorPane editor = new JEditorPane();
            String text = "class A { void helper() {} void helper(int n) {} void run() { helper(); } }";
            int call = text.indexOf("helper();") + 2;
            editor.setContentType("text/java");
            editor.setText(text);
            frame.add(new javax.swing.JScrollPane(editor));
            frame.setSize(800, 300);
            frame.setVisible(true);
            try {
                assertTrue(GoToDefinitionAction.jump(editor, (SyntaxDocument) editor.getDocument(), call));
                javax.swing.JPopupMenu popup = currentPopup();
                assertTrue(popup.isShowing());
                assertTrue(new java.awt.Rectangle(frame.getLayeredPane().getLocationOnScreen(),
                        frame.getLayeredPane().getSize()).contains(
                        new java.awt.Rectangle(popup.getLocationOnScreen(), popup.getPreferredSize())),
                        "the popup stays inside the editor's window");
                javax.swing.JPanel panel = (javax.swing.JPanel) popup.getComponent(0);
                javax.swing.JScrollPane scroll = (javax.swing.JScrollPane) ((java.awt.BorderLayout) panel.getLayout())
                        .getLayoutComponent(java.awt.BorderLayout.CENTER);
                javax.swing.JList<?> list = (javax.swing.JList<?>) scroll.getViewport().getView();
                assertEquals(2, list.getModel().getSize());
                list.setSelectedIndex(1);
                press(list, java.awt.event.KeyEvent.VK_ENTER);
                assertEquals(text.indexOf("helper(int n)"), editor.getSelectionStart());
                assertEquals("helper", editor.getSelectedText());
                assertTrue(GoToDefinitionAction.jump(editor, (SyntaxDocument) editor.getDocument(), call));
                popup = currentPopup();
                panel = (javax.swing.JPanel) popup.getComponent(0);
                scroll = (javax.swing.JScrollPane) ((java.awt.BorderLayout) panel.getLayout())
                        .getLayoutComponent(java.awt.BorderLayout.CENTER);
                list = (javax.swing.JList<?>) scroll.getViewport().getView();
                press(list, java.awt.event.KeyEvent.VK_ESCAPE);
                assertEquals(0, javax.swing.MenuSelectionManager.defaultManager().getSelectedPath().length);
            } finally {
                javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath();
                frame.dispose();
            }
        });
    }

    @Test
    public void usagesPopupOpensBelowCaret() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            javax.swing.JFrame frame = new javax.swing.JFrame();
            JEditorPane editor = new JEditorPane();
            editor.setContentType("text/java");
            editor.setText(TEXT);
            frame.add(new javax.swing.JScrollPane(editor));
            frame.setBounds(100, 100, 800, 300);
            frame.setVisible(true);
            try {
                int at = TEXT.indexOf("helper() {}") + 2;
                editor.setCaretPosition(at);
                fire(editor, "find-usages");
                javax.swing.JPopupMenu popup = currentPopup();
                java.awt.Rectangle caret = editor.modelToView2D(at).getBounds();
                java.awt.Point below = new java.awt.Point(caret.x, caret.y + caret.height);
                SwingUtilities.convertPointToScreen(below, editor);
                assertEquals(below, popup.getLocationOnScreen());
            } catch (javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            } finally {
                javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath();
                frame.dispose();
            }
        });
    }

    private static void press(javax.swing.JList<?> list, int key) {
        var event = new java.awt.event.KeyEvent(list, java.awt.event.KeyEvent.KEY_PRESSED, 0, 0, key,
                java.awt.event.KeyEvent.CHAR_UNDEFINED);
        for (var listener : list.getKeyListeners()) listener.keyPressed(event);
    }

    private static javax.swing.JPopupMenu currentPopup() {
        return (javax.swing.JPopupMenu) java.util.Arrays.stream(
                javax.swing.MenuSelectionManager.defaultManager().getSelectedPath())
                .filter(javax.swing.JPopupMenu.class::isInstance).findFirst().orElseThrow();
    }

    private static void fire(JEditorPane editor, String action) {
        editor.getActionMap().get(action).actionPerformed(new ActionEvent(editor, ActionEvent.ACTION_PERFORMED, ""));
    }
}
