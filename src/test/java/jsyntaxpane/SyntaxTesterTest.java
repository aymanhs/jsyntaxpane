package jsyntaxpane;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.LookAndFeel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import jsyntaxpane.components.GutterMarkers;
import jsyntaxpane.components.LineNumbersRuler;
import jsyntaxpane.actions.CaretMonitor;
import jsyntaxpane.lexers.RuleLexer;
import jsyntaxpane.util.DemoSettings;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

public class SyntaxTesterTest {

    @Test
    public void restoresZoomAndWindowSizeAndKeepsZoomThroughKitChanges(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        new DemoSettings(dir).putAll(java.util.Map.of(
                "zoom", "20", "window.width", "640", "window.height", "480"));
        SwingUtilities.invokeAndWait(() -> {
            SyntaxTester tester = new SyntaxTester(new DemoSettings(dir));
            try {
                JEditorPane editor = findComponent(tester, JEditorPane.class);
                assertEquals(640, tester.getWidth());
                assertEquals(480, tester.getHeight());
                assertEquals(20f, editor.getFont().getSize2D());
                findNamedComponent(tester, JComboBox.class, "language").setSelectedItem("text/python");
                assertEquals(20f, editor.getFont().getSize2D());
                tester.setDarkMode(true);
                assertEquals(20f, editor.getFont().getSize2D());
                editor.getActionMap().get("zoom-reset").actionPerformed(
                        new java.awt.event.ActionEvent(editor, 0, "zoom-reset"));
                assertEquals(editor.getFont().getSize2D(),
                        Float.parseFloat(new DemoSettings(dir).get("zoom")));
                assertNotEquals(20f, editor.getFont().getSize2D());
            } finally {
                tester.dispose();
            }
        });
    }

