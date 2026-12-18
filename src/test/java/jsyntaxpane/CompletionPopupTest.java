package jsyntaxpane;

import java.awt.event.KeyEvent;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.actions.ActionUtils;
import jsyntaxpane.actions.CompletionAction;
import jsyntaxpane.actions.gui.CompletionPopup;
import jsyntaxpane.completion.KeywordCompletionProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class CompletionPopupTest {

    private JFrame frame;
    private JEditorPane editor;

    /** Creates a visible editor (outside the EDT) and waits for the window to settle: a late move/resize event closes popups. */
    private void show(String type, String text, int caret) throws Exception {
        DefaultSyntaxKit.initKit();
        SwingUtilities.invokeAndWait(() -> {
            editor = new JEditorPane();
            frame = new JFrame();
            frame.add(new JScrollPane(editor));
            frame.setSize(500, 400);
            frame.setVisible(true);
            editor.setContentType(type);
            editor.setText(text);
            editor.setCaretPosition(caret);
        });
        Thread.sleep(400);
    }

    @AfterEach
    public void dispose() throws Exception {
        if (frame != null) {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    private static void key(JEditorPane e, int code, char ch, int modifiers) {
        long t = System.currentTimeMillis();
        e.dispatchEvent(new KeyEvent(e, KeyEvent.KEY_PRESSED, t, modifiers, code, ch));
        if (ch != KeyEvent.CHAR_UNDEFINED) {
            e.dispatchEvent(new KeyEvent(e, KeyEvent.KEY_TYPED, t, modifiers, KeyEvent.VK_UNDEFINED, ch));
        }
        e.dispatchEvent(new KeyEvent(e, KeyEvent.KEY_RELEASED, t, modifiers, code, ch));
    }

    /** Lets invokeLater work queued by the previous step run. */
    private static void settle() throws Exception {
        for (int i = 0; i < 3; i++) {
            SwingUtilities.invokeAndWait(() -> { });
        }
    }

    @Test
    public void popupNarrowsWhileTypingAndEnterAcceptsWithoutNewline() throws Exception {
        show("text/plain", "", 0);
        CompletionPopup[] popup = new CompletionPopup[1];
        SwingUtilities.invokeAndWait(() -> {
            popup[0] = new CompletionPopup(editor);
            popup[0].open(0, List.of(Completion.of("alpha"), Completion.of("alphabet"), Completion.of("beta")));
            assertTrue(popup[0].isVisible());
            assertEquals(3, popup[0].visibleItems().size());
            assertTrue(CompletionPopup.isShowing(editor));
            for (char c : "alphab".toCharArray()) {
                key(editor, KeyEvent.getExtendedKeyCodeForChar(c), c, 0);
            }
            assertEquals("alphab", editor.getText());
        });
        settle();
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(List.of("alphabet"), popup[0].visibleItems().stream().map(Completion::label).toList());
            key(editor, KeyEvent.VK_ENTER, '\n', 0);
            assertEquals("alphabet", editor.getText(), "Enter accepts the selection and inserts no newline");
            assertFalse(CompletionPopup.isShowing(editor));
        });
    }

    @Test
    public void escClosesAndLeavingTheWordClosesTheSession() throws Exception {
        show("text/plain", "", 0);
        CompletionPopup[] popup = new CompletionPopup[1];
        SwingUtilities.invokeAndWait(() -> {
            popup[0] = new CompletionPopup(editor);
            popup[0].open(0, List.of(Completion.of("alpha"), Completion.of("alps")));
            key(editor, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED, 0);
            assertFalse(popup[0].isOpen());
            assertEquals("", editor.getText());

            popup[0].open(0, List.of(Completion.of("alpha"), Completion.of("alps")));
            key(editor, KeyEvent.VK_A, 'a', 0);
            key(editor, KeyEvent.VK_SPACE, ' ', 0);
        });
        settle();
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(popup[0].isOpen(), "a space ends the word");
            assertFalse(CompletionPopup.isShowing(editor));
        });
    }

    @Test
    public void asyncProviderResultsArriveInTheOpenPopup() throws Exception {
        CompletableFuture<List<Completion>> late = new CompletableFuture<>();
        CompletionProvider slow = new CompletionProvider() {
            @Override
            public List<Completion> complete(CompletionContext ctx) {
                return List.of();
            }

            @Override
            public CompletableFuture<List<Completion>> completeAsync(CompletionContext ctx) {
                return late;
            }
        };
        CompletionProvider quick = ctx -> List.of(Completion.of("zzNow"), Completion.of("zzNever"));
        CompletionProviders.register("text/plain", slow);
        CompletionProviders.register("text/plain", quick);
        try {
            show("text/plain", "zz", 2);
            SwingUtilities.invokeAndWait(() -> {
                new CompletionAction().actionPerformed(editor, (SyntaxDocument) editor.getDocument(), 2, null);
                assertEquals("zz", editor.getText(), "nothing inserted while a provider is pending");
                assertTrue(CompletionPopup.isShowing(editor));
            });
            late.complete(List.of(Completion.of("zzLater")));
            settle();
            SwingUtilities.invokeAndWait(() -> {
                key(editor, KeyEvent.VK_DOWN, KeyEvent.CHAR_UNDEFINED, 0);
                key(editor, KeyEvent.VK_DOWN, KeyEvent.CHAR_UNDEFINED, 0);
                key(editor, KeyEvent.VK_TAB, '\t', 0);
                assertEquals("zzLater", editor.getText(), "the late candidate joined the list");
            });
        } finally {
            CompletionProviders.unregister("text/plain", slow);
            CompletionProviders.unregister("text/plain", quick);
        }
    }

    @Test
    public void typingTheTriggerCharOpensThePopup() throws Exception {
        CompletionProvider p = ctx -> ctx.textBeforePrefix(1).equals(".")
                ? List.of(Completion.of("length()"), Completion.of("lines()")) : List.of();
        CompletionProviders.register("text/java", p);
        try {
            show("text/java", "s", 1);
            SwingUtilities.invokeAndWait(() -> key(editor, KeyEvent.VK_PERIOD, '.', 0));
            settle();
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("s.", editor.getText());
                assertTrue(CompletionPopup.isShowing(editor), "Java kit opens the popup after '.'");
            });
        } finally {
            CompletionProviders.unregister("text/java", p);
        }
    }

    @Test
    public void snippetTabStopsMirrorAndFinish() throws Exception {
        show("text/java", "", 0);
        SwingUtilities.invokeAndWait(() -> {
            ActionUtils.insertTemplate(editor, "for (int #{p:i} = 0; #{p:i} < #{p:n}; #{p:i}++) {\n    #{p:}\n}");
            assertEquals("i", editor.getSelectedText());
            key(editor, KeyEvent.VK_X, 'x', 0);          // replaces the selected i
        });
        settle();
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(editor.getText().startsWith("for (int x = 0; x < n; x++) {"), editor.getText());
            key(editor, KeyEvent.VK_TAB, '\t', 0);
            assertEquals("n", editor.getSelectedText(), "Tab moves to the next stop");
            key(editor, KeyEvent.VK_TAB, '\t', 0);
            assertNull(editor.getSelectedText(), "empty stop: just the caret, in the body");
            int body = editor.getCaretPosition();
            key(editor, KeyEvent.VK_TAB, '\t', 0);
            assertTrue(editor.getCaretPosition() > body, "last Tab goes to the end of the snippet");
            key(editor, KeyEvent.VK_TAB, '\t', 0);
            assertTrue(editor.getText().contains("\t") || editor.getText().contains("    "),
                    "the session is over: Tab indents again");
        });
    }

    @Test
    public void reflectionMembersTabThroughTheirArguments() throws Exception {
        show("text/java", "String s = \"\";\ns.subs", 21);
        SwingUtilities.invokeAndWait(() -> {
            jsyntaxpane.completion.JavaReflectionCompletionProvider p = new jsyntaxpane.completion.JavaReflectionCompletionProvider();
            Completion two = p.complete(CompletionContext.at((SyntaxDocument) editor.getDocument(), 21)).stream()
                    .filter(c -> c.label().equals("substring(int, int)")).findFirst().orElseThrow();
            assertTrue(two.snippet());
            editor.select(17, 21);               // the typed prefix "subs"
            // (what the popup does on accept)
            CompletionPopup.apply(editor, two);
            assertTrue(editor.getText().endsWith("s.substring(int arg0, int arg1)"), editor.getText());
            assertEquals("int arg0", editor.getSelectedText());
            key(editor, KeyEvent.VK_TAB, '\t', 0);
            assertEquals("int arg1", editor.getSelectedText(), "arguments are distinct stops, not mirrors");
            key(editor, KeyEvent.VK_TAB, '\t', 0);
            assertEquals(editor.getText().length(), editor.getCaretPosition(), "after the last argument: past the ')'");
        });
    }

    @Test
    public void javaForLoopSnippetsHaveStopsForEverything() throws Exception {
        show("text/java", "", 0);
        SwingUtilities.invokeAndWait(() -> {
            ActionUtils.insertTemplate(editor, jsyntaxpane.CompletionProviders.abbreviations("text/java").get("fori"));
            assertEquals("i", editor.getSelectedText());
            key(editor, KeyEvent.VK_TAB, '\t', 0);
            assertEquals("0", editor.getSelectedText(), "start");
            key(editor, KeyEvent.VK_TAB, '\t', 0);
            assertEquals("n", editor.getSelectedText(), "end");
            key(editor, KeyEvent.VK_TAB, '\t', 0);
            assertEquals("1", editor.getSelectedText(), "step");
            ActionUtils.insertTemplate(editor, jsyntaxpane.CompletionProviders.abbreviations("text/java").get("fore"));
            assertEquals("Object", editor.getSelectedText());
            key(editor, KeyEvent.VK_TAB, '\t', 0);
            assertEquals("item", editor.getSelectedText());
            key(editor, KeyEvent.VK_TAB, '\t', 0);
            assertEquals("items", editor.getSelectedText());
        });
    }
}
