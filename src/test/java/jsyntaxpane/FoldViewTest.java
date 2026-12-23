/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.awt.event.ActionEvent;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.fold.FoldModel;
import jsyntaxpane.components.LineNumbersRuler;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Collapsed folds hide lines in the editor: geometry, caret, actions, wrap. */
public class FoldViewTest {
    private static final String TEXT =
        "import a.A;\nimport a.B;\nclass K {\n  void m() {\n    x();\n  }\n  int y;\n}\n";

    private static JEditorPane editor() {
        JEditorPane editor = new JEditorPane();
        JScrollPane scroll = new JScrollPane(editor);
        scroll.setSize(600, 400);
        editor.setContentType("text/java");
        editor.setText(TEXT);
        scroll.doLayout();
        editor.setSize(600, 400);
        return editor;
    }

    private static JEditorPane foldedAtPreferredHeight() {
        JEditorPane editor = new JEditorPane();
        new JScrollPane(editor);
        editor.setBorder(null);
        editor.setContentType("text/java");
        editor.setText("import a.A;\nimport a.B;\nimport a.C;\nimport a.D;\n"
                + "class K {\n  void a() {}\n  void b() {}\n  void c() {}\n"
                + "  void d() {}\n  void e() {}\n}\n");
        editor.setSize(500, editor.getPreferredSize().height);
        return editor;
    }

