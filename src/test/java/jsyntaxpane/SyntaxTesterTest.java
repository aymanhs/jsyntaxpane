package jsyntaxpane;

import java.awt.Component;
import java.awt.Container;
import java.awt.Color;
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
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.text.Document;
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
            JEditorPane target = new JEditorPane();
            GrammarPlayground playground;
            try {
                playground = new GrammarPlayground(target, (name, definition) -> { }, () -> { });
            } catch (java.io.IOException ex) {
                throw new AssertionError(ex);
            }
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
                source.setText("state CODE:\n  \"x\" -> STRING, enter MISSING\n");
                playground.apply();
                assertEquals("Line 2:", error.getText());
                assertTrue(error.isVisible());
            } finally {
                playground.dispose();
            }
        });
    }

    @Test
    public void grammarEditorTracksAppearanceWithoutReplacingDraft() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane target = new JEditorPane();
            target.setBackground(new Color(0x1e1e1e));
            target.setForeground(new Color(0xd4d4d4));
            int listeners = target.getPropertyChangeListeners("background").length;
            GrammarPlayground playground;
            try {
                playground = new GrammarPlayground(target, (name, definition) -> { }, () -> { });
            } catch (java.io.IOException ex) {
                throw new AssertionError(ex);
            }
            JEditorPane source = findNamedComponent(playground, JEditorPane.class, "grammarSource");
            try {
                JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, source);
                assertNotNull(scroll);
                LineNumbersRuler ruler = assertInstanceOf(LineNumbersRuler.class, scroll.getRowHeader().getView());
                assertEquals(target.getBackground(), source.getBackground());
                assertEquals(target.getForeground(), source.getForeground());
                Color darkGutter = ruler.getBackground();
                source.setText("state CODE:\n  otherwise -> skip\n# draft\n");
                source.select(3, 10);
                Document draft = source.getDocument();
                String text = source.getText();
                target.setBackground(Color.WHITE);
                target.setForeground(Color.BLACK);
                target.setCaretColor(Color.RED);
                target.setSelectionColor(Color.BLUE);
                target.setSelectedTextColor(Color.YELLOW);
                assertEquals(Color.WHITE, source.getBackground());
                assertEquals(Color.BLACK, source.getForeground());
                assertEquals(Color.RED, source.getCaretColor());
                assertEquals(Color.BLUE, source.getSelectionColor());
                assertEquals(Color.YELLOW, source.getSelectedTextColor());
                assertNotEquals(darkGutter, ruler.getBackground());
                assertSame(draft, source.getDocument());
                assertEquals(text, source.getText());
                assertEquals(3, source.getSelectionStart());
                assertEquals(10, source.getSelectionEnd());
                target.setBackground(new Color(0x1e1e1e));
                target.setForeground(new Color(0xd4d4d4));
                assertEquals(darkGutter, ruler.getBackground());
            } finally {
                playground.dispose();
            }
            assertEquals(listeners, target.getPropertyChangeListeners("background").length);
            target.setBackground(Color.WHITE);
            assertNotEquals(target.getBackground(), source.getBackground());
        });
    }

    @Test
    public void grammarRuleNavigationScrollsIntoView() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            GrammarPlayground playground;
            try {
                playground = new GrammarPlayground(new JEditorPane(), (name, definition) -> { }, () -> { });
            } catch (java.io.IOException ex) {
                throw new AssertionError(ex);
            }
            try {
                JEditorPane source = findNamedComponent(playground, JEditorPane.class, "grammarSource");
                source.setText("# comment\n".repeat(100) + "state CODE:\n  otherwise -> skip\n");
                playground.apply();
                playground.setVisible(true);
                playground.jumpToRule(102);
                int offset = source.getDocument().getDefaultRootElement().getElement(101).getStartOffset();
                assertEquals(offset, source.getCaretPosition());
                try {
                    assertTrue(source.getVisibleRect().intersects(source.modelToView2D(offset).getBounds()));
                } catch (javax.swing.text.BadLocationException ex) {
                    throw new AssertionError(ex);
                }
            } finally {
                playground.dispose();
            }
        });
    }

    @Test
    public void traceRuleMarkerMovesFollowsThemeAndClearsAfterEdits() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        GrammarPlayground[] window = new GrammarPlayground[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                DefaultSyntaxKit.initKit();
                JEditorPane target = new JEditorPane();
                target.setBackground(Color.WHITE);
                target.setForeground(Color.BLACK);
                GrammarPlayground playground;
                try {
                    playground = window[0] = new GrammarPlayground(target, (name, definition) -> { }, () -> { });
                } catch (java.io.IOException ex) {
                    throw new AssertionError(ex);
                }
                JEditorPane source = findNamedComponent(playground, JEditorPane.class, "grammarSource");
                source.setText("state CODE:\n  \"x\" -> IDENTIFIER\n  otherwise -> skip\n");
                playground.apply();
                playground.setVisible(true);
                int offset = source.getDocument().getDefaultRootElement().getElement(1).getStartOffset();
                source.setCaretPosition(offset);
                BufferedImage before = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
                var graphics = before.createGraphics();
                source.paint(graphics);
                graphics.dispose();
                playground.jumpToRule(2);
                GutterMarkers markers = GutterMarkers.get(source);
                assertEquals(java.util.Set.of(2), markers.getMarkers().keySet());
                Color lightMarker = markers.getMarkers().get(2).color();
                BufferedImage after = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
                graphics = after.createGraphics();
                source.paint(graphics);
                graphics.dispose();
                try {
                    int y = (int) source.modelToView2D(offset).getCenterY();
                    int x = source.getWidth() - 10;
                    assertNotEquals(before.getRGB(x, y), after.getRGB(x, y), "Trace line should be visibly tinted");
                } catch (javax.swing.text.BadLocationException ex) {
                    throw new AssertionError(ex);
                }
                playground.jumpToRule(3);
                assertEquals(java.util.Set.of(3), markers.getMarkers().keySet());
                target.setBackground(new Color(0x1e1e1e));
                target.setForeground(new Color(0xd4d4d4));
                assertNotEquals(lightMarker, markers.getMarkers().get(3).color());
                try {
                    source.getDocument().insertString(0, "# comment\n", null);
                } catch (javax.swing.text.BadLocationException ex) {
                    throw new AssertionError(ex);
                }
                playground.apply();
                playground.jumpToRule(4);
            });
            SwingUtilities.invokeAndWait(() -> {
                JEditorPane source = findNamedComponent(window[0], JEditorPane.class, "grammarSource");
                assertEquals(java.util.Set.of(4), GutterMarkers.get(source).getMarkers().keySet());
                source.setText("state CODE:\n  /[/ -> STRING\n");
            });
            SwingUtilities.invokeAndWait(() -> {
                JEditorPane source = findNamedComponent(window[0], JEditorPane.class, "grammarSource");
                assertTrue(GutterMarkers.get(source).getMarkers().isEmpty());
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> { if (window[0] != null) window[0].dispose(); });
        }
    }

    @Test
    public void inspectorShowsTokensAndTraceAndPreviewRestoresLanguage() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SyntaxTester[] holder = new SyntaxTester[1];
        GrammarPlayground[] window = new GrammarPlayground[1];
        java.util.concurrent.CountDownLatch traced = new java.util.concurrent.CountDownLatch(1);
        try {
            SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            SyntaxTester tester = holder[0] = new SyntaxTester();
            JEditorPane target = findComponent(tester, JEditorPane.class);
                Document originalDocument = target.getDocument();
                target.setText("\"abc\" x");
                findNamedButton(tester, "grammarButton").doClick();
                GrammarPlayground playground = window[0] = Arrays.stream(java.awt.Window.getWindows())
                        .filter(item -> item instanceof GrammarPlayground && item.isVisible())
                        .map(item -> (GrammarPlayground) item).findFirst().orElseThrow();
                JComboBox<?> languages = findNamedComponent(tester, JComboBox.class, "language");
                assertFalse(languages.isEnabled());
                JEditorPane source = findNamedComponent(playground, JEditorPane.class, "grammarSource");
                source.setText("""
                        state CODE:
                          "\\"" -> STRING, enter STRING
                          otherwise -> IDENTIFIER
                        state STRING:
                          "\\"" -> STRING, pop
                          otherwise -> STRING
                        """);
                target.select(2, 3);
                playground.apply();
                assertEquals("b", target.getSelectedText());
                assertSame(originalDocument, target.getDocument());
                var inspectorToggle = findNamedToggle(tester, "inspectorToggle");
                assertNotNull(inspectorToggle.getIcon());
                assertEquals("Inspector", inspectorToggle.getAccessibleContext().getAccessibleName());
                inspectorToggle.doClick();
                JTable tokens = findNamedComponent(tester, JTable.class, "inspectorTokens");
                JTable trace = findNamedComponent(tester, JTable.class, "inspectorTrace");
                assertTrue(tokens.getRowCount() > 0);
                assertEquals("\"abc\"", tokens.getValueAt(0, 1));
                assertEquals(TokenType.STRING, tokens.getValueAt(0, 2));
                trace.getModel().addTableModelListener(e -> { if (trace.getRowCount() > 1) traced.countDown(); });
                target.setCaretPosition(0);
                findNamedButton(tester, "inspectorRunTrace").doClick();
            });
            assertTrue(traced.await(10, java.util.concurrent.TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                SyntaxTester tester = holder[0];
                GrammarPlayground playground = window[0];
                JEditorPane target = findComponent(tester, JEditorPane.class);
                JEditorPane source = findNamedComponent(playground, JEditorPane.class, "grammarSource");
                JTable trace = findNamedComponent(tester, JTable.class, "inspectorTrace");
                assertTrue(trace.getRowCount() > 1);
                assertEquals("CODE", trace.getValueAt(0, 3));
                assertEquals("STRING", trace.getValueAt(0, 4));
                assertEquals("", trace.getValueAt(1, 3));
                assertEquals("", trace.getValueAt(1, 4));
                assertEquals("STRING", trace.getValueAt(2, 3));
                assertEquals("CODE", trace.getValueAt(2, 4));
                trace.setRowSelectionInterval(1, 1);
                assertEquals("abc", target.getSelectedText());
                assertEquals(source.getDocument().getDefaultRootElement().getElement(5).getStartOffset(),
                        source.getCaretPosition());
                source.setCaretPosition(0);
                var cell = trace.getCellRect(1, 0, true);
                trace.dispatchEvent(new MouseEvent(trace, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(),
                        0, cell.x + 1, cell.y + 1, 1, false, MouseEvent.BUTTON1));
                assertEquals(source.getDocument().getDefaultRootElement().getElement(5).getStartOffset(),
                        source.getCaretPosition());
                source.setText("state CODE:\n  /[/ -> STRING\n");
                playground.apply();
                source.setCaretPosition(0);
                trace.setRowSelectionInterval(0, 0);
                assertEquals(0, source.getCaretPosition());
                assertEquals(TokenType.STRING, ((SyntaxDocument) target.getDocument()).getTokenAt(1).type());
                findNamedToggle(tester, "inspectorToggle").doClick();
                assertFalse(findNamedComponent(tester, TesterInspector.class, "testerInspector").isVisible());
                target.setText("class");
                assertEquals(0, trace.getRowCount());
                tester.setDarkMode(true);
                assertEquals(TokenType.IDENTIFIER, ((SyntaxDocument) target.getDocument()).getTokenAt(0).type());
                playground.dispose();
                window[0] = null;
                assertTrue(findNamedComponent(tester, JComboBox.class, "language").isEnabled());
                assertEquals(TokenType.KEYWORD, ((SyntaxDocument) target.getDocument()).getTokenAt(0).type());
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (window[0] != null) window[0].dispose();
                if (holder[0] != null) holder[0].dispose();
            });
        }
    }

    @Test
    public void inspectorFollowsCaretWithoutChangingEditorSelection() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var definition = RuleLexer.read(new java.io.StringReader("""
                state CODE:
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> skip
                """));
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = new JEditorPane();
            editor.setDocument(new SyntaxDocument(definition.newLexer()));
            editor.setText("alpha ".repeat(100));
            TesterInspector inspector = new TesterInspector(editor, line -> { });
            javax.swing.JFrame frame = new javax.swing.JFrame();
            try {
                frame.add(inspector);
                frame.setSize(400, 200);
                inspector.setVisible(true);
                frame.setVisible(true);
                JTable tokens = findNamedComponent(inspector, JTable.class, "inspectorTokens");
                javax.swing.JTabbedPane tabs = findComponent(inspector, javax.swing.JTabbedPane.class);
                tabs.setSelectedIndex(1);
                frame.validate();
                JButton run = findNamedButton(inspector, "inspectorRunTrace");
                assertNotNull(run.getIcon());
                assertEquals("Run trace", run.getToolTipText());
                assertEquals("Run trace", run.getAccessibleContext().getAccessibleName());
                assertTrue(run.getWidth() < tabs.getWidth());
                tabs.setSelectedIndex(0);
                editor.setCaretPosition(2);
                assertEquals(0, tokens.getSelectedRow());
                assertEquals(2, editor.getCaretPosition());
                assertNull(editor.getSelectedText());

                editor.setCaretPosition(99 * 6 + 2);
                assertEquals(99, tokens.getSelectedRow());
                assertTrue(tokens.getVisibleRect().intersects(tokens.getCellRect(99, 0, true)));
                editor.setCaretPosition(5);
                assertEquals(-1, tokens.getSelectedRow());
                editor.setCaretPosition(6);
                assertEquals(1, tokens.getSelectedRow());
                editor.setCaretPosition(editor.getDocument().getLength());
                assertEquals(-1, tokens.getSelectedRow());

                tokens.setRowSelectionInterval(3, 3);
                assertEquals("alpha", editor.getSelectedText());
                assertEquals(3, tokens.getSelectedRow());

                editor.setText("first second");
                editor.setCaretPosition(7);
                inspector.refresh();
                assertEquals(1, tokens.getSelectedRow());
                assertEquals(7, editor.getCaretPosition());

                inspector.setVisible(false);
                editor.setCaretPosition(1);
                inspector.setVisible(true);
                assertEquals(0, tokens.getSelectedRow());
                assertEquals(1, editor.getCaretPosition());
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    public void inspectorFollowsEditorColorsAcrossTabs() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane editor = new JEditorPane();
            TesterInspector inspector = new TesterInspector(editor, line -> { });
            JTable tokens = findNamedComponent(inspector, JTable.class, "inspectorTokens");
            JTable trace = findNamedComponent(inspector, JTable.class, "inspectorTrace");
            javax.swing.JTabbedPane tabs = findComponent(inspector, javax.swing.JTabbedPane.class);
            assertEquals(2, tabs.getTabCount());
            assertEquals("Tokens", tabs.getTitleAt(0));
            assertEquals("Trace", tabs.getTitleAt(1));
            JButton run = findNamedButton(inspector, "inspectorRunTrace");
            Color dark = new Color(0x1e1e1e);
            Color lightText = new Color(0xd4d4d4);
            editor.setBackground(dark);
            editor.setForeground(lightText);
            editor.setSelectionColor(Color.BLUE);
            editor.setSelectedTextColor(Color.WHITE);
            for (JTable table : new JTable[] {tokens, trace}) {
                assertEquals(dark, table.getBackground());
                assertEquals(lightText, table.getForeground());
                assertEquals(Color.BLUE, table.getSelectionBackground());
                assertEquals(Color.WHITE, table.getSelectionForeground());
                assertEquals(lightText, table.getTableHeader().getForeground());
                assertTrue(SyntaxStyles.isDark(table.getTableHeader().getBackground()));
                JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, table);
                assertEquals(dark, scroll.getViewport().getBackground());
            }
            assertEquals(lightText, run.getForeground());
            for (int i = 0; i < tabs.getTabCount(); i++) {
                assertTrue(SyntaxStyles.isDark(tabs.getBackgroundAt(i)));
                assertEquals(lightText, tabs.getForegroundAt(i));
            }
            editor.setBackground(Color.WHITE);
            editor.setForeground(Color.BLACK);
            assertEquals(Color.WHITE, tokens.getBackground());
            assertEquals(Color.WHITE, trace.getBackground());
            assertEquals(Color.BLACK, run.getForeground());
            assertFalse(SyntaxStyles.isDark(tabs.getBackgroundAt(0)));
        });
    }

    @Test
    public void traceSelectionIsVisibleAndScrolledEvenWithoutEditorFocus() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var definition = RuleLexer.read(new java.io.StringReader("""
                state CODE:
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> skip
                """));
        String text = "alpha\n".repeat(120);
        int start = text.lastIndexOf("alpha");
        var steps = definition.trace(text).steps();
        int row = -1;
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).start() == start && steps.get(i).length() == 5) row = i;
        }
        assertTrue(row >= 0);
        final int traceRow = row;
        javax.swing.JFrame[] frame = new javax.swing.JFrame[1];
        JEditorPane[] editor = new JEditorPane[1];
        TesterInspector[] inspector = new TesterInspector[1];
        java.util.concurrent.CountDownLatch traced = new java.util.concurrent.CountDownLatch(1);
        try {
            SwingUtilities.invokeAndWait(() -> {
                editor[0] = new JEditorPane();
                editor[0].setDocument(new SyntaxDocument(definition.newLexer()));
                editor[0].setText(text);
                inspector[0] = new TesterInspector(editor[0], line -> { });
                inspector[0].setVisible(true);
                findComponent(inspector[0], javax.swing.JTabbedPane.class).setSelectedIndex(1);
                frame[0] = new javax.swing.JFrame();
                frame[0].add(new JScrollPane(editor[0]), java.awt.BorderLayout.CENTER);
                frame[0].add(inspector[0], java.awt.BorderLayout.SOUTH);
                inspector[0].setPreferredSize(new java.awt.Dimension(500, 140));
                frame[0].setSize(500, 300);
                frame[0].setVisible(true);
                JTable trace = findNamedComponent(inspector[0], JTable.class, "inspectorTrace");
                trace.getModel().addTableModelListener(e -> { if (trace.getRowCount() > traceRow) traced.countDown(); });
                findNamedButton(inspector[0], "inspectorRunTrace").doClick();
            });
            assertTrue(traced.await(10, java.util.concurrent.TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                JTable trace = findNamedComponent(inspector[0], JTable.class, "inspectorTrace");
                trace.setRowSelectionInterval(traceRow, traceRow);
                assertEquals("alpha", editor[0].getSelectedText());
                assertEquals(start, editor[0].getCaretPosition());
                try {
                    assertTrue(editor[0].getVisibleRect().intersects(editor[0].modelToView2D(start).getBounds()));
                } catch (javax.swing.text.BadLocationException ex) {
                    throw new AssertionError(ex);
                }
                editor[0].getCaret().setSelectionVisible(false);
                assertTrue(Arrays.stream(editor[0].getHighlighter().getHighlights())
                        .anyMatch(h -> h.getStartOffset() == start && h.getEndOffset() == start + 5));
                editor[0].setCaretPosition(0);
                assertFalse(Arrays.stream(editor[0].getHighlighter().getHighlights())
                        .anyMatch(h -> h.getStartOffset() == start && h.getEndOffset() == start + 5));
                var cell = trace.getCellRect(traceRow, 0, true);
                trace.dispatchEvent(new MouseEvent(trace, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(),
                        0, cell.x + 1, cell.y + 1, 1, false, MouseEvent.BUTTON1));
                assertEquals("alpha", editor[0].getSelectedText());
                inspector[0].setVisible(false);
                assertFalse(Arrays.stream(editor[0].getHighlighter().getHighlights())
                        .anyMatch(h -> h.getStartOffset() == start && h.getEndOffset() == start + 5));
                editor[0].setText("edited");
                assertEquals(0, trace.getRowCount());
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> { if (frame[0] != null) frame[0].dispose(); });
        }
    }

    @Test
    public void inspectorRerunsStaleTrace() throws Exception {
        var definition = RuleLexer.read(new java.io.StringReader("""
                state CODE:
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> skip
                """));
        TesterInspector[] inspector = new TesterInspector[1];
        JEditorPane[] editor = new JEditorPane[1];
        java.util.concurrent.CountDownLatch first = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch second = new java.util.concurrent.CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> {
            editor[0] = new JEditorPane();
            editor[0].setDocument(new SyntaxDocument(definition.newLexer()));
            editor[0].setText("first");
            inspector[0] = new TesterInspector(editor[0], line -> { });
            JTable trace = findNamedComponent(inspector[0], JTable.class, "inspectorTrace");
            trace.getModel().addTableModelListener(e -> { if (trace.getRowCount() > 0) first.countDown(); });
            findNamedButton(inspector[0], "inspectorRunTrace").doClick();
        });
        assertTrue(first.await(10, java.util.concurrent.TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> {
            JTable trace = findNamedComponent(inspector[0], JTable.class, "inspectorTrace");
            editor[0].setText("second");
            assertEquals(0, trace.getRowCount());
            trace.getModel().addTableModelListener(e -> { if (trace.getRowCount() > 0) second.countDown(); });
            findNamedButton(inspector[0], "inspectorRunTrace").doClick();
        });
        assertTrue(second.await(10, java.util.concurrent.TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> {
            JTable trace = findNamedComponent(inspector[0], JTable.class, "inspectorTrace");
            assertEquals("second", trace.getValueAt(0, 1));
            trace.setSize(1000, trace.getRowHeight());
            trace.doLayout();
            assertTrue(trace.getColumnModel().getColumn(2).getWidth()
                    > trace.getColumnModel().getColumn(0).getWidth() * 3);
            assertTrue(trace.getColumnModel().getColumn(2).getWidth()
                    > trace.getColumnModel().getColumn(3).getWidth() * 2);
            var ruleCell = trace.getCellRect(0, 2, true);
            MouseEvent hover = new MouseEvent(trace, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0,
                    ruleCell.x + 1, ruleCell.y + 1, 0, false);
            assertEquals(trace.getValueAt(0, 2), trace.getToolTipText(hover));
        });
    }

    @Test
    public void inspectorTracesSelectionWithDocumentOffsetsAndContext() throws Exception {
        var definition = RuleLexer.read(new java.io.StringReader("""
                state CODE:
                  "\\"" -> STRING, enter STRING
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> skip
                state STRING:
                  exits:
                    "\\"" -> STRING
                  /[a-z]+/ -> STRING
                  otherwise -> STRING
                """));
        TesterInspector[] inspector = new TesterInspector[1];
        JEditorPane[] editor = new JEditorPane[1];
        java.util.concurrent.CountDownLatch traced = new java.util.concurrent.CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> {
            editor[0] = new JEditorPane();
            editor[0].setDocument(new SyntaxDocument(definition.newLexer()));
            editor[0].setText("first\n\"hello\"\nlast");
            inspector[0] = new TesterInspector(editor[0], line -> { });
            inspector[0].setVisible(true);
            editor[0].select(8, 11);
            JTable trace = findNamedComponent(inspector[0], JTable.class, "inspectorTrace");
            trace.getModel().addTableModelListener(e -> { if (trace.getRowCount() > 0) traced.countDown(); });
            findNamedButton(inspector[0], "inspectorRunTrace").doClick();
            editor[0].setCaretPosition(0);
        });
        assertTrue(traced.await(10, java.util.concurrent.TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> {
            JTable trace = findNamedComponent(inspector[0], JTable.class, "inspectorTrace");
            JLabel status = findNamedComponent(inspector[0], JLabel.class, "inspectorTraceStatus");
            assertEquals(1, trace.getRowCount());
            assertEquals("2:2", trace.getValueAt(0, 0));
            assertEquals("hello", trace.getValueAt(0, 1));
            assertEquals("", trace.getValueAt(0, 3));
            assertEquals("", trace.getValueAt(0, 4));
            assertTrue(status.getText().contains("selection 2:3-2:6"));
            assertEquals(0, editor[0].getCaretPosition());
            trace.setRowSelectionInterval(0, 0);
            assertEquals("hello", editor[0].getSelectedText());
        });
    }

    @Test
    public void playgroundKeepsPreviewWhenThereIsNoUsableLexer() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane target = new JEditorPane();
            target.setText("abc");
            GrammarPlayground playground;
            try {
                playground = new GrammarPlayground(target, (name, definition) -> { }, () -> { });
            } catch (java.io.IOException ex) {
                throw new AssertionError(ex);
            }

            try {
                JEditorPane source = findNamedComponent(playground, JEditorPane.class, "grammarSource");
                JLabel status = findNamedComponent(playground, JLabel.class, "grammarStatus");
                source.setText("patterns:\n  digit /[0-9]/\n");
                playground.apply();
                assertTrue(status.getText().contains("pattern library"));
                assertEquals("abc", target.getText());
                source.setText("state CODE:\n  otherwise -> pop, retry\n");
                playground.apply();
                assertTrue(status.getText().contains("Cannot pop"));
                assertEquals("Line 2:", findNamedButton(playground, "grammarErrorLine").getText());
                assertTrue(findNamedButton(playground, "grammarErrorLine").isVisible());
                assertEquals("abc", target.getText());
            } finally {
                playground.dispose();
            }
        });
    }

    @Test
    public void grammarEditorLoadsSavesAndResolvesSiblingImports(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path imported = dir.resolve("shared.syntax");
        Path sourceFile = dir.resolve("custom.syntax");
        Path saved = dir.resolve("saved.syntax");
        Files.writeString(imported, "state CODE:\n  word \"hello\" -> KEYWORD\n");
        Files.writeString(sourceFile, "import \"shared\" as shared\nstate CODE:\n  include shared\n");
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane target = new JEditorPane();
            target.setContentType("text/java");
            target.setText("hello");
            try {
                GrammarPlayground editor = new GrammarPlayground(target, (name, definition) ->
                        ((SyntaxDocument) target.getDocument()).setLexer(definition.newLexer()), () -> { });
                try {
                    editor.load(sourceFile);
                    assertEquals(TokenType.KEYWORD, ((SyntaxDocument) target.getDocument()).getTokenAt(0).type());
                    JEditorPane grammar = findNamedComponent(editor, JEditorPane.class, "grammarSource");
                    grammar.setText(grammar.getText() + "\n# saved\n");
                    editor.saveTo(saved);
                    assertEquals(grammar.getText(), Files.readString(saved));
                } finally {
                    editor.dispose();
                }
            } catch (java.io.IOException ex) {
                throw new AssertionError(ex);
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
                JComboBox<?> languages = findNamedComponent(tester, JComboBox.class, "language");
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
                JComboBox<?> languages = findNamedComponent(tester, JComboBox.class, "language");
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
                JComboBox<?> languages = findNamedComponent(tester, JComboBox.class, "language");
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
                JComboBox<?> languages = findNamedComponent(tester, JComboBox.class, "language");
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
