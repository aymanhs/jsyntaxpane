package jsyntaxpane;

import java.awt.event.ActionEvent;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.actions.TextEdits;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class TextEditActionTest {

    /** Built on the event thread: a document is not thread safe, and the editor's own work runs there. */
    private JEditorPane editor(String text) throws Exception {
        DefaultSyntaxKit.initKit();
        JEditorPane[] made = new JEditorPane[1];
        SwingUtilities.invokeAndWait(() -> {
            made[0] = new JEditorPane();
            made[0].setContentType("text/java");
            made[0].setText(text);
        });
        return made[0];
    }

    private void run(JEditorPane e, String action) throws Exception {
        SwingUtilities.invokeAndWait(() -> e.getActionMap().get(action).actionPerformed(new ActionEvent(e, 0, action)));
    }

    @Test
    public void moveLines() throws Exception {
        JEditorPane e = editor("a\nb\nc\nd");
        e.setCaretPosition(2);                       // on b
        run(e, "move-lines-up");
        assertEquals("b\na\nc\nd", e.getText());
        assertEquals("b", e.getText().substring(e.getSelectionStart(), e.getSelectionStart() + 1));
        run(e, "move-lines-up");                     // already first: nothing
        assertEquals("b\na\nc\nd", e.getText());
        e.select(2, 5);                              // a and c? lines 2-3
        run(e, "move-lines-down");
        assertEquals("b\nd\na\nc", e.getText());
        run(e, "move-lines-down");
        assertEquals("b\nd\na\nc", e.getText(), "already last");
    }

    @Test
    public void joinAndSort() throws Exception {
        JEditorPane e = editor("int x =\n        5;\nz\nB\na\n");
        e.setCaretPosition(0);
        run(e, "join-lines");
        assertEquals("int x = 5;\nz\nB\na\n", e.getText());
        e.select(11, e.getText().length());
        run(e, "sort-lines");
        assertEquals("int x = 5;\na\nB\nz\n", e.getText());
    }

    @Test
    public void cleanUps() throws Exception {
        JEditorPane e = editor("a  \n\tb\t\nc");
        run(e, "trim-whitespace");
        assertEquals("a\n\tb\nc", e.getText());
        run(e, "final-newline");
        assertEquals("a\n\tb\nc\n", e.getText());
        e.getDocument().putProperty(javax.swing.text.PlainDocument.tabSizeAttribute, 4);
        run(e, "tabs-to-spaces");
        assertEquals("a\n    b\nc\n", e.getText());
        run(e, "spaces-to-tabs");
        assertEquals("a\n\tb\nc\n", e.getText());
    }

    @Test
    public void helpers() {
        assertEquals("ab\n  c", TextEdits.trimTrailing("ab \n  c  "));
        assertEquals("a   b", TextEdits.tabsToSpaces("a\tb", 4));
        assertEquals("\t\t  x  y", TextEdits.spacesToTabs("          x  y", 4));
        assertEquals("a b c", TextEdits.joinLines("a\n  b\n c"));
    }

    @Test
    public void typingAPairAroundASelectionSurroundsIt() throws Exception {
        JEditorPane e = editor("foo bar");
        e.select(0, 3);
        SwingUtilities.invokeAndWait(() -> e.getActionMap().get("parenthesis").actionPerformed(new ActionEvent(e, 0, "(")));
        assertEquals("(foo) bar", e.getText());
    }

    @Test
    public void everyPopupMenuItemHasTextAndTheEditToolsAreThere() throws Exception {
        DefaultSyntaxKit.initKit();
        for (String type : DefaultSyntaxKit.getContentTypes()) {
            JEditorPane e = new JEditorPane();
            e.setContentType(type);
            javax.swing.JPopupMenu menu = e.getComponentPopupMenu();
            if (menu == null) {
                continue;
            }
            java.util.List<String> texts = new java.util.ArrayList<>();
            collect(menu, texts);
            for (String t : texts) {
                assertTrue(t != null && !t.isBlank(), type + " has a menu item without text: " + texts);
            }
            if (type.equals("text/java") || type.equals("text/python")) {
                assertTrue(texts.contains("Sort Lines"), type + " " + texts);
            }
        }
    }

    private static void collect(java.awt.Container menu, java.util.List<String> out) {
        for (java.awt.Component c : menu instanceof javax.swing.JMenu m ? m.getMenuComponents() : menu.getComponents()) {
            if (c instanceof javax.swing.JMenu m) {
                collect(m, out);
            } else if (c instanceof javax.swing.JMenuItem i) {
                out.add(i.getText());
            }
        }
    }
}