    private static void run(Runnable r) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(r);
    }

    private static double y(JEditorPane editor, int line) throws Exception {
        return editor.modelToView2D(editor.getDocument().getDefaultRootElement().getElement(line).getStartOffset()).getY();
    }

    @Test
    public void importsStartCollapsedAndLinesMoveUp() throws Exception {
        run(() -> {
            try {
                JEditorPane editor = editor();
                FoldModel model = FoldingSyntaxView.modelOf(editor);
                assertNotNull(model);
                assertTrue(model.isCollapsed(0));
                assertTrue(model.isHidden(1));
                double top = y(editor, 0);
                double lh = y(editor, 2) - top;   // class K is on row 1 now
                assertTrue(lh > 0);
                assertEquals(top + lh * 2, y(editor, 3), 0.5);
                // a click on the row of "class K" lands on that line, not on a hidden one
                var root = editor.getDocument().getDefaultRootElement();
                assertEquals(2, root.getElementIndex(editor.viewToModel2D(
                        new java.awt.geom.Point2D.Double(5, top + lh * 1.5))));
                assertEquals(4, root.getElementIndex(editor.viewToModel2D(
                        new java.awt.geom.Point2D.Double(5, top + lh * 3.5))));
                int collapsedHeight = editor.getPreferredSize().height;
                model.expandAll();
                assertEquals(top + lh * 2, y(editor, 2), 0.5);
                assertTrue(editor.getPreferredSize().height > collapsedHeight);
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    public void hitTestingNearEndOfFoldedDocumentFindsVisibleLines() throws Exception {
        run(() -> {
            try {
                JEditorPane editor = foldedAtPreferredHeight();
                FoldModel model = FoldingSyntaxView.modelOf(editor);
                assertTrue(model.isHidden(1));
                var root = editor.getDocument().getDefaultRootElement();
                for (int line = 4; line < root.getElementCount(); line++) {
                    var rect = editor.modelToView2D(root.getElement(line).getStartOffset());
                    int offset = editor.viewToModel2D(new java.awt.geom.Point2D.Double(0, rect.getCenterY()));
                    assertEquals(line, root.getElementIndex(offset), "Hit testing line " + (line + 1));
                }
                assertEquals(0, editor.viewToModel2D(new java.awt.geom.Point2D.Double(0, -1)));
                assertEquals(editor.getDocument().getLength(),
                        editor.viewToModel2D(new java.awt.geom.Point2D.Double(0, editor.getHeight() + 10)));
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    public void partialGutterRepaintDrawsLinesNearEndAfterFolding() throws Exception {
        run(() -> {
            try {
                JEditorPane editor = foldedAtPreferredHeight();
                JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, editor);
                LineNumbersRuler ruler = (LineNumbersRuler) scroll.getRowHeader().getView();
                ruler.setSize(ruler.getPreferredSize().width, editor.getHeight());
                var line = editor.getDocument().getDefaultRootElement().getElement(9);
                var rect = editor.modelToView2D(line.getStartOffset()).getBounds();
                // start the clip inside the glyphs: where they sit in the row depends on the font
                BufferedImage full = new BufferedImage(ruler.getWidth(), ruler.getHeight(), BufferedImage.TYPE_INT_RGB);
                var fullGraphics = full.createGraphics();
                try {
                    ruler.paint(fullGraphics);
                } finally {
                    fullGraphics.dispose();
                }
                int firstInk = -1;
                for (int y = rect.y; y < rect.y + rect.height && firstInk < 0; y++) {
                    for (int x = ruler.getInsets().left; x < ruler.getWidth() - 14; x++) {
                        if (full.getRGB(x, y) != ruler.getBackground().getRGB()) {
                            firstInk = y;
                            break;
                        }
                    }
                }
                assertTrue(firstInk >= 0, "The line number is drawn by a full repaint");
                int clipY = firstInk + 1;
                BufferedImage image = new BufferedImage(ruler.getWidth(), ruler.getHeight(), BufferedImage.TYPE_INT_RGB);
                var graphics = image.createGraphics();
                try {
                    graphics.setClip(0, clipY, ruler.getWidth(), rect.y + rect.height - clipY);
                    ruler.paint(graphics);
                } finally {
                    graphics.dispose();
                }
                boolean ink = false;
                for (int y = clipY; y < rect.y + rect.height; y++) {
                    for (int x = ruler.getInsets().left; x < ruler.getWidth() - 14; x++) {
                        ink |= image.getRGB(x, y) != ruler.getBackground().getRGB();
                    }
                }
                assertTrue(ink, "A clipped repaint must draw the visible line number");
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    public void toggleActionFoldsTheBlockAndMovesTheCaretOut() throws Exception {
        run(() -> {
            try {
                JEditorPane editor = editor();
                FoldModel model = FoldingSyntaxView.modelOf(editor);
                int inside = TEXT.indexOf("x();");
                editor.setCaretPosition(inside);
                javax.swing.Action toggle = editor.getActionMap().get("toggle-fold");
                assertNotNull(toggle);
                toggle.actionPerformed(new ActionEvent(editor, 0, "toggle-fold"));
                assertTrue(model.isCollapsed(3));
                assertTrue(model.isHidden(4));
                assertTrue(model.isHidden(5));
                assertFalse(model.isHidden(6));
                // caret left the hidden lines, at the end of the header line
                assertEquals(TEXT.indexOf("void m() {") + "void m() {".length(), editor.getCaretPosition());
                // moving the caret into the hidden lines expands it
                editor.setCaretPosition(inside);
                assertFalse(model.isHidden(4));
                assertFalse(model.isCollapsed(3));
                // fold all / unfold all
                editor.getActionMap().get("fold-all").actionPerformed(new ActionEvent(editor, 0, "fold-all"));
                assertTrue(model.isCollapsed(2));
                assertTrue(model.isHidden(3));
                editor.getActionMap().get("unfold-all").actionPerformed(new ActionEvent(editor, 0, "unfold-all"));
                assertFalse(model.hasHidden());
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    public void typingInHiddenTextExpandsAndEditsKeepFoldsInPlace() throws Exception {
        run(() -> {
            try {
                JEditorPane editor = editor();
                FoldModel model = FoldingSyntaxView.modelOf(editor);
                model.set(3, true);
                // an edit before the fold: it stays collapsed, on its moved line
                editor.getDocument().insertString(0, "// top\n", null);
                assertTrue(model.isCollapsed(4));
                assertTrue(model.isHidden(5));
                // an edit inside the hidden lines shows them
                int inside = editor.getText().indexOf("x();");
                editor.getDocument().insertString(inside, "y();", null);
                assertFalse(model.isHidden(5));
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    public void replacingDocumentWithCollapsedFolds() throws Exception {
        run(() -> {
            JEditorPane editor = editor();
            editor.setText("import a.A;\n".repeat(30) + "class K {}\n");
            FoldModel model = FoldingSyntaxView.modelOf(editor);
            assertTrue(model.isHidden(1));
            SwingUtilities.updateComponentTreeUI(editor);
            BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
            var graphics = image.createGraphics();
            try {
                editor.paint(graphics);
            } finally {
                graphics.dispose();
            }
            editor.selectAll();
            editor.replaceSelection("class Replacement {}\n");
            assertEquals("class Replacement {}\n", editor.getText());
            assertFalse(model.hasHidden());
        });
    }

    @Test
    public void removingLinesBeforeFoldKeepsTheMovedFold() throws Exception {
        run(() -> {
            try {
                JEditorPane editor = editor();
                String prefix = "// before\n".repeat(50);
                editor.setText(prefix + "import a.A;\n".repeat(30) + "class K {}\n");
                FoldModel model = FoldingSyntaxView.modelOf(editor);
                assertTrue(model.isCollapsed(50));
                SwingUtilities.updateComponentTreeUI(editor);
                editor.getDocument().remove(0, prefix.length());
                assertTrue(model.isCollapsed(0));
                assertTrue(model.isHidden(1));
                assertFalse(model.isHidden(30));
                double lineHeight = editor.getFontMetrics(editor.getFont()).getHeight();
                assertEquals(lineHeight, y(editor, 30) - y(editor, 0), 0.5);
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    public void wrapDisablesFolding() throws Exception {
        run(() -> {
            JEditorPane editor = editor();
            assertNotNull(FoldingSyntaxView.modelOf(editor));
            DefaultSyntaxKit.setWordWrap(editor, true);
            assertNull(FoldingSyntaxView.modelOf(editor));
            DefaultSyntaxKit.setWordWrap(editor, false);
            assertNotNull(FoldingSyntaxView.modelOf(editor));
        });
    }
}
