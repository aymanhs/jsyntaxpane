package jsyntaxpane;

import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultHighlighter;
import jsyntaxpane.components.Markers;
import org.junit.Assume;
import org.junit.Test;

import static org.junit.Assert.*;

public class EditorRenderingTest {

    @Test
    public void markersAllowEditorsWithoutAHighlighter() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea editor = new JTextArea("text");
            editor.setHighlighter(null);
            Markers.removeMarkers(editor);
            Markers.markText(editor, 0, 4, new Markers.SimpleMarker(java.awt.Color.YELLOW));
            editor.setHighlighter(new DefaultHighlighter());
            Markers.markText(editor, 0, 4, new Markers.SimpleMarker(java.awt.Color.YELLOW));
            assertEquals(1, editor.getHighlighter().getHighlights().length);
            Markers.removeMarkers(editor);
            assertEquals(0, editor.getHighlighter().getHighlights().length);
        });
    }

    @Test
    public void caretCoordinatesRoundTripAcrossUnicodeAndTabs() throws Exception {
        Assume.assumeFalse("A display is required for editor rendering", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            try {
                DefaultSyntaxKit.initKit();
                JEditorPane editor = new JEditorPane();
                new JScrollPane(editor);
                editor.setContentType("text/java");
                editor.setText("a\u00e9\tb\u03a9\tc");
                editor.setSize(500, 100);
                BufferedImage image = new BufferedImage(500, 100, BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = image.createGraphics();
                try {
                    editor.paint(graphics);
                } finally {
                    graphics.dispose();
                }
                for (int offset = 0; offset <= editor.getDocument().getLength(); offset++) {
                    Rectangle caret = editor.modelToView(offset);
                    assertNotNull(caret);
                    // Swing may map the exact caret edge to the following character.
                    assertEquals("offset " + offset, offset,
                            editor.viewToModel(new java.awt.Point(caret.x - 1, caret.y + caret.height / 2)));
                }
            } catch (javax.swing.text.BadLocationException e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    public void paintsHighlightedAndSelectedTextOffscreen() throws Exception {
        Assume.assumeFalse("A display is required for editor rendering", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            new JScrollPane(editor);
            editor.setContentType("text/java");
            String text = "public class Example {\n\tString name = \"caf\u00e9\";\n}";
            editor.setText(text);
            editor.setBorder(null);
            editor.setSize(500, 150);
            editor.select(7, 12);

            BufferedImage image = new BufferedImage(500, 150, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                graphics.setColor(editor.getBackground());
                graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
                editor.paint(graphics);
            } finally {
                graphics.dispose();
            }
            int background = editor.getBackground().getRGB() & 0xffffff;
            boolean hasText = false;
            for (int y = 0; y < 100 && !hasText; y++) {
                for (int x = 0; x < 300; x++) {
                    if ((image.getRGB(x, y) & 0xffffff) != background) {
                        hasText = true;
                        break;
                    }
                }
            }
            assertTrue("Editor should paint text or selection over its background", hasText);
            assertEquals(text, editor.getText());
        });
    }
}
