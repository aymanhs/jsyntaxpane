package jsyntaxpane;

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class MultiCaretTest {
    private interface Body {
        void run(JEditorPane editor) throws Exception;
    }

    private static void withEditor(String text, Body body) throws Exception {
        Throwable[] failure = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                DefaultSyntaxKit.initKit();
                JEditorPane editor = new JEditorPane();
                editor.setContentType("text/plain");
                editor.setText(text);
                editor.setSize(500, 300);
                body.run(editor);
            } catch (Exception | AssertionError e) {
                failure[0] = e;
            }
        });
        if (failure[0] instanceof Exception e) {
            throw e;
        } else if (failure[0] instanceof Error e) {
            throw e;
        }
    }

    private static Point at(JEditorPane editor, int offset) throws Exception {
        Rectangle2D r = editor.modelToView2D(offset);
        return new Point((int) r.getX() + 1, (int) r.getCenterY());
    }

    private static void mouse(JEditorPane editor, int id, Point p, int modifiers) {
        editor.dispatchEvent(new MouseEvent(editor, id, System.currentTimeMillis(), modifiers, p.x, p.y, 1, false,
                MouseEvent.BUTTON1));
    }

    private static void altClick(JEditorPane editor, int offset) throws Exception {
        Point p = at(editor, offset);
        mouse(editor, MouseEvent.MOUSE_PRESSED, p, InputEvent.ALT_DOWN_MASK | InputEvent.BUTTON1_DOWN_MASK);
        mouse(editor, MouseEvent.MOUSE_RELEASED, p, InputEvent.ALT_DOWN_MASK);
    }

    private static void altDrag(JEditorPane editor, int from, int to) throws Exception {
        int mods = InputEvent.ALT_DOWN_MASK | InputEvent.BUTTON1_DOWN_MASK;
        Point start = at(editor, from);
        Point end = at(editor, to);
        mouse(editor, MouseEvent.MOUSE_PRESSED, start, mods);
        mouse(editor, MouseEvent.MOUSE_DRAGGED, end, mods);
        mouse(editor, MouseEvent.MOUSE_RELEASED, end, InputEvent.ALT_DOWN_MASK);
    }

    /** AWT drops key events for a component without focus, so call the key listeners directly. */
    private static boolean type(JEditorPane editor, char c) {
        KeyEvent e = new KeyEvent(editor, KeyEvent.KEY_TYPED, System.currentTimeMillis(), 0,
                KeyEvent.VK_UNDEFINED, c);
        for (KeyListener l : editor.getKeyListeners()) {
            l.keyTyped(e);
        }
        return e.isConsumed();
    }

    private static boolean press(JEditorPane editor, int key) {
        KeyEvent e = new KeyEvent(editor, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, key,
                KeyEvent.CHAR_UNDEFINED);
        for (KeyListener l : editor.getKeyListeners()) {
            l.keyPressed(e);
        }
        return e.isConsumed();
    }

    private static String text(JEditorPane editor) throws Exception {
        return editor.getDocument().getText(0, editor.getDocument().getLength());
    }

    @Test
    public void altClickAddsCaretsAndTypingBackspaceAndDeleteApplyToAll() throws Exception {
        withEditor("aaa\nbbb\nccc\n", editor -> {
            editor.setCaretPosition(1);
            altClick(editor, 5);
            altClick(editor, 9);
            assertEquals(9, editor.getCaretPosition());
            assertEquals(java.util.List.of(1, 5), MultiCaretSupportAccess.extras(editor));

            type(editor, 'X');
            assertEquals("aXaa\nbXbb\ncXcc\n", text(editor));
            press(editor, KeyEvent.VK_BACK_SPACE);
            assertEquals("aaa\nbbb\nccc\n", text(editor));
            press(editor, KeyEvent.VK_DELETE);
            assertEquals("aa\nbb\ncc\n", text(editor));
            type(editor, 'Y');
            assertEquals("aYa\nbYb\ncYc\n", text(editor));
            assertEquals(3, MultiCaretSupportAccess.extras(editor).size() + 1);
        });
    }

    @Test
    public void eachKeystrokeIsOneUndoStepForAllCarets() throws Exception {
        withEditor("aaa\nbbb\nccc\n", editor -> {
            SyntaxDocument doc = (SyntaxDocument) editor.getDocument();
            doc.clearUndos();
            editor.setCaretPosition(1);
            altClick(editor, 5);
            altClick(editor, 9);
            type(editor, 'X');
            type(editor, 'Y');
            assertEquals("aXYaa\nbXYbb\ncXYcc\n", text(editor));
            doc.doUndo();
            assertEquals("aXaa\nbXbb\ncXcc\n", text(editor), "one undo reverts Y at every caret");
            doc.doUndo();
            assertEquals("aaa\nbbb\nccc\n", text(editor));
            doc.doRedo();
            doc.doRedo();
            assertEquals("aXYaa\nbXYbb\ncXYcc\n", text(editor));
        });
    }

    @Test
    public void anythingElseCollapsesToOneCaret() throws Exception {
        withEditor("aaa\nbbb\nccc\n", editor -> {
            editor.setCaretPosition(1);
            altClick(editor, 5);
            assertFalse(MultiCaretSupportAccess.extras(editor).isEmpty());
            editor.setCaretPosition(0); // what arrow keys, a plain click, paste... do
            assertTrue(MultiCaretSupportAccess.extras(editor).isEmpty());
            assertFalse(type(editor, 'Q'), "single caret again: left to Swing's own typing");
            assertFalse(press(editor, KeyEvent.VK_BACK_SPACE));
            assertEquals("aaa\nbbb\nccc\n", text(editor));

            editor.setCaretPosition(1);
            altClick(editor, 6);
            assertTrue(press(editor, KeyEvent.VK_ESCAPE));
            assertTrue(MultiCaretSupportAccess.extras(editor).isEmpty());
        });
        withEditor("aaa\nbbb\n", editor -> {
            editor.setCaretPosition(1);
            altClick(editor, 5);
            editor.getDocument().insertString(editor.getDocument().getLength(), "tail", null);
            assertTrue(MultiCaretSupportAccess.extras(editor).isEmpty(), "foreign edits drop the extra carets");
        });
    }

    @Test
    public void altDragSelectsABlockAndTypingReplacesIt() throws Exception {
        withEditor("aaaa\nbbbb\ncccc\n", editor -> {
            altDrag(editor, 1, 13); // line 0 col 1 .. line 2 col 3
            assertEquals(2, MultiCaretSupportAccess.extras(editor).size());
            type(editor, 'Z');
            assertEquals("aZa\nbZb\ncZc\n", text(editor));
        });
    }

    @Test
    public void zeroWidthBlockIsAColumnOfCarets() throws Exception {
        withEditor("abc\nabc\nabc\n", editor -> {
            altDrag(editor, 2, 10);
            assertEquals(2, MultiCaretSupportAccess.extras(editor).size());
            type(editor, '-');
            assertEquals("ab-c\nab-c\nab-c\n", text(editor));
        });
    }

    @Test
    public void copyTakesOneLinePerCaret() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        withEditor("abc\nabc\nabc\n", editor -> {
            altDrag(editor, 1, 10); // "b" on each line
            editor.getActionMap().get("copy-to-clipboard")
                    .actionPerformed(new ActionEvent(editor, ActionEvent.ACTION_PERFORMED, "copy"));
            Object data = Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            assertEquals("b\nb\nb", data);
            editor.getActionMap().get("cut-to-clipboard")
                    .actionPerformed(new ActionEvent(editor, ActionEvent.ACTION_PERFORMED, "cut"));
            assertEquals("ac\nac\nac\n", text(editor));
        });
    }

    @Test
    public void caretsOnTheSameCharacterMerge() throws Exception {
        withEditor("abc\n", editor -> {
            editor.setCaretPosition(2);
            altClick(editor, 2);
            assertTrue(MultiCaretSupportAccess.extras(editor).isEmpty(), "same position adds nothing");
            altClick(editor, 1);
            altClick(editor, 2);
            press(editor, KeyEvent.VK_BACK_SPACE);
            assertEquals("c\n", text(editor));
        });
    }

    @Test
    public void switchingKitsDoesNotPileUpListeners() throws Exception {
        withEditor("abc\n", editor -> {
            int mouse = editor.getMouseListeners().length;
            int key = editor.getKeyListeners().length;
            editor.setContentType("text/java");
            editor.setContentType("text/plain");
            assertEquals(mouse, editor.getMouseListeners().length);
            assertEquals(key, editor.getKeyListeners().length);
        });
    }
}
