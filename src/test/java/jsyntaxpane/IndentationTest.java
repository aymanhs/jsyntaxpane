package jsyntaxpane;

import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.text.PlainDocument;
import jsyntaxpane.actions.IndentAction;
import jsyntaxpane.actions.JIndentAction;
import jsyntaxpane.actions.JUnindentAction;
import jsyntaxpane.actions.PythonIndentAction;
import jsyntaxpane.actions.UnindentAction;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class IndentationTest {
    @Test
    public void tabKeyUsesDocumentPreferenceAndExistingSpaceDefault() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to initialize the editor kit");
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = editor("text/java");
            SyntaxDocument document = (SyntaxDocument) editor.getDocument();
            document.putProperty(PlainDocument.tabSizeAttribute, 4);
            editor.setText("ab");
            editor.setCaretPosition(2);
            new IndentAction().actionPerformed(editor, document, 2, null);
            assertEquals("ab  ", editor.getText());

            document.putProperty(SyntaxDocument.USE_TABS_PROPERTY, Boolean.TRUE);
            editor.setText("ab");
            editor.setCaretPosition(2);
            new IndentAction().actionPerformed(editor, document, 2, null);
            assertEquals("ab\t", editor.getText());

            document.putProperty(SyntaxDocument.USE_TABS_PROPERTY, Boolean.FALSE);
            editor.setText("\tx");
            editor.setCaretPosition(2);
            new IndentAction().actionPerformed(editor, document, 2, null);
            assertEquals("\tx   ", editor.getText());
        });
    }

    @Test
    public void blockIndentAndUnindentHandleTabsAndSpaces() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to initialize the editor kit");
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = editor("text/java");
            SyntaxDocument document = (SyntaxDocument) editor.getDocument();
            document.putProperty(PlainDocument.tabSizeAttribute, 2);
            document.putProperty(SyntaxDocument.USE_TABS_PROPERTY, Boolean.TRUE);
            editor.setText("first\nsecond\n");
            editor.selectAll();
            new IndentAction().actionPerformed(editor, document, editor.getCaretPosition(), null);
            assertEquals("\tfirst\n\tsecond\n", editor.getText());

            editor.setText("\tfirst\n  second\n");
            editor.selectAll();
            new UnindentAction().actionPerformed(editor, document, editor.getCaretPosition(), null);
            assertEquals("first\nsecond\n", editor.getText());
        });
    }

    @Test
    public void blockIndentPreservesBlankLinesAndFinalNewline() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to initialize the editor kit");
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = editor("text/java");
            SyntaxDocument document = (SyntaxDocument) editor.getDocument();
            String[] samples = {"a", "a\n", "a\n\n", "\n\n", "a\n\nb", "a\n\nb\n\n"};
            for (String sample : samples) {
                editor.setText(sample);
                editor.selectAll();
                new IndentAction().actionPerformed(editor, document, editor.getCaretPosition(), null);
                new UnindentAction().actionPerformed(editor, document, editor.getCaretPosition(), null);
                assertEquals(sample, editor.getText(), sample.replace("\n", "\\n"));
            }
            editor.setText("unchanged");
            editor.setCaretPosition(0);
            new UnindentAction().actionPerformed(editor, document, 0, null);
            assertEquals("unchanged", editor.getText());
        });
    }

    @Test
    public void rejectsUnsupportedTabWidthsBeforeEditing() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to initialize the editor kit");
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = editor("text/java");
            SyntaxDocument document = (SyntaxDocument) editor.getDocument();
            for (int width : new int[]{0, 17, 20}) {
                document.putProperty(PlainDocument.tabSizeAttribute, width);
                for (boolean useTabs : new boolean[]{false, true}) {
                    document.putProperty(SyntaxDocument.USE_TABS_PROPERTY, useTabs);
                    editor.setText("abc");
                    editor.setCaretPosition(0);
                    try {
                        new IndentAction().actionPerformed(editor, document, 0, null);
                        fail("Expected invalid tab width to be rejected: " + width);
                    } catch (IllegalArgumentException ex) {
                        assertTrue(ex.getMessage().contains("between 1 and 16"));
                    }
                    editor.selectAll();
                    try {
                        new UnindentAction().actionPerformed(editor, document, editor.getCaretPosition(), null);
                        fail("Expected invalid tab width to be rejected: " + width);
                    } catch (IllegalArgumentException ex) {
                        assertTrue(ex.getMessage().contains("between 1 and 16"));
                    }
                    assertEquals("abc", editor.getText());
                }
            }
            document.putProperty(PlainDocument.tabSizeAttribute, 16);
            document.putProperty(SyntaxDocument.USE_TABS_PROPERTY, Boolean.FALSE);
            editor.setText("x");
            editor.setCaretPosition(0);
            new IndentAction().actionPerformed(editor, document, 0, null);
            assertEquals("                x", editor.getText());
        });
    }

    @Test
    public void javaAndPythonAutoIndentPreserveExistingTabs() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to initialize the editor kit");
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane java = editor("text/java");
            SyntaxDocument javaDocument = (SyntaxDocument) java.getDocument();
            javaDocument.putProperty(SyntaxDocument.USE_TABS_PROPERTY, Boolean.TRUE);
            java.setText("\tif (true) {");
            java.setCaretPosition(java.getDocument().getLength());
            new JIndentAction().actionPerformed(java, javaDocument, java.getCaretPosition(), null);
            assertEquals("\tif (true) {\n\t\t", java.getText());
            new JUnindentAction().actionPerformed(java, javaDocument, java.getCaretPosition(), null);
            assertEquals("\tif (true) {\n\t}", java.getText());

            JEditorPane python = editor("text/python");
            SyntaxDocument pythonDocument = (SyntaxDocument) python.getDocument();
            pythonDocument.putProperty(SyntaxDocument.USE_TABS_PROPERTY, Boolean.TRUE);
            python.setText("\tif ready:");
            python.setCaretPosition(python.getDocument().getLength());
            new PythonIndentAction().actionPerformed(new ActionEvent(python, ActionEvent.ACTION_PERFORMED, ""));
            assertEquals("\tif ready:\n\t\t", python.getText());

            pythonDocument.putProperty(SyntaxDocument.USE_TABS_PROPERTY, Boolean.FALSE);
            python.setText("\tif ready:");
            python.setCaretPosition(python.getDocument().getLength());
            new PythonIndentAction().actionPerformed(new ActionEvent(python, ActionEvent.ACTION_PERFORMED, ""));
            assertEquals("\tif ready:\n\t    ", python.getText());
        });
    }

    private static JEditorPane editor(String contentType) {
        DefaultSyntaxKit.initKit();
        JEditorPane editor = new JEditorPane();
        new JScrollPane(editor);
        editor.setContentType(contentType);
        return editor;
    }
}
