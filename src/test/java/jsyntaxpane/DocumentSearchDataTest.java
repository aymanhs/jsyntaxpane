package jsyntaxpane;

import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import jsyntaxpane.actions.DocumentSearchData;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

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
            search.setWrap(false);
            editor.setCaretPosition(editor.getDocument().getLength());
            assertTrue(search.doFindPrev(editor));
            assertEquals(8, editor.getSelectionStart());
            assertTrue(search.doFindPrev(editor));
            assertEquals(0, editor.getSelectionStart());
            assertFalse(search.doFindPrev(editor));
        });
    }

    @Test
    public void findsPreviousMatchEndingAtCaretAndWrapsWhenEnabled() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea editor = editor("one one");
            DocumentSearchData search = DocumentSearchData.getFromEditor(editor);
            search.setPattern("one", false, false);
            search.setWrap(false);
            editor.setCaretPosition(3);
            assertTrue(search.doFindPrev(editor));
            assertEquals(0, editor.getSelectionStart());
            assertFalse(search.doFindPrev(editor));

            search.setWrap(true);
            assertTrue(search.doFindPrev(editor));
            assertEquals(4, editor.getSelectionStart());
            assertTrue(search.doFindPrev(editor));
            assertEquals(0, editor.getSelectionStart());
        });
    }

    @Test
    public void regexSearchUsesWholeDocumentAndStopsAtEndWithoutWrap() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea editor = editor("one two");
            DocumentSearchData search = DocumentSearchData.getFromEditor(editor);
            search.setWrap(false);
            search.setPattern("^", true, false);
            editor.setCaretPosition(2);
            assertFalse(search.doFindNext(editor));

            search.setPattern("$", true, false);
            editor.setCaretPosition(0);
            assertTrue(search.doFindNext(editor));
            assertEquals(editor.getDocument().getLength(), editor.getCaretPosition());
            assertFalse(search.doFindNext(editor));
            assertFalse(search.doFindPrev(editor));
        });
    }

    @Test
    public void replaceAllOnEmptyDocumentDoesNotFail() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea editor = editor("");
            DocumentSearchData search = DocumentSearchData.getFromEditor(editor);
            search.setPattern("x", false, false);
            search.doReplaceAll(editor, "y");
            assertEquals("", editor.getText());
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

    @Test
    public void replaceSingleExpandsGroupsWithWholeDocumentContext() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea editor = editor("cat-12 cat-45");
            DocumentSearchData search = DocumentSearchData.getFromEditor(editor);
            search.setPattern("(?<=cat-)(?<number>\\d+)", true, false);
            editor.select(4, 6);
            search.doReplace(editor, "[$1-${number}]");
            assertEquals("cat-[12-12] cat-45", editor.getText());
            assertEquals("45", editor.getSelectedText());

            editor.select(0, 3);
            try {
                search.doReplace(editor, "$1");
                fail("A selection that is not the match must not be replaced");
            } catch (IllegalArgumentException expected) {
                assertEquals("cat-[12-12] cat-45", editor.getText());
            }

            search.setPattern("(cat)", true, false);
            editor.select(0, 3);
            try {
                search.doReplace(editor, "$2");
                fail("An invalid group must be reported without changing text");
            } catch (IndexOutOfBoundsException expected) {
                assertEquals("cat-[12-12] cat-45", editor.getText());
            }

            search.setPattern("cat", false, false);
            editor.select(0, 3);
            search.doReplace(editor, "$1");
            assertTrue(editor.getText().startsWith("$1-"));
        });
    }

    private static JTextArea editor(String text) {
        JTextArea editor = new JTextArea();
        editor.setDocument(new SyntaxDocument(RuleLexer.bundled("java").newLexer()));
        editor.setText(text);
        return editor;
    }
}
