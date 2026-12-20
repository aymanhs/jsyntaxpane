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

    private static void fire(JEditorPane editor, String action) {
        editor.getActionMap().get(action).actionPerformed(new ActionEvent(editor, ActionEvent.ACTION_PERFORMED, ""));
    }
}