    @Test
    public void preferencesSurviveRestart(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SyntaxTester[] first = new SyntaxTester[1];
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.setTheme(null);
            SyntaxTester tester = new SyntaxTester(new DemoSettings(dir));
            first[0] = tester;
            JEditorPane editor = findComponent(tester, JEditorPane.class);
            tester.setVisible(true);
            editor.requestFocusInWindow();
        });
        SwingUtilities.invokeAndWait(() -> {
            SyntaxTester tester = first[0];
            JEditorPane editor = findComponent(tester, JEditorPane.class);
            JButton lines = findActionButton(tester, editor.getActionMap().get("toggle-lines"));
            assertNotNull(lines);
            assertNotNull(((DefaultSyntaxKit) editor.getEditorKit()).getComponent(editor, LineNumbersRuler.class));
            lines.getAction().actionPerformed(new java.awt.event.ActionEvent(editor, 0, "toggle-lines"));
            assertNull(((DefaultSyntaxKit) editor.getEditorKit()).getComponent(editor, LineNumbersRuler.class));
        });
        SwingUtilities.invokeAndWait(() -> {
            SyntaxTester tester = first[0];
            try {
                assertEquals("false", new DemoSettings(dir).get("component.jsyntaxpane.components.LineNumbersRuler"));
                findNamedComponent(tester, JComboBox.class, "theme").setSelectedItem("monokai");
                findNamedToggle(tester, "dark").doClick();
                findNamedToggle(tester, "wrap").doClick();
                findNamedToggle(tester, "rainbow").doClick();
                findNamedToggle(tester, "useTabs").doClick();
                findNamedToggle(tester, "jsyntaxpane.components.MinimapComponent").doClick();
                findNamedComponent(tester, JComboBox.class, "language").setSelectedItem("text/python");
            } finally {
                tester.dispose();
            }
        });
        SwingUtilities.invokeAndWait(() -> {
            SyntaxTester tester = new SyntaxTester(new DemoSettings(dir));
            try {
                assertEquals("monokai", findNamedComponent(tester, JComboBox.class, "theme").getSelectedItem());
                assertFalse(findNamedToggle(tester, "dark").isSelected());
                assertTrue(findNamedToggle(tester, "wrap").isSelected());
                assertFalse(findNamedToggle(tester, "rainbow").isSelected());
                assertTrue(findNamedToggle(tester, "useTabs").isSelected());
                assertTrue(findNamedToggle(tester, "jsyntaxpane.components.MinimapComponent").isSelected());
                assertEquals("text/python",
                        findNamedComponent(tester, JComboBox.class, "language").getSelectedItem());
                JEditorPane editor = findComponent(tester, JEditorPane.class);
                assertNull(((DefaultSyntaxKit) editor.getEditorKit()).getComponent(editor, LineNumbersRuler.class));
            } finally {
                tester.dispose();
                DefaultSyntaxKit.setTheme(null);
            }
        });
    }

    @Test
    public void testerUsesConfiguredThemeAndEditorOptions(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Files.writeString(dir.resolve("config.properties"),
                "Theme = monokai\nWordWrap = true\nRainbowBrackets = false\n");
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit(dir);
            SyntaxTester tester = new SyntaxTester();
            try {
                JComboBox<?> theme = findNamedComponent(tester, JComboBox.class, "theme");
                assertEquals("monokai", theme.getSelectedItem());
                assertTrue(findNamedToggle(tester, "dark").isSelected());
                JEditorPane editor = findComponent(tester, JEditorPane.class);
                assertTrue(DefaultSyntaxKit.isWordWrap(editor));
                assertFalse(DefaultSyntaxKit.isRainbowBrackets(editor));
            } finally {
                tester.dispose();
                DefaultSyntaxKit.setTheme(null);
                var config = DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class);
                config.remove("Theme");
                config.remove("WordWrap");
                config.remove("RainbowBrackets");
            }
        });
    }

    @Test
    public void grammarErrorsNavigateToTheirLineAndClearWhenEdited() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            GrammarPlayground playground = new GrammarPlayground(new JEditorPane());
            try {
                JEditorPane source = findComponent(playground, JEditorPane.class);
                JButton error = findNamedButton(playground, "grammarErrorLine");
                source.setText("state CODE:\n  /[/ -> KEYWORD\n");
                playground.apply();
                assertTrue(error.isVisible());
                assertEquals("Line 2:", error.getText());
                source.setCaretPosition(0);
                error.doClick();
                assertEquals("state CODE:\n".length(), source.getCaretPosition());
                source.setText("state CODE:\n  otherwise -> skip\n");
                assertFalse(error.isVisible());
                playground.apply();
                assertFalse(error.isVisible());
            } finally {
                playground.dispose();
            }
        });
    }
    @Test
    public void caretMonitorStopsUpdatingAfterClose() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            new JScrollPane(editor);
            editor.setContentType("text/java");
            editor.setText("abc\ndef");
            editor.setSize(300, 100);
            var graphics = new BufferedImage(300, 100, BufferedImage.TYPE_INT_RGB).createGraphics();
            try {
                editor.paint(graphics);
            } finally {
                graphics.dispose();
            }
            JLabel label = new JLabel();
            CaretMonitor monitor = new CaretMonitor(editor, label);
            editor.setCaretPosition(5);
            assertEquals("2:2 (5)", label.getText());
            editor.select(2, 6);
            assertEquals("1:3 - 2:3 (4)", label.getText());
            monitor.close();
            monitor.close();
            assertFalse(Arrays.asList(editor.getCaretListeners()).contains(monitor));
            editor.setCaretPosition(0);
            assertEquals("1:3 - 2:3 (4)", label.getText());
        });
    }

    @Test
    public void testerReinstallsCaretMonitorAfterDisposeAndReopen() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            SyntaxTester tester = new SyntaxTester();
            JEditorPane editor = findComponent(tester, JEditorPane.class);
            try {
                assertNotNull(editor);
                assertEquals(1, caretMonitorCount(editor));
                editor.setText("abc\ndef");
                editor.setCaretPosition(5);
                tester.dispose();
                assertEquals(0, caretMonitorCount(editor));
                tester.setVisible(true);
                assertEquals(1, caretMonitorCount(editor));
            } finally {
                tester.dispose();
            }
            assertEquals(0, caretMonitorCount(editor));
        });
    }

    private static long caretMonitorCount(JEditorPane editor) {
        return Arrays.stream(editor.getCaretListeners()).filter(CaretMonitor.class::isInstance).count();
    }

    @Test
    public void changingOneEditorDoesNotBreakAnotherUsingTheSameKit() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to initialize the editor kit");
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit kit = new DefaultSyntaxKit("java");
            JEditorPane first = new JEditorPane();
            JEditorPane second = new JEditorPane();
            new JScrollPane(first);
            new JScrollPane(second);
            first.setEditorKit(kit);
            second.setEditorKit(kit);
            second.setText("public class Second {}");

            first.setContentType("text/plain");
            assertEquals(TokenType.KEYWORD, ((SyntaxDocument) second.getDocument()).getTokenAt(0).type());
            assertTrue(kit.isComponentInstalled(second, "jsyntaxpane.components.PairsMarker"));
            second.setContentType("text/plain");
            second.setEditorKit(kit);
            second.setText("class Again {}");
            assertEquals(TokenType.KEYWORD, ((SyntaxDocument) second.getDocument()).getTokenAt(0).type());
            second.setContentType("text/plain");
        });
    }

    @Test
    public void highlightsAndEditsJava() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to initialize the editor kit");
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            new JScrollPane(editor);
            editor.setContentType("text/java");
            editor.setText("public class Example {}");

            SyntaxDocument document = (SyntaxDocument) editor.getDocument();
            assertEquals(TokenType.KEYWORD, document.getTokenAt(1).type());

            document.clearUndos();
            editor.setCaretPosition(editor.getDocument().getLength());
            editor.replaceSelection(" // comment");
            assertTrue(editor.getText().endsWith("// comment"));
            document.doUndo();
            assertEquals("public class Example {}", editor.getText());
            document.doRedo();
            assertTrue(editor.getText().endsWith("// comment"));
        });
    }

    @Test
    public void testerPreservesTextWhenChangingLanguage() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to create the tester");
        SwingUtilities.invokeAndWait(() -> {
            SyntaxTester tester = new SyntaxTester();
            try {
                tester.setVisible(true);
                JEditorPane editor = findComponent(tester, JEditorPane.class);
                JComboBox<?> languages = findComponent(tester, JComboBox.class);
                assertNotNull(editor);
                assertNotNull(languages);

                editor.setText("SELECT * FROM example");
                languages.setSelectedItem("text/sql");
                assertEquals("text/sql", ((DefaultSyntaxKit) editor.getEditorKit()).getContentType());
                assertEquals("SELECT * FROM example", editor.getText());
                SyntaxDocument document = (SyntaxDocument) editor.getDocument();
                assertEquals(TokenType.KEYWORD, document.getTokenAt(1).type());
            } finally {
                tester.dispose();
            }
        });
    }

    @Test
    public void testerSwitchesLanguagesKeepingTheText() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to create the tester");
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            SyntaxTester tester = new SyntaxTester();
            try {
                tester.setVisible(true);
                JEditorPane editor = findComponent(tester, JEditorPane.class);
                JComboBox<?> languages = findComponent(tester, JComboBox.class);
                String text = "/** @param value */\npublic class Example {}";
                editor.setText(text);
                languages.setSelectedItem("text/java");
                assertEquals(text, editor.getText());
                SyntaxDocument doc = (SyntaxDocument) editor.getDocument();
                assertInstanceOf(RuleLexer.class, doc.lexer);
                assertEquals(TokenType.KEYWORD, doc.getTokenAt(text.indexOf("public")).type());
                tester.setDarkMode(true);
                assertEquals(text, editor.getText());
                assertInstanceOf(RuleLexer.class, ((SyntaxDocument) editor.getDocument()).lexer);
                languages.setSelectedItem("text/java");
                assertEquals("text/java", ((DefaultSyntaxKit) editor.getEditorKit()).getContentType());
                assertEquals(text, editor.getText());
                assertEquals(TokenType.KEYWORD,
                        ((SyntaxDocument) editor.getDocument()).getTokenAt(text.indexOf("public")).type());
            } finally {
                tester.dispose();
            }
        });
    }

    @Test
    public void testerKeepsIndentPreferenceWhenDocumentsChange() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to create the tester");
        SwingUtilities.invokeAndWait(() -> {
            SyntaxTester tester = new SyntaxTester();
            try {
                tester.setVisible(true);
                JEditorPane editor = findComponent(tester, JEditorPane.class);
                JComboBox<?> languages = findComponent(tester, JComboBox.class);
                javax.swing.JToggleButton tabs = findNamedToggle(tester, "useTabs");
                assertNotNull(tabs);
                assertTrue(tabs.isShowing(), "The indentation toggle should be visible");
                assertTrue(SwingUtilities.convertRectangle(tabs.getParent(), tabs.getBounds(), tester.getContentPane())
                                .getMaxX() <= tester.getContentPane().getWidth(), "The indentation toggle should fit in the tester window");
                assertFalse(tabs.isSelected());
                assertEquals(Boolean.FALSE, editor.getDocument().getProperty(SyntaxDocument.USE_TABS_PROPERTY));

                tabs.doClick();
                assertEquals(Boolean.TRUE, editor.getDocument().getProperty(SyntaxDocument.USE_TABS_PROPERTY));
                editor.setText("x");
                editor.setCaretPosition(1);
                Object binding = editor.getInputMap().get(javax.swing.KeyStroke.getKeyStroke("TAB"));
                javax.swing.Action action = editor.getActionMap().get(binding);
                assertNotNull(action, "Tab should have an indentation action");
                action.actionPerformed(new java.awt.event.ActionEvent(editor, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
                assertEquals("x\t", editor.getText());
                languages.setSelectedItem("text/sql");
                assertEquals(Boolean.TRUE, editor.getDocument().getProperty(SyntaxDocument.USE_TABS_PROPERTY));
                tester.setDarkMode(true);
                assertEquals(Boolean.TRUE, editor.getDocument().getProperty(SyntaxDocument.USE_TABS_PROPERTY));
                editor.setDocument(editor.getEditorKit().createDefaultDocument());
                assertEquals(Boolean.TRUE, editor.getDocument().getProperty(SyntaxDocument.USE_TABS_PROPERTY));
                tabs.doClick();
                assertEquals(Boolean.FALSE, editor.getDocument().getProperty(SyntaxDocument.USE_TABS_PROPERTY));
            } finally {
                tester.dispose();
            }
        });
    }

    @Test
    public void darkToggleRecolorsEditorAndKeepsText() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to create the tester");
        SwingUtilities.invokeAndWait(() -> {
            LookAndFeel original = UIManager.getLookAndFeel();
            SyntaxTester tester = null;
            try {
                SyntaxTester.configureLookAndFeel();
                assertEquals("FlatLaf Light", UIManager.getLookAndFeel().getName());
                tester = new SyntaxTester();
                tester.setVisible(true);
                JEditorPane editor = findComponent(tester, JEditorPane.class);
                javax.swing.JToggleButton toggle = findComponent(tester, javax.swing.JToggleButton.class);
                assertNotNull(toggle, "toolbar has a dark toggle");
                editor.setText("public class Example {}");

                toggle.doClick();
                assertTrue(SyntaxStyles.isDark(editor.getBackground()));
                assertEquals(editor.getForeground(), editor.getCaretColor());
                assertEquals("public class Example {}", editor.getText());
                assertEquals(TokenType.KEYWORD, ((SyntaxDocument) editor.getDocument()).getTokenAt(1).type());

                toggle.doClick();
                assertFalse(SyntaxStyles.isDark(editor.getBackground()));
                assertEquals("public class Example {}", editor.getText());
            } catch (UnsupportedLookAndFeelException ex) {
                throw new AssertionError(ex);
            } finally {
                if (tester != null) tester.dispose();
                try {
                    UIManager.setLookAndFeel(original);
                } catch (UnsupportedLookAndFeelException ex) {
                    throw new AssertionError(ex);
                }
            }
        });
    }

    @Test
    public void testerGutterTogglesStylesAndNavigatesBookmarks() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to create the tester");
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            SyntaxTester tester = new SyntaxTester();
            try {
                tester.setVisible(true);
                JEditorPane editor = findComponent(tester, JEditorPane.class);
                JScrollPane scroll = findComponent(tester, JScrollPane.class);
                JButton previous = findNamedButton(tester, "previousBookmark");
                JButton next = findNamedButton(tester, "nextBookmark");
                JButton clear = findNamedButton(tester, "clearBookmarks");
                GutterMarkers markers = GutterMarkers.get(editor);
                assertTrue(SwingUtilities.convertRectangle(clear.getParent(), clear.getBounds(), tester.getContentPane())
                                .getMaxX() <= tester.getContentPane().getWidth(), "Bookmark controls should fit in the tester window");
                editor.setText("first\nsecond\nthird");
                assertFalse(previous.isEnabled());
                assertFalse(next.isEnabled());
                assertFalse(clear.isEnabled());

                clickMarker(scroll, 1, MouseEvent.BUTTON1);
                assertEquals(GutterMarkers.Shape.CIRCLE, markers.getMarkers().get(1).getShape());
                clickMarker(scroll, 1, MouseEvent.BUTTON2);
                assertEquals(GutterMarkers.Shape.CIRCLE, markers.getMarkers().get(1).getShape());
                clickMarker(scroll, 1, MouseEvent.BUTTON3);
                assertEquals(GutterMarkers.Shape.SQUARE, markers.getMarkers().get(1).getShape());
                clickMarker(scroll, 1, MouseEvent.BUTTON3);
                assertTrue(markers.getMarkers().isEmpty());

                clickMarker(scroll, 1, MouseEvent.BUTTON1);
                clickMarker(scroll, 3, MouseEvent.BUTTON3);
                assertNotEquals(markers.getMarkers().get(1).getColor(), markers.getMarkers().get(3).getColor());
                assertTrue(previous.isEnabled());
                assertTrue(next.isEnabled());
                assertTrue(clear.isEnabled());
                editor.setCaretPosition(0);
                next.doClick();
                assertEquals(3, caretLine(editor));
                next.doClick();
                assertEquals(1, caretLine(editor));
                previous.doClick();
                assertEquals(3, caretLine(editor));
                previous.doClick();
                assertEquals(1, caretLine(editor));
                editor.setCaretPosition(editor.getDocument().getDefaultRootElement().getElement(1).getStartOffset());
                previous.doClick();
                assertEquals(1, caretLine(editor));
                clear.doClick();
                assertTrue(markers.getMarkers().isEmpty());
                assertFalse(previous.isEnabled());
                assertFalse(next.isEnabled());
                assertFalse(clear.isEnabled());
            } finally {
                tester.dispose();
            }
        });
    }

    @Test
    public void testerPreservesBookmarksAcrossLanguageAndThemeChanges() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A display is required to create the tester");
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            SyntaxTester tester = new SyntaxTester();
            try {
                tester.setVisible(true);
                JEditorPane editor = findComponent(tester, JEditorPane.class);
                JScrollPane scroll = findComponent(tester, JScrollPane.class);
                JComboBox<?> languages = findComponent(tester, JComboBox.class);
                javax.swing.JToggleButton dark = findComponent(tester, javax.swing.JToggleButton.class);
                editor.setText("first\nsecond\nthird");
                GutterMarkers markers = GutterMarkers.get(editor);
                clickMarker(scroll, 2, MouseEvent.BUTTON1);
                clickMarker(scroll, 3, MouseEvent.BUTTON3);

                languages.setSelectedItem("text/sql");
                assertEquals(GutterMarkers.Shape.CIRCLE, markers.getMarkers().get(2).getShape());
                assertEquals(GutterMarkers.Shape.SQUARE, markers.getMarkers().get(3).getShape());
                dark.doClick();
                assertEquals(GutterMarkers.Shape.CIRCLE, markers.getMarkers().get(2).getShape());
                assertEquals(GutterMarkers.Shape.SQUARE, markers.getMarkers().get(3).getShape());
                clickMarker(scroll, 2, MouseEvent.BUTTON1);
                assertFalse(markers.getMarkers().containsKey(2));
                assertTrue(findNamedButton(tester, "clearBookmarks").isEnabled());
                editor.setDocument(editor.getEditorKit().createDefaultDocument());
                assertTrue(markers.getMarkers().isEmpty());
                assertFalse(findNamedButton(tester, "clearBookmarks").isEnabled());
            } finally {
                tester.dispose();
            }
        });
    }

    private static void clickMarker(JScrollPane scroll, int line, int button) {
        LineNumbersRuler ruler = (LineNumbersRuler) scroll.getRowHeader().getView();
        int height = ruler.getFontMetrics(ruler.getFont()).getHeight();
        ruler.dispatchEvent(new MouseEvent(ruler, MouseEvent.MOUSE_CLICKED, 1, 0,
                5, ruler.getInsets().top + (line - 1) * height + height / 2, 1, false, button));
    }

    private static int caretLine(JEditorPane editor) {
        return editor.getDocument().getDefaultRootElement().getElementIndex(editor.getCaretPosition()) + 1;
    }

    private static JButton findNamedButton(Container parent, String name) {
        for (Component component : parent.getComponents()) {
            if (component instanceof JButton && name.equals(component.getName())) {
                return (JButton) component;
            }
            if (component instanceof Container) {
                JButton found = findNamedButton((Container) component, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static javax.swing.JToggleButton findNamedToggle(Container parent, String name) {
        for (Component component : parent.getComponents()) {
            if (component instanceof javax.swing.JToggleButton && name.equals(component.getName())) {
                return (javax.swing.JToggleButton) component;
            }
            if (component instanceof Container) {
                javax.swing.JToggleButton found = findNamedToggle((Container) component, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static <T extends Component> T findComponent(Container parent, Class<T> type) {
        for (Component component : parent.getComponents()) {
            if (type.isInstance(component)) {
                return type.cast(component);
            }
            if (component instanceof Container) {
                T found = findComponent((Container) component, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static <T extends Component> T findNamedComponent(Container parent, Class<T> type, String name) {
        for (Component component : parent.getComponents()) {
            if (type.isInstance(component) && name.equals(component.getName())) {
                return type.cast(component);
            }
            if (component instanceof Container container) {
                T found = findNamedComponent(container, type, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JButton findActionButton(Container parent, javax.swing.Action action) {
        for (Component component : parent.getComponents()) {
            if (component instanceof JButton button && button.getAction() == action) return button;
            if (component instanceof Container container) {
                JButton found = findActionButton(container, action);
                if (found != null) return found;
            }
        }
        return null;
    }
}
