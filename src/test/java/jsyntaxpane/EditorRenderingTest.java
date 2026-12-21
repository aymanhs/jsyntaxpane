package jsyntaxpane;

import java.awt.Graphics2D;
import java.awt.Graphics;
import java.awt.GraphicsEnvironment;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.Color;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.font.TextAttribute;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.Window;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.KeyStroke;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Element;
import javax.swing.text.Segment;
import javax.swing.text.Utilities;
import javax.swing.text.StyledEditorKit;
import jsyntaxpane.components.CurrentLineMarker;
import jsyntaxpane.components.Markers;
import jsyntaxpane.components.GutterMarkers;
import jsyntaxpane.components.LineNumbersRuler;
import jsyntaxpane.actions.gui.GotoLineDialog;
import jsyntaxpane.actions.ActionUtils;
import jsyntaxpane.lexers.RuleLexer;
import jsyntaxpane.util.Configuration;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class EditorRenderingTest {

    @Test
    public void menuShortcutUsesPlatformModifiers() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            new JScrollPane(editor);
            editor.setContentType("text/java");
            KeyStroke undo = KeyStroke.getKeyStroke(KeyEvent.VK_Z,
                    Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx());
            assertEquals("undo", editor.getInputMap().get(undo));
        });
    }

    @Test
    public void floatingPointTextDrawingPreservesFractionalPositions() {
        BufferedImage image = new BufferedImage(200, 80, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
            graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                    RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            Segment text = new Segment("iWi".toCharArray(), 0, 3);
            float start = 10.25f;
            float expected = start + Utilities.getTabbedTextWidth(text, graphics.getFontMetrics(), start, null, 0);
            SyntaxStyle style = new SyntaxStyle(Color.BLUE, Font.PLAIN);
            float end = style.drawText2D(text, start, 30.5f, graphics, null, 0);
            assertEquals(expected, end, 0.01f);
            assertTrue(Math.abs(end - Math.round(end)) > 0.01f, "Drawing must retain fractional coordinates");
            int legacyEnd = style.drawText(text, 10, 30, graphics, null, 0);
            assertTrue(legacyEnd > 10);
        } finally {
            graphics.dispose();
        }
    }

    @Test
    public void drawingRespectsFontAttributesAndStyleChanges() {
        BufferedImage image = new BufferedImage(200, 80, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            Font attributed = new Font(Font.SANS_SERIF, Font.PLAIN, 13).deriveFont(Map.of(
                    TextAttribute.WEIGHT, TextAttribute.WEIGHT_SEMIBOLD,
                    TextAttribute.TRACKING, 0.1f));
            Font other = new Font(Font.MONOSPACED, Font.ITALIC, 17);
            Segment text = new Segment("iWi".toCharArray(), 0, 3);
            SyntaxStyle style = new SyntaxStyle(Color.BLUE, Font.BOLD);
            graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                    RenderingHints.VALUE_FRACTIONALMETRICS_ON);

            graphics.setFont(attributed);
            assertDrawnFont(style, graphics, text);
            assertDrawnFont(style, graphics, text);
            graphics.setFont(attributed);
            style.setBold(false);
            style.setItalic(true);
            assertDrawnFont(style, graphics, text);
            graphics.setFont(other);
            assertDrawnFont(style, graphics, text);
            assertDrawnFont(new SyntaxStyle(Color.BLUE, Font.BOLD | 0x18), graphics, text);
            assertEquals(Color.RED, graphics.getColor());
        } finally {
            graphics.dispose();
        }
    }

    private static void assertDrawnFont(SyntaxStyle style, Graphics2D graphics, Segment text) {
        Font expected = graphics.getFont().deriveFont(style.getFontStyle());
        float width = (float) expected.getStringBounds(text.array, text.offset,
                text.offset + text.count, graphics.getFontRenderContext()).getWidth();
        float end = style.drawText2D(text, 10.25f, 30.5f, graphics, null, 0);
        assertEquals(expected, graphics.getFont());
        assertEquals(10.25f + width, end, 0.01f);
    }

    @Test
    public void drawingHonorsCustomFontDerivation() {
        BufferedImage image = new BufferedImage(200, 80, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            CountingFont font = new CountingFont();
            SyntaxStyle style = new SyntaxStyle(Color.BLUE, Font.BOLD);
            Segment text = new Segment("text".toCharArray(), 0, 4);
            for (int i = 0; i < 2; i++) {
                graphics.setFont(font);
                style.drawText2D(text, 10, 30, graphics, null, 0);
            }
            assertEquals(2, font.derivations);
        } finally {
            graphics.dispose();
        }
    }

    private static final class CountingFont extends Font {
        int derivations;

        CountingFont() {
            super(Font.SANS_SERIF, Font.PLAIN, 13);
        }

        @Override public Font deriveFont(int style) {
            derivations++;
            return super.deriveFont(style);
        }
    }

    @Test
    public void scaledRenderingPreservesSyntaxAndSelectionColors() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            for (String type : new String[]{"text/java", "text/python"}) {
                JEditorPane editor = new JEditorPane();
                new JScrollPane(editor);
                editor.setContentType(type);
                editor.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 24));
                editor.setBackground(Color.WHITE);
                editor.setSelectedTextColor(Color.MAGENTA);
                editor.setSelectionColor(Color.LIGHT_GRAY);
                String keyword = type.equals("text/java") ? "public" : "def";
                editor.setText(keyword + " example\n\tname");
                editor.setBorder(null);
                editor.setSize(400, 100);
                editor.select(0, keyword.length());
                editor.getCaret().setSelectionVisible(true);
                Color syntaxColor = SyntaxStyles.read(((DefaultSyntaxKit) editor.getEditorKit()).getConfig())
                        .getStyle(TokenType.KEYWORD).getColor();
                Color expected = type.equals("text/java") ? Color.MAGENTA : syntaxColor;
                for (double scale : new double[]{1.0, 1.5, 2.0}) {
                    BufferedImage image = new BufferedImage((int) (400 * scale), (int) (100 * scale),
                            BufferedImage.TYPE_INT_RGB);
                    Graphics2D graphics = image.createGraphics();
                    try {
                        graphics.scale(scale, scale);
                        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                                RenderingHints.VALUE_FRACTIONALMETRICS_ON);
                        editor.paint(graphics);
                    } finally {
                        graphics.dispose();
                    }
                    assertTrue(hasColor(image, expected), type + " at scale " + scale + " must preserve selected text color");
                    try {
                        Rectangle2D location = editor.modelToView2D(keyword.length() + 2);
                        assertEquals(keyword.length() + 2, editor.viewToModel2D(
                                new Point2D.Double(location.getX() - 0.5,
                                        location.getY() + location.getHeight() / 2)));
                        int secondLine = keyword.length() + " example\n".length();
                        assertEquals(2, ActionUtils.getColumnNumber(editor, secondLine + 2));
                    } catch (javax.swing.text.BadLocationException ex) {
                        throw new AssertionError(ex);
                    }
                }
            }
        });
    }

    @Test
    public void floatingPointDrawingUsesActualAdvanceForTabs() {
        BufferedImage image = new BufferedImage(200, 80, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
            graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                    RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            Segment text = new Segment("iWi\tW".toCharArray(), 0, 5);
            float start = 10.25f;
            float expectedTabInput = start + (float) graphics.getFont()
                    .getStringBounds("iWi", graphics.getFontRenderContext()).getWidth();
            AtomicReference<Float> tabInput = new AtomicReference<>();
            AtomicInteger tabOffset = new AtomicInteger();
            float end = new SyntaxStyle(Color.BLUE, Font.PLAIN).drawText2D(text, start, 30.5f, graphics,
                    (x, offset) -> {
                        tabInput.set(x);
                        tabOffset.set(offset);
                        return 80.5f;
                    }, 7);
            assertEquals(expectedTabInput, tabInput.get(), 0.01f);
            assertEquals(10, tabOffset.get());
            assertEquals(80.5f + graphics.getFont().getStringBounds("W",
                    graphics.getFontRenderContext()).getWidth(), end, 0.01);
        } finally {
            graphics.dispose();
        }
    }

    @Test
    public void selectedTextHonorsLegacySyntaxViewOverrides() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SyntaxDocument document = new SyntaxDocument(RuleLexer.bundled("java").newLexer());
        document.insertString(0, "example", null);
        LegacySyntaxView view = new LegacySyntaxView(document.getDefaultRootElement());
        BufferedImage image = new BufferedImage(200, 60, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            view.drawSelectedText(graphics, 10.5f, 30.5f, 0, 7);
            assertEquals(1, view.calls);
        } finally {
            graphics.dispose();
        }
    }

    @Test
    public void missingCaretViewIsReported() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea editor = new JTextArea("abc") {
                @Override public Rectangle2D modelToView2D(int pos) {
                    return null;
                }
            };
            assertThrows(javax.swing.text.BadLocationException.class,
                    () -> ActionUtils.getColumnNumber(editor, 1));
        });
    }

    private static final class LegacySyntaxView extends SyntaxView {
        int calls;

        LegacySyntaxView(Element element) {
            super(element, new Configuration(LegacySyntaxView.class));
        }

        @Override
        protected int drawUnselectedText(Graphics graphics, int x, int y, int start, int end) {
            calls++;
            return super.drawUnselectedText(graphics, x, y, start, end);
        }
    }

    @Test
    public void currentLineShadingFollowsCaretAndThemeWithoutCoveringSelection() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            try {
                DefaultSyntaxKit.initKit();
                JEditorPane editor = new JEditorPane();
                new JScrollPane(editor);
                editor.setContentType("text/java");
                editor.setBorder(null);
                editor.setText("alpha\nbravo\n");
                editor.setSize(300, 100);
                for (Color background : new Color[]{Color.WHITE, new Color(0x1e1e1e)}) {
                    editor.setBackground(background);
                    editor.setCaretPosition(0);
                    BufferedImage first = paintEditor(editor);
                    Color shade = new Color(first.getRGB(280, lineMiddle(editor, 0)));
                    assertEquals(background.getRGB(), first.getRGB(280, lineMiddle(editor, 6)));
                    int difference = Math.abs(shade.getRed() - background.getRed());
                    assertTrue(difference >= 1 && difference <= 16, "Shade should be visible but subtle: " + shade);

                    editor.setCaretPosition(6);
                    BufferedImage second = paintEditor(editor);
                    assertEquals(background.getRGB(), second.getRGB(280, lineMiddle(editor, 0)));
                    assertEquals(shade.getRGB(), second.getRGB(280, lineMiddle(editor, 6)));
                    editor.setCaretPosition(editor.getDocument().getLength());
                    assertEquals(shade.getRGB(),
                            paintEditor(editor).getRGB(280, lineMiddle(editor, editor.getDocument().getLength())));

                    editor.select(0, 5);
                    editor.getCaret().setSelectionVisible(true);
                    Rectangle start = editor.modelToView2D(0).getBounds();
                    Rectangle end = editor.modelToView2D(5).getBounds();
                    BufferedImage selected = paintEditor(editor);
                    assertEquals(editor.getSelectionColor().getRGB(),
                            selected.getRGB((start.x + end.x) / 2, start.y + 1));
                }
                DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
                assertFalse(kit.toggleComponent(editor, CurrentLineMarker.class.getName()));
                assertEquals(editor.getBackground().getRGB(), paintEditor(editor).getRGB(280, lineMiddle(editor, 0)));
                assertTrue(kit.toggleComponent(editor, CurrentLineMarker.class.getName()));
            } catch (javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    public void currentLineShadingSurvivesDocumentAndHighlighterReplacement() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        JEditorPane[] editor = new JEditorPane[1];
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            editor[0] = new JEditorPane();
            new JScrollPane(editor[0]);
            editor[0].setContentType("text/java");
            editor[0].setBorder(null);
            editor[0].setSize(300, 100);
            SyntaxDocument document = new SyntaxDocument(RuleLexer.bundled("java").newLexer());
            try {
                document.insertString(0, "one\ntwo", null);
            } catch (javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            }
            editor[0].setDocument(document);
            editor[0].setHighlighter(new DefaultHighlighter());
            try {
                editor[0].getHighlighter().addHighlight(0, 3, (graphics, start, end, bounds, component) -> {
                    try {
                        Rectangle line = component.modelToView2D(start).getBounds();
                        graphics.setColor(Color.RED);
                        graphics.fillRect(250, line.y, 20, line.height);
                    } catch (javax.swing.text.BadLocationException ex) {
                        throw new AssertionError(ex);
                    }
                });
            } catch (javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            }
            editor[0].setCaretPosition(4);
        });
        SwingUtilities.invokeAndWait(() -> {
            try {
                assertNotEquals(editor[0].getBackground().getRGB(),
                        paintEditor(editor[0]).getRGB(280, lineMiddle(editor[0], 4)));
                assertEquals(editor[0].getBackground().getRGB(),
                        paintEditor(editor[0]).getRGB(280, lineMiddle(editor[0], 0)));
                editor[0].setCaretPosition(0);
                Color earlierHighlight = new Color(paintEditor(editor[0]).getRGB(255, lineMiddle(editor[0], 0)));
                assertTrue(earlierHighlight.getRed() > 200
                        && earlierHighlight.getGreen() < 20 && earlierHighlight.getBlue() < 20, "Existing highlights must remain visible");
                editor[0].setEditorKit(new StyledEditorKit());
                editor[0].setText("one\ntwo");
                assertEquals(editor[0].getBackground().getRGB(),
                        paintEditor(editor[0]).getRGB(280, lineMiddle(editor[0], 4)));
            } catch (javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    private static BufferedImage paintEditor(JEditorPane editor) {
        BufferedImage image = new BufferedImage(editor.getWidth(), editor.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            editor.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static int lineMiddle(JEditorPane editor, int offset) throws javax.swing.text.BadLocationException {
        Rectangle line = editor.modelToView2D(offset).getBounds();
        return line.y + line.height / 2;
    }

    @Test
    public void gotoLineFollowsTheCurrentEditorWindow() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required for dialogs");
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
            awaitStablePositions(frames);
            assumeWindowPlacementHonored(frames[0], 30, 30);
            SwingUtilities.invokeAndWait(() -> assertDialogCenteredOn(editors[0], frames[0]));
            SwingUtilities.invokeAndWait(() -> {
                Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
                frames[0].setLocation(screen.x + 100, screen.y + 150);
            });
            robot.waitForIdle();
            awaitStablePositions(frames);
            assumeWindowPlacementHonored(frames[0], 100, 150);
            SwingUtilities.invokeAndWait(() -> assertDialogCenteredOn(editors[0], frames[0]));
            SwingUtilities.invokeAndWait(() -> assertDialogCenteredOn(editors[1], frames[1]));
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (frames[0] != null) frames[0].dispose();
                if (frames[1] != null) frames[1].dispose();
            });
        }
    }

    /** Wayland compositors (WSLg) ignore client-requested window positions; the test means nothing there. */
    private static void assumeWindowPlacementHonored(JFrame frame, int dx, int dy) throws Exception {
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        Point[] actual = new Point[1];
        SwingUtilities.invokeAndWait(() -> actual[0] = frame.getLocationOnScreen());
        Assumptions.assumeTrue(Math.abs(actual[0].x - (screen.x + dx)) <= 2 && Math.abs(actual[0].y - (screen.y + dy)) <= 2,
                "the window manager does not honour requested window positions");
    }

    /** Window managers (WSLg in particular) move windows asynchronously; wait until they stop moving. */
    private static void awaitStablePositions(JFrame[] frames) throws Exception {
        List<Point> last = List.of();
        int stable = 0;
        for (int i = 0; i < 60 && stable < 4; i++) {
            List<Point> now = new ArrayList<>();
            SwingUtilities.invokeAndWait(() -> {
                for (JFrame frame : frames) {
                    now.add(frame.getLocation());
                }
            });
            stable = now.equals(last) ? stable + 1 : 0;
            last = now;
            Thread.sleep(100);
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
        assertNotNull(dialog, "Go to Line dialog should open");
        assertSame(expectedOwner, dialog.getOwner());
        // Window.setLocationRelativeTo keeps the dialog inside the usable screen area
        java.awt.GraphicsConfiguration gc = expectedOwner.getGraphicsConfiguration();
        Rectangle usable = gc.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        usable.x += insets.left;
        usable.y += insets.top;
        usable.width -= insets.left + insets.right;
        usable.height -= insets.top + insets.bottom;
        int x = expectedOwner.getX() + (expectedOwner.getWidth() - dialog.getWidth()) / 2;
        int y = expectedOwner.getY() + (expectedOwner.getHeight() - dialog.getHeight()) / 2;
        x = Math.max(usable.x, Math.min(x, usable.x + usable.width - dialog.getWidth()));
        y = Math.max(usable.y, Math.min(y, usable.y + usable.height - dialog.getHeight()));
        assertEquals(x, location.get().x);
        assertEquals(y, location.get().y);
    }

    @Test
    public void gutterMarkersPaintAndReportClicksWithoutReplacingLineNumbers() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to initialize the editor kit");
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
            assertEquals(SyntaxStyles.blend(ruler.getBackground(), ruler.getForeground(), 0.25f).getRGB(),
                    image.getRGB(17, image.getHeight() - 1), "Marker lane should be visibly separated from line numbers");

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
                    ruler.getWidth() - 20, ruler.getInsets().top + lineHeight / 2, 1, false, MouseEvent.BUTTON1));
            assertTrue(openedGoto.get(), "The line-number lane still opens Go to Line");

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
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required for editor rendering");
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
                    Rectangle2D caret = editor.modelToView2D(offset);
                    assertNotNull(caret);
                    // Swing may map the exact caret edge to the following character.
                    assertEquals(offset,
                            editor.viewToModel2D(new Point2D.Double(caret.getX() - 1,
                                    caret.getY() + caret.getHeight() / 2)), "offset " + offset);
                }
            } catch (javax.swing.text.BadLocationException e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    public void paintsHighlightedAndSelectedTextOffscreen() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required for editor rendering");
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
            assertTrue(hasText, "Editor should paint text or selection over its background");
            assertEquals(text, editor.getText());
        });
    }

    @Test
    public void wordWrapWrapsRowsAndKeepsLogicalColumns() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            javax.swing.JEditorPane editor = new javax.swing.JEditorPane();
            editor.setContentType("text/java");
            editor.setText("int x = 1;\n" + "int aVeryLongName = 1 + 2 + 3 + 4 + 5 + 6 + 7 + 8 + 9 + 10 + 11 + 12;");
            editor.setBorder(null);
            editor.setSize(120, 400);
            try {
                double plain = editor.modelToView2D(editor.getDocument().getLength()).getY();
                DefaultSyntaxKit.setWordWrap(editor, true);
                editor.setSize(120, 400);
                assertTrue(DefaultSyntaxKit.isWordWrap(editor));
                double wrapped = editor.modelToView2D(editor.getDocument().getLength()).getY();
                assertTrue(wrapped > plain + editor.getFontMetrics(editor.getFont()).getHeight(),
                        "long line must occupy several rows");
                int end = editor.getDocument().getLength();
                assertEquals(end - 11, ActionUtils.getColumnNumber(editor, end));
                BufferedImage image = new BufferedImage(120, 400, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = image.createGraphics();
                editor.paint(g);
                g.dispose();
                DefaultSyntaxKit.setWordWrap(editor, false);
                assertFalse(DefaultSyntaxKit.isWordWrap(editor));
            } catch (javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    public void rainbowBracketsColorByNestingDepth() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            Configuration cfg = DefaultSyntaxKit.getConfig("java");
            cfg.put("RainbowBrackets", "true");
            try {
                javax.swing.JEditorPane editor = new javax.swing.JEditorPane();
                editor.setContentType("text/java");
                editor.setText("f(g(h()))");
                SyntaxDocument doc = (SyntaxDocument) editor.getDocument();
                int[] expected = {0, 1, 2, 2, 1, 0};
                int n = 0;
                for (java.util.Iterator<Token> it = doc.getTokens(0, doc.getLength()); it.hasNext();) {
                    Token t = it.next();
                    if (t.pairValue() != 0) {
                        assertEquals(expected[n++], doc.getBracketDepth(t));
                    }
                }
                assertEquals(6, n);
                editor.setSize(200, 50);
                BufferedImage image = new BufferedImage(200, 50, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = image.createGraphics();
                editor.paint(g);
                g.dispose();
                boolean magenta = false; // only the depth 1 bracket color is magenta-ish (anti-aliasing blurs exact matches)
                for (int yy = 0; yy < image.getHeight(); yy++) {
                    for (int xx = 0; xx < image.getWidth(); xx++) {
                        Color c = new Color(image.getRGB(xx, yy));
                        magenta |= c.getRed() > c.getGreen() + 40 && c.getBlue() > c.getGreen() + 40;
                    }
                }
                assertTrue(magenta, "depth 1 bracket color expected");
            } finally {
                cfg.put("RainbowBrackets", "false");
            }
        });
    }

    @Test
    public void wordWrapFollowsScrollPaneWidth() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            javax.swing.JEditorPane editor = new javax.swing.JEditorPane();
            javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(editor);
            editor.setContentType("text/java");
            editor.setText("int aVeryLongName = 1 + 2 + 3 + 4 + 5 + 6 + 7 + 8 + 9 + 10 + 11 + 12 + 13 + 14 + 15 + 16;");
            scroll.setSize(300, 200);
            scroll.doLayout();
            scroll.getViewport().doLayout();
            DefaultSyntaxKit.setWordWrap(editor, true);
            scroll.doLayout();
            scroll.getViewport().doLayout();
            assertTrue(editor.getScrollableTracksViewportWidth());
            assertTrue(editor.getWidth() <= scroll.getViewport().getWidth());
            assertTrue(editor.getPreferredSize().height > editor.getFontMetrics(editor.getFont()).getHeight() * 2);
        });
    }

    @Test
    public void javaAnnotationsAreTokens() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            javax.swing.JEditorPane editor = new javax.swing.JEditorPane();
            editor.setContentType("text/java");
            editor.setText("@Override\n@a.b.C(1) @interface X {}");
            SyntaxDocument doc = (SyntaxDocument) editor.getDocument();
            assertEquals(TokenType.ANNOTATION, doc.getTokenAt(3).type());
            assertEquals(9, doc.getTokenAt(3).length());
            assertEquals(6, doc.getTokenAt(12).length());
            assertEquals(TokenType.KEYWORD, doc.getTokenAt(23).type());
        });
    }

    @Test
    public void documentPositionUsesLinesNotPixels() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            javax.swing.JEditorPane editor = new javax.swing.JEditorPane();
            editor.setContentType("text/java");
            editor.setText("ab\ncdef\n\nxyz");
            assertEquals(0, ActionUtils.getDocumentPosition(editor, 1, 0));
            assertEquals(3, ActionUtils.getDocumentPosition(editor, 2, 0));
            assertEquals(5, ActionUtils.getDocumentPosition(editor, 2, 2));
            assertEquals(7, ActionUtils.getDocumentPosition(editor, 2, 99), "clamped to the line end");
            assertEquals(12, ActionUtils.getDocumentPosition(editor, 99, 99), "clamped to the last line");
            assertEquals(8, ActionUtils.getDocumentPosition(editor, 3, 0));
        });
    }
}
