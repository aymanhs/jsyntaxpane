package jsyntaxpane;

import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Color;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.awt.Window;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultHighlighter;
import jsyntaxpane.components.Markers;
import jsyntaxpane.components.GutterMarkers;
import jsyntaxpane.components.LineNumbersRuler;
import jsyntaxpane.actions.gui.GotoLineDialog;
import org.junit.Assume;
import org.junit.Test;

import static org.junit.Assert.*;

public class EditorRenderingTest {

    @Test
    public void gotoLineFollowsTheCurrentEditorWindow() throws Exception {
        Assume.assumeFalse("A display is required for dialogs", GraphicsEnvironment.isHeadless());
        JFrame[] frames = new JFrame[2];
        JTextArea[] editors = new JTextArea[2];
        try {
            SwingUtilities.invokeAndWait(() -> {
                JFrame first = frames[0] = new JFrame();
                JFrame second = frames[1] = new JFrame();
                JTextArea firstEditor = new JTextArea("one\ntwo");
                JTextArea secondEditor = new JTextArea();
                editors[0] = firstEditor;
                editors[1] = secondEditor;
                secondEditor.setDocument(firstEditor.getDocument());
                first.add(new JScrollPane(firstEditor));
                second.add(new JScrollPane(secondEditor));
                first.setSize(300, 180);
                second.setSize(300, 180);
                first.setVisible(true);
                second.setVisible(true);
                Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
                first.setLocation(screen.x + 30, screen.y + 30);
                second.setLocation(screen.x + 350, screen.y + 50);
            });
            Robot robot = new Robot();
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> assertDialogCenteredOn(editors[0], frames[0]));
            SwingUtilities.invokeAndWait(() -> {
                Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
                frames[0].setLocation(screen.x + 100, screen.y + 150);
            });
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> assertDialogCenteredOn(editors[0], frames[0]));
            SwingUtilities.invokeAndWait(() -> assertDialogCenteredOn(editors[1], frames[1]));
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (frames[0] != null) frames[0].dispose();
                if (frames[1] != null) frames[1].dispose();
            });
        }
    }

    private static void assertDialogCenteredOn(JTextArea editor, JFrame expectedOwner) {
        AtomicReference<Window> shown = new AtomicReference<Window>();
        AtomicReference<Point> location = new AtomicReference<Point>();
        SwingUtilities.invokeLater(() -> {
            for (Window window : Window.getWindows()) {
                if (window instanceof GotoLineDialog && window.isShowing()) {
                    shown.set(window);
                    location.set(window.getLocation());
                    window.setVisible(false);
                }
            }
        });
        GotoLineDialog.showForEditor(editor);
        Window dialog = shown.get();
        assertNotNull("Go to Line dialog should open", dialog);
        assertSame(expectedOwner, dialog.getOwner());
        assertEquals(expectedOwner.getX() + (expectedOwner.getWidth() - dialog.getWidth()) / 2, location.get().x);
        assertEquals(expectedOwner.getY() + (expectedOwner.getHeight() - dialog.getHeight()) / 2, location.get().y);
    }

    @Test
    public void gutterMarkersPaintAndReportClicksWithoutReplacingLineNumbers() throws Exception {
        Assume.assumeFalse("A display is required to initialize the editor kit", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            JScrollPane scroll = new JScrollPane(editor);
            editor.setContentType("text/java");
            editor.setText("first\nsecond\nthird");
            LineNumbersRuler ruler = (LineNumbersRuler) scroll.getRowHeader().getView();
            int originalWidth = ruler.getPreferredSize().width;
            GutterMarkers markers = GutterMarkers.get(editor);
            assertTrue(ruler.getPreferredSize().width > originalWidth);
            markers.setMarker(1, new GutterMarkers.Marker(GutterMarkers.Shape.CIRCLE, Color.RED));
            markers.setMarker(2, new GutterMarkers.Marker(GutterMarkers.Shape.SQUARE, Color.BLUE));

            int lineHeight = ruler.getFontMetrics(ruler.getFont()).getHeight();
            ruler.setSize(ruler.getPreferredSize().width, lineHeight * 4);
            BufferedImage image = new BufferedImage(ruler.getWidth(), ruler.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                ruler.paint(graphics);
            } finally {
                graphics.dispose();
            }
            assertTrue(hasColor(image, Color.RED));
            assertTrue(hasColor(image, Color.BLUE));
            assertEquals("Marker lane should be visibly separated from line numbers",
                    SyntaxStyles.blend(ruler.getBackground(), ruler.getForeground(), 0.25f).getRGB(),
                    image.getRGB(17, image.getHeight() - 1));

            AtomicInteger clickedLine = new AtomicInteger();
            AtomicInteger clickedButton = new AtomicInteger();
            markers.addClickListener((line, event) -> {
                clickedLine.set(line);
                clickedButton.set(event.getButton());
            });
            ruler.dispatchEvent(new MouseEvent(ruler, MouseEvent.MOUSE_CLICKED, 1, 0,
                    5, ruler.getInsets().top + lineHeight + lineHeight / 2, 1, false, MouseEvent.BUTTON1));
            assertEquals(2, clickedLine.get());
            assertEquals(MouseEvent.BUTTON1, clickedButton.get());
            ruler.dispatchEvent(new MouseEvent(ruler, MouseEvent.MOUSE_CLICKED, 1, 0,
                    5, ruler.getInsets().top + lineHeight * 4, 1, false, MouseEvent.BUTTON1));
            assertEquals(2, clickedLine.get());
            AtomicBoolean openedGoto = new AtomicBoolean();
            SwingUtilities.invokeLater(() -> {
                for (Window window : Window.getWindows()) {
                    if (window instanceof GotoLineDialog && window.isShowing()) {
                        openedGoto.set(true);
                        window.dispose();
                    }
                }
            });
            ruler.dispatchEvent(new MouseEvent(ruler, MouseEvent.MOUSE_CLICKED, 1, 0,
                    ruler.getWidth() - 1, ruler.getInsets().top + lineHeight / 2, 1, false, MouseEvent.BUTTON1));
            assertTrue("The line-number lane still opens Go to Line", openedGoto.get());

            DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
            assertFalse(kit.toggleComponent(editor, LineNumbersRuler.class.getName()));
            try {
                editor.getDocument().insertString(0, "\n", null);
            } catch (javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            }
            assertTrue(markers.getMarkers().containsKey(2));
            assertTrue(markers.getMarkers().containsKey(3));
            assertTrue(kit.toggleComponent(editor, LineNumbersRuler.class.getName()));
            LineNumbersRuler toggled = (LineNumbersRuler) scroll.getRowHeader().getView();
            clickedLine.set(0);
            toggled.dispatchEvent(new MouseEvent(toggled, MouseEvent.MOUSE_CLICKED, 1, 0,
                    5, toggled.getInsets().top + lineHeight / 2, 1, false, MouseEvent.BUTTON1));
            assertEquals(1, clickedLine.get());

            editor.setContentType("text/plain");
            editor.setContentType("text/java");
            assertSame(markers, GutterMarkers.get(editor));
            assertTrue(markers.getMarkers().isEmpty());
            LineNumbersRuler reinstalled = (LineNumbersRuler) scroll.getRowHeader().getView();
            clickedLine.set(0);
            reinstalled.dispatchEvent(new MouseEvent(reinstalled, MouseEvent.MOUSE_CLICKED, 1, 0,
                    5, reinstalled.getInsets().top + lineHeight / 2, 1, false, MouseEvent.BUTTON1));
            assertEquals(1, clickedLine.get());
        });
    }

    private static boolean hasColor(BufferedImage image, Color color) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) & 0xffffff) == (color.getRGB() & 0xffffff)) {
                    return true;
                }
            }
        }
        return false;
    }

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
