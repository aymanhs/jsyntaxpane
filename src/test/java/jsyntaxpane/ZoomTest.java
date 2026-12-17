package jsyntaxpane;

import java.awt.Font;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelEvent;
import javax.swing.Action;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class ZoomTest {
    private static final int MASK = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();

    private static void press(JEditorPane editor, int key) {
        String name = (String) editor.getInputMap().get(KeyStroke.getKeyStroke(key, MASK));
        assertNotNull(name, "no binding for key " + key);
        Action action = editor.getActionMap().get(name);
        action.actionPerformed(new ActionEvent(editor, ActionEvent.ACTION_PERFORMED, name));
    }

    private static void wheel(JEditorPane editor, int modifiers, int rotation) {
        editor.dispatchEvent(new MouseWheelEvent(editor, MouseWheelEvent.MOUSE_WHEEL, System.currentTimeMillis(),
                modifiers, 5, 5, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rotation));
    }

    @Test
    public void keysAndCtrlWheelChangeTheFontSizeAndResetRestoresIt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            new JScrollPane(editor);
            editor.setContentType("text/java");
            float base = editor.getFont().getSize2D();

            press(editor, KeyEvent.VK_EQUALS);
            assertTrue(editor.getFont().getSize2D() > base);
            press(editor, KeyEvent.VK_0);
            assertEquals(base, editor.getFont().getSize2D());
            press(editor, KeyEvent.VK_MINUS);
            assertTrue(editor.getFont().getSize2D() < base);
            press(editor, KeyEvent.VK_0);

            wheel(editor, MASK, -1);
            float up = editor.getFont().getSize2D();
            assertTrue(up > base, "ctrl+wheel up zooms in");
            wheel(editor, MASK, 1);
            wheel(editor, MASK, 1);
            assertTrue(editor.getFont().getSize2D() < base, "ctrl+wheel down zooms out");
            assertEquals(Font.PLAIN, editor.getFont().getStyle());
        });
    }

    @Test
    public void zoomIsClampedAndPlainWheelStillScrolls() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            JScrollPane scroll = new JScrollPane(editor);
            editor.setContentType("text/java");
            for (int i = 0; i < 100; i++) {
                press(editor, KeyEvent.VK_MINUS);
            }
            assertEquals(6f, editor.getFont().getSize2D());
            for (int i = 0; i < 100; i++) {
                press(editor, KeyEvent.VK_EQUALS);
            }
            assertEquals(72f, editor.getFont().getSize2D());
            press(editor, KeyEvent.VK_0);

            editor.setText("line\n".repeat(500));
            scroll.setSize(300, 200);
            scroll.doLayout();
            scroll.getViewport().doLayout();
            int before = scroll.getViewport().getViewPosition().y;
            wheel(editor, 0, 3);
            assertTrue(scroll.getViewport().getViewPosition().y > before, "plain wheel scrolls the pane");
        });
    }

    @Test
    public void deinstallRemovesTheWheelListener() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            new JScrollPane(editor);
            editor.setContentType("text/java");
            assertEquals(1, editor.getMouseWheelListeners().length);
            editor.setContentType("text/plain");
            assertEquals(1, editor.getMouseWheelListeners().length, "no listeners pile up across kits");
        });
    }
}
