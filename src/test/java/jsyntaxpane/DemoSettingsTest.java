package jsyntaxpane;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import javax.swing.JFrame;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.util.DemoSettings;
import jsyntaxpane.util.DemoWindowState;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class DemoSettingsTest {
    @TempDir Path dir;

    @Test
    void windowSizeIsSavedAndRestored() throws Exception {
        Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                frame.setSize(400, 300);
                DemoWindowState.install(frame, new DemoSettings(dir));
                frame.setVisible(true);
                frame.setSize(640, 480);
                frame.dispatchEvent(new java.awt.event.ComponentEvent(frame,
                        java.awt.event.ComponentEvent.COMPONENT_RESIZED));
                frame.dispatchEvent(new java.awt.event.WindowEvent(frame,
                        java.awt.event.WindowEvent.WINDOW_CLOSING));
                JFrame restored = new JFrame();
                try {
                    restored.setSize(400, 300);
                    DemoWindowState.install(restored, new DemoSettings(dir));
                    assertEquals(640, restored.getWidth());
                    assertEquals(480, restored.getHeight());
                } finally {
                    restored.dispose();
                }
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void savedWindowSizeIsClampedToUsableBounds() throws Exception {
        Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        new DemoSettings(dir).putAll(Map.of("window.width", "1", "window.height", "999999"));
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                frame.setSize(400, 300);
                DemoWindowState.install(frame, new DemoSettings(dir));
                var screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
                assertEquals(Math.min(300, screen.width), frame.getWidth());
                assertEquals(screen.height, frame.getHeight());
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void savedZoomIsValidatedAndClamped() throws Exception {
        Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            editor.setEditorKit(new DefaultSyntaxKit("java"));
            float initialSize = editor.getFont().getSize2D();
            DemoSettings settings = new DemoSettings(dir);
            settings.putAll(Map.of("zoom", "NaN"));
            assertFalse(settings.restoreZoom(editor));
            assertEquals(initialSize, editor.getFont().getSize2D());
            settings.putAll(Map.of("zoom", "9999"));
            assertTrue(settings.restoreZoom(editor));
            int max = ((DefaultSyntaxKit) editor.getEditorKit()).getConfig().getInteger("Zoom.MaxSize", 72);
            assertEquals((float) max, editor.getFont().getSize2D());
        });
    }

    @Test
    void separateInstancesMergeChangesWithoutTouchingConfig() throws Exception {
        Path config = Files.writeString(dir.resolve("config.properties"), "# user configuration\n");
        DemoSettings first = new DemoSettings(dir);
        DemoSettings second = new DemoSettings(dir);
        first.putAll(Map.of("theme", "monokai", "dark", "true"));
        second.put("wrap", true);
        DemoSettings restored = new DemoSettings(dir);
        assertEquals("monokai", restored.get("theme"));
        assertTrue(restored.getBoolean("dark", false));
        assertTrue(restored.getBoolean("wrap", false));
        assertEquals("# user configuration\n", Files.readString(config));
    }

    @Test
    void malformedSettingsAreNotOverwritten() throws Exception {
        Path state = Files.writeString(dir.resolve("demo-state.properties"), "bad = \\uXXXX\n");
        DemoSettings settings = new DemoSettings(dir);
        settings.put("dark", true);
        assertEquals("bad = \\uXXXX\n", Files.readString(state));
    }
}
