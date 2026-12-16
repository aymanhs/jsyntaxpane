package jsyntaxpane;

import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import jsyntaxpane.actions.DocumentSearchData;
import jsyntaxpane.lexers.JavaLexer;
import org.junit.Test;

import static org.junit.Assert.*;

public class DocumentSearchDataTest {

    @Test
    public void findsNextAndWrapsOnlyWhenEnabled() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea editor = editor("one TWO one");
            DocumentSearchData search = DocumentSearchData.getFromEditor(editor);
            search.setPattern("one", false, false);
            search.setWrap(false);
            editor.setCaretPosition(0);

            assertTrue(search.doFindNext(editor));
            assertEquals(8, editor.getSelectionStart());
            assertEquals("one", editor.getSelectedText());
            assertFalse(search.doFindNext(editor));

            search.setWrap(true);
            assertTrue(search.doFindNext(editor));
            assertEquals(0, editor.getSelectionStart());
            assertEquals("one", editor.getSelectedText());
        });
    }

    @Test
    public void searchesLiterallyOrAsRegexAndRespectsCase() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea editor = editor("A.b aXb a.b");
            DocumentSearchData search = DocumentSearchData.getFromEditor(editor);
            editor.setCaretPosition(editor.getDocument().getLength());
            search.setPattern("a.b", false, true);

            assertTrue(search.doFindNext(editor));
            assertEquals("A.b", editor.getSelectedText());
            assertTrue(search.doFindNext(editor));
            assertEquals(8, editor.getSelectionStart());

            search.setPattern("a.b", true, false);
            editor.setCaretPosition(0);
            assertTrue(search.doFindNext(editor));
            assertEquals("aXb", editor.getSelectedText());
        });
    }

    @Test
    public void findsPreviousMatchFromCurrentSelection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea editor = editor("one two one end");
            DocumentSearchData search = DocumentSearchData.getFromEditor(editor);
            search.setPattern("one", false, false);
            editor.setCaretPosition(editor.getDocument().getLength());
            assertTrue(search.doFindPrev(editor));
            assertEquals(8, editor.getSelectionStart());
            assertTrue(search.doFindPrev(editor));
            assertEquals(0, editor.getSelectionStart());
            assertFalse(search.doFindPrev(editor));
        });
    }

    @Test
    public void replaceAllSupportsRegexGroupsAndLeavesUnmatchedText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea editor = editor("cat-12 dog-3 cat-45");
            DocumentSearchData search = DocumentSearchData.getFromEditor(editor);
            search.setPattern("cat-(\\d+)", true, false);
            search.doReplaceAll(editor, "item-$1");
            assertEquals("item-12 dog-3 item-45", editor.getText());
        });
    }

    private static JTextArea editor(String text) {
        JTextArea editor = new JTextArea();
        editor.setDocument(new SyntaxDocument(new JavaLexer()));
        editor.setText(text);
        return editor;
    }
}
