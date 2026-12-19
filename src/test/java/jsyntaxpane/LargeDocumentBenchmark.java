package jsyntaxpane;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.PlainView;
import javax.swing.text.Segment;
import javax.swing.text.View;
import javax.swing.text.ViewFactory;
import jsyntaxpane.components.TokenMarker;
import jsyntaxpane.lexers.JavaLexer;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Opt-in interactive benchmark; not part of the ordinary test suite.
 */
public class LargeDocumentBenchmark {
    private static final int[] SIZES = {1000, 10000, 30000, 50000, 100000};
    private static final int LOAD_SAMPLES = 3;
    private static final int EDIT_SAMPLES = 7;

    @Test
    public void measureViewportRuleEditor() throws Exception {
        assertFalse(GraphicsEnvironment.isHeadless(), "The benchmark requires a graphical display");
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        String text = sampleText(50000);
        JFrame[] frame = new JFrame[1];
        JEditorPane[] editor = new JEditorPane[1];
        JScrollPane[] scroll = new JScrollPane[1];
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        AtomicReference<CountDownLatch> completed = new AtomicReference<>();
        AtomicReference<CountDownLatch> visible = new AtomicReference<>();
        int[] visibleOffset = {-1};
        try {
            onEdt(() -> {
                editor[0] = new JEditorPane();
                editor[0].setEditorKit(new DefaultSyntaxKit(definition.newLexer()));
                editor[0].setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
                scroll[0] = new JScrollPane(editor[0]);
                frame[0] = new JFrame("Viewport rule lexer benchmark");
                frame[0].add(scroll[0]);
                frame[0].setSize(800, 600);
                frame[0].setVisible(true);
            });
            double[] loads = new double[3];
            double[] loadComplete = new double[3];
            for (int i = -1; i < loads.length; i++) {
                CountDownLatch done = new CountDownLatch(1);
                completed.set(done);
                long started = System.nanoTime();
                double elapsed = measure(() -> {
                    if (doc[0] != null) doc[0].close();
                    doc[0] = new AsyncRuleDocument(definition, () -> {
                        editor[0].repaint();
                        if (doc[0].isHighlightingComplete()) completed.get().countDown();
                        CountDownLatch waiting = visible.get();
                        if (waiting != null && visibleOffset[0] >= 0
                                && doc[0].getAvailableTokenAt(visibleOffset[0]) != null) {
                            waiting.countDown();
                        }
                    });
                    doc[0].insertString(0, text, null);
                    editor[0].setDocument(doc[0]);
                    frame[0].validate();
                    paintVisible(scroll[0]);
                });
                assertTrue(done.await(60, TimeUnit.SECONDS), "background load timed out");
                if (i >= 0) {
                    loads[i] = elapsed;
                    loadComplete[i] = (System.nanoTime() - started) / 1_000_000.0;
                }
            }
            double[] inserts = new double[5];
            double[] removes = new double[5];
            double[] insertComplete = new double[5];
            double[] removeComplete = new double[5];
            for (int i = -1; i < inserts.length; i++) {
                CountDownLatch inserted = new CountDownLatch(1);
                completed.set(inserted);
                long insertStarted = System.nanoTime();
                double insert = measure(() -> {
                    doc[0].insertString(0, "/*", null);
                    paintVisible(scroll[0]);
                });
                assertTrue(inserted.await(60, TimeUnit.SECONDS), "background insert timed out");
                double insertFinished = (System.nanoTime() - insertStarted) / 1_000_000.0;
                CountDownLatch removed = new CountDownLatch(1);
                completed.set(removed);
                long removeStarted = System.nanoTime();
                double remove = measure(() -> {
                    doc[0].remove(0, 2);
                    paintVisible(scroll[0]);
                });
                assertTrue(removed.await(60, TimeUnit.SECONDS), "background removal timed out");
                double removeFinished = (System.nanoTime() - removeStarted) / 1_000_000.0;
                if (i >= 0) {
                    inserts[i] = insert;
                    removes[i] = remove;
                    insertComplete[i] = insertFinished;
                    removeComplete[i] = removeFinished;
                }
            }
            int[] middle = new int[1];
            onEdt(() -> {
                middle[0] = doc[0].getDefaultRootElement().getElement(25000).getStartOffset();
                editor[0].setCaretPosition(middle[0]);
                editor[0].scrollRectToVisible(editor[0].modelToView2D(middle[0]).getBounds());
            });
            double[] middleEdits = new double[5];
            for (int i = -1; i < middleEdits.length; i++) {
                CountDownLatch inserted = new CountDownLatch(1);
                completed.set(inserted);
                double elapsed = measure(() -> {
                    doc[0].insertString(middle[0], "x", null);
                    paintVisible(scroll[0]);
                });
                assertTrue(inserted.await(60, TimeUnit.SECONDS), "background middle edit timed out");
                CountDownLatch removed = new CountDownLatch(1);
                completed.set(removed);
                onEdt(() -> doc[0].remove(middle[0], 1));
                assertTrue(removed.await(60, TimeUnit.SECONDS), "background middle removal timed out");
                if (i >= 0) middleEdits[i] = elapsed;
            }
            onEdt(() -> assertFullMatches(definition::newLexer, doc[0]));
            CountDownLatch farVisible = new CountDownLatch(1);
            CountDownLatch farComplete = new CountDownLatch(1);
            visible.set(farVisible);
            completed.set(farComplete);
            long jumpStarted = System.nanoTime();
            double jump = measure(() -> {
                doc[0].close();
                doc[0] = new AsyncRuleDocument(definition, () -> {
                    editor[0].repaint();
                    if (doc[0].isHighlightingComplete()) completed.get().countDown();
                    if (visibleOffset[0] >= 0 && doc[0].getAvailableTokenAt(visibleOffset[0]) != null) {
                        visible.get().countDown();
                    }
                });
                doc[0].insertString(0, text, null);
                editor[0].setDocument(doc[0]);
                frame[0].validate();
                visibleOffset[0] = doc[0].getDefaultRootElement().getElement(40000).getStartOffset() + 4;
                editor[0].setCaretPosition(visibleOffset[0]);
                Rectangle target = editor[0].modelToView2D(visibleOffset[0]).getBounds();
                scroll[0].getViewport().setViewPosition(new Point(0, target.y));
                assertTrue(editor[0].getVisibleRect().intersects(target), "The distant line must be visible");
                paintVisible(scroll[0]);
            });
            assertTrue(farVisible.await(60, TimeUnit.SECONDS), "background viewport highlighting timed out");
            double jumpVisible = (System.nanoTime() - jumpStarted) / 1_000_000.0;
            assertTrue(farComplete.await(60, TimeUnit.SECONDS), "background completion timed out");
            double jumpComplete = (System.nanoTime() - jumpStarted) / 1_000_000.0;
            onEdt(() -> assertFullMatches(definition::newLexer, doc[0]));
            System.out.printf(Locale.ROOT,
                    "%nAsync RuleLexer document, 50,000 lines: EDT median/max ms; 1 warmup, 3 loads, 5 edits.%n");
            System.out.printf(Locale.ROOT, "load %s  open %s  remove %s%n",
                    summary(loads), summary(inserts), summary(removes));
            System.out.printf(Locale.ROOT, "complete: load %s  open %s  remove %s%n",
                    summary(loadComplete), summary(insertComplete), summary(removeComplete));
            System.out.printf(Locale.ROOT, "middle edit (scrolled): %s%n", summary(middleEdits));
            System.out.printf(Locale.ROOT, "fresh load + jump to line 40,000: EDT %.1f ms; "
                    + "viewport %.1f ms; full %.1f ms (one sample)%n", jump, jumpVisible, jumpComplete);
            System.out.println("EDT includes visible repaint; completion is wall time until all tokens are published.");
            System.out.println("Both exclude disk I/O and final presentation.");
        } finally {
            if (doc[0] != null) onEdt(doc[0]::close);
            if (frame[0] != null) onEdt(() -> frame[0].dispose());
        }
    }

    @Test
    public void measureRuleEditor() throws Exception {
        assertFalse(GraphicsEnvironment.isHeadless(), "The benchmark requires a graphical display");
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        System.out.printf(Locale.ROOT, "%nJava %s; max heap %d MiB; Swing look and feel: %s%n",
                System.getProperty("java.version"), Runtime.getRuntime().maxMemory() / (1024 * 1024),
                javax.swing.UIManager.getLookAndFeel().getName());
        System.out.println("EDT round trips with immediate visible repaint; no disk I/O or final presentation.");
        System.out.println("Median/max, ms; 1 warmup and 3 loads, 1 warmup and 5 edits.");
        System.out.println("Worst edit inserts/removes /* at start, changing the lexical state to EOF.");
        System.out.println("Grammars and token counts differ. Results depend on hardware and UI environment.");
        for (int lines : new int[] {1000, 10000, 50000}) {
            runRuleEditor("rules", lines, definition::newLexer);
            runRuleEditor("JFlex", lines, JavaLexer::new);
        }
    }

    private static void runRuleEditor(String label, int lines, Supplier<Lexer> lexer) throws Exception {
        String text = sampleText(lines);
        JFrame[] frame = new JFrame[1];
        JEditorPane[] editor = new JEditorPane[1];
        JScrollPane[] scroll = new JScrollPane[1];
        try {
            onEdt(() -> {
                editor[0] = new JEditorPane();
                editor[0].setEditorKit(new DefaultSyntaxKit(lexer.get()));
                editor[0].setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
                scroll[0] = new JScrollPane(editor[0]);
                frame[0] = new JFrame("Rule lexer benchmark");
                frame[0].add(scroll[0]);
                frame[0].setSize(800, 600);
                frame[0].setVisible(true);
            });
            double[] loads = new double[3];
            for (int i = -1; i < loads.length; i++) {
                double elapsed = measure(() -> {
                    Document document = editor[0].getEditorKit().createDefaultDocument();
                    document.insertString(0, text, null);
                    editor[0].setDocument(document);
                    frame[0].validate();
                    paintVisible(scroll[0]);
                });
                if (i >= 0) loads[i] = elapsed;
            }
            SyntaxDocument document = (SyntaxDocument) editor[0].getDocument();
            int tokenCount = document.tokens.size();
            double[] inserts = new double[5];
            double[] removes = new double[5];
            for (int i = -1; i < inserts.length; i++) {
                double insert = measure(() -> {
                    document.insertString(0, "/*", null);
                    paintVisible(scroll[0]);
                });
                if (i == -1) {
                    onEdt(() -> {
                        assertTrue(document.lastParseIncremental);
                        assertEquals(TokenType.COMMENT, document.getTokenAt(document.getLength() - 1).type());
                        assertFullMatches(lexer, document);
                    });
                }
                double remove = measure(() -> {
                    document.remove(0, 2);
                    paintVisible(scroll[0]);
                });
                if (i == -1) {
                    onEdt(() -> assertFullMatches(lexer, document));
                } else {
                    inserts[i] = insert;
                    removes[i] = remove;
                }
            }
            System.out.printf(Locale.ROOT, "%-5s %6d lines %7d tokens  load %15s  open %15s  remove %15s%n",
                    label, lines, tokenCount, summary(loads), summary(inserts), summary(removes));
        } finally {
            if (frame[0] != null) onEdt(() -> frame[0].dispose());
        }
    }

    private static void assertFullMatches(Supplier<Lexer> lexer, SyntaxDocument document) throws Exception {
        Segment text = new Segment();
        document.getText(0, document.getLength(), text);
        List<Token> expected = new ArrayList<>();
        lexer.get().parse(text, 0, expected);
        assertEquals(expected.size(), document.tokens.size());
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i), document.tokens.get(i));
            assertEquals(expected.get(i).pairValue(), document.tokens.get(i).pairValue());
            assertEquals(expected.get(i).symbolFlags(), document.tokens.get(i).symbolFlags());
        }
    }

    @Test
    public void measureLargeDocuments() throws Exception {
        assertFalse(GraphicsEnvironment.isHeadless(), "The benchmark requires a graphical display");
        System.out.printf(Locale.ROOT, "%nJava %s; max heap %d MiB; Swing look and feel: %s%n",
                System.getProperty("java.version"), Runtime.getRuntime().maxMemory() / (1024 * 1024),
                javax.swing.UIManager.getLookAndFeel().getName());
        System.out.println("Times are milliseconds: median/max of EDT round trips.");
        System.out.println("Load and edit include immediate visible repaint.");
        System.out.println("Generated Java-like lines; loading excludes disk I/O. Edits insert one character.");
        System.out.println("Lex-only scans the document and creates tokens without updating the editor or repainting.");
        System.out.println("no-token-mark and both prototypes disable occurrence highlighting.");
        System.out.println("The prototypes initially scan 100 lines and cover the viewport plus one screen.");
        System.out.println("incremental-poc checks the entire text for unsupported constructs on each edit.");
        System.out.println("Warm-up: 1,000 lines; 3 loads and 7 edits at each position per measurement.");
        System.out.printf("%-14s %7s %10s %9s %15s %15s %15s %15s %15s%n",
                "mode", "lines", "chars", "tokens", "load", "edit-start", "edit-middle", "edit-end", "lex-only");

        run("plain", 1000, false);
        run("java", 1000, false);
        run("no-token-mark", 1000, false);
        run("viewport-poc", 1000, false);
        run("incremental-poc", 1000, false);
        for (int lines : SIZES) {
            run("plain", lines, true);
            run("java", lines, true);
            if (lines == 10000 || lines == 50000 || lines == 100000) {
                run("no-token-mark", lines, true);
                run("viewport-poc", lines, true);
                run("incremental-poc", lines, true);
            }
        }
    }

    private static void run(String mode, int lines, boolean report) throws Exception {
        String text = sampleText(lines);
        JFrame[] frame = new JFrame[1];
        JEditorPane[] editor = new JEditorPane[1];
        JScrollPane[] scroll = new JScrollPane[1];
        ViewportLexerPrototype prototype = mode.equals("viewport-poc") ? new ViewportLexerPrototype() : null;
        IncrementalLexerPrototype incremental = mode.equals("incremental-poc") ? new IncrementalLexerPrototype() : null;
        if (prototype != null) {
            prototype.setLimit(firstLinesEnd(text, 100));
        }
        if (incremental != null) {
            incremental.setLimit(firstLinesEnd(text, 100));
        }
        try {
            onEdt(() -> {
                DefaultSyntaxKit.initKit();
                editor[0] = new JEditorPane();
                scroll[0] = new JScrollPane(editor[0]);
                if (!mode.equals("plain")) {
                    editor[0].setContentType("text/java");
                    if (mode.equals("no-token-mark") || prototype != null || incremental != null) {
                        DefaultSyntaxKit kit = (DefaultSyntaxKit) editor[0].getEditorKit();
                        assertFalse(kit.toggleComponent(editor[0], TokenMarker.class.getName()), "TokenMarker should be installed");
                    }
                } else {
                    editor[0].setEditorKit(new PlainKit());
                }
                editor[0].setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
                frame[0] = new JFrame("JSyntaxPane benchmark");
                frame[0].add(scroll[0]);
                frame[0].setSize(800, 600);
                frame[0].setVisible(true);
            });
            double[] loads = new double[LOAD_SAMPLES];
            for (int i = 0; i < loads.length; i++) {
                loads[i] = measure(() -> {
                    Document document = prototype != null ? new SyntaxDocument(prototype)
                            : incremental != null ? incremental.createDocument()
                            : editor[0].getEditorKit().createDefaultDocument();
                    document.insertString(0, text, null);
                    editor[0].setDocument(document);
                    frame[0].validate();
                    paintVisible(scroll[0]);
                });
            }
            int[] tokenCount = new int[1];
            onEdt(() -> {
                Document document = editor[0].getDocument();
                assertEquals(lines, document.getDefaultRootElement().getElementCount());
                assertEquals(!mode.equals("plain"), document instanceof SyntaxDocument);
                if (prototype != null || incremental != null) {
                    Segment segment = new Segment();
                    document.getText(0, document.getLength(), segment);
                    List<Token> full = new ArrayList<Token>(document.getLength() / 10);
                    new JavaLexer().parse(segment, 0, full);
                    tokenCount[0] = full.size();
                    List<Token> partial = ((SyntaxDocument) document).tokens;
                    for (int i = 0; i < partial.size(); i++) {
                        assertEquals(full.get(i), partial.get(i));
                        assertEquals(full.get(i).pairValue(), partial.get(i).pairValue());
                    }
                } else {
                    tokenCount[0] = document instanceof SyntaxDocument
                            ? ((SyntaxDocument) document).tokens.size() : -1;
                }
            });
            double[][] edits = new double[3][EDIT_SAMPLES];
            double[] viewportPreparation = new double[3];
            int[] lineIndexes = {0, lines / 2, lines - 1};
            for (int position = 0; position < lineIndexes.length; position++) {
                int line = lineIndexes[position];
                onEdt(() -> {
                    Element element = editor[0].getDocument().getDefaultRootElement().getElement(line);
                    editor[0].setCaretPosition(element.getStartOffset());
                    editor[0].scrollRectToVisible(editor[0].modelToView2D(element.getStartOffset()).getBounds());
                });
                if (prototype != null || incremental != null) {
                    viewportPreparation[position] = measure(() -> {
                        SyntaxDocument document = (SyntaxDocument) editor[0].getDocument();
                        int target = viewportLimit(editor[0]);
                        if (prototype != null) prototype.cover(document, target);
                        else incremental.cover(document, target);
                    });
                    onEdt(() -> {
                        SyntaxDocument document = (SyntaxDocument) editor[0].getDocument();
                        int start = document.getDefaultRootElement().getElement(line).getStartOffset();
                        Token token = document.getTokenAt(start + 4);
                        assertNotNull(token, "The sampled line must be tokenized");
                        assertEquals(TokenType.KEYWORD, token.type());
                    });
                }
                for (int sample = 0; sample < EDIT_SAMPLES; sample++) {
                    int[] offset = new int[1];
                    onEdt(() -> {
                        Element element = editor[0].getDocument().getDefaultRootElement().getElement(line);
                        offset[0] = element.getStartOffset();
                        editor[0].setCaretPosition(offset[0]);
                        editor[0].scrollRectToVisible(editor[0].modelToView2D(offset[0]).getBounds());
                    });
                    edits[position][sample] = measure(() -> {
                        editor[0].replaceSelection("x");
                        paintVisible(scroll[0]);
                    });
                    onEdt(() -> editor[0].getDocument().remove(offset[0], 1));
                }
                if (incremental != null) {
                    onEdt(() -> {
                        SyntaxDocument document = (SyntaxDocument) editor[0].getDocument();
                        int start = document.getDefaultRootElement().getElement(line).getStartOffset();
                        document.insertString(start, "x", null);
                        if (line > 1) assertTrue(incremental.lastRestart() > 0, "The prototype must use an incremental restart");
                        assertPrefixMatchesFullScan(document);
                        Token token = document.getTokenAt(start + 5);
                        assertNotNull(token, "The edited line must remain tokenized");
                        assertEquals(TokenType.KEYWORD, token.type());
                        document.remove(start, 1);
                        assertPrefixMatchesFullScan(document);
                    });
                }
            }
            double[] lexing = new double[EDIT_SAMPLES];
            if (!mode.equals("plain")) {
                JavaLexer fullLexer = new JavaLexer();
                for (int sample = 0; sample < lexing.length; sample++) {
                    lexing[sample] = measure(() -> {
                        SyntaxDocument document = (SyntaxDocument) editor[0].getDocument();
                        Segment segment = new Segment();
                        document.getText(0, document.getLength(), segment);
                        List<Token> tokens = new ArrayList<Token>(document.getLength() / 10);
                        fullLexer.parse(segment, 0, tokens);
                        assertEquals(tokenCount[0], tokens.size());
                    });
                }
            }
            if (report) {
                System.out.printf(Locale.ROOT, "%-14s %7d %10d %9s %15s %15s %15s %15s %15s%n",
                        mode, lines, text.length(), tokenCount[0] < 0 ? "-" : Integer.toString(tokenCount[0]),
                        summary(loads), summary(edits[0]), summary(edits[1]), summary(edits[2]),
                        !mode.equals("plain") ? summary(lexing) : "-");
                if (prototype != null || incremental != null) {
                    System.out.printf(Locale.ROOT, "  viewport preparation start/middle/end: %.1f/%.1f/%.1f ms%n",
                            viewportPreparation[0], viewportPreparation[1], viewportPreparation[2]);
                }
            }
        } finally {
            if (frame[0] != null) {
                onEdt(() -> frame[0].dispose());
            }
        }
    }

    private static void assertPrefixMatchesFullScan(SyntaxDocument document) throws Exception {
        Segment text = new Segment();
        document.getText(0, document.getLength(), text);
        List<Token> full = new ArrayList<Token>(document.getLength() / 10);
        new JavaLexer().parse(text, 0, full);
        assertTrue(document.tokens.size() <= full.size(), "The prototype returned more tokens than a full scan");
        for (int i = 0; i < document.tokens.size(); i++) {
            assertEquals(full.get(i), document.tokens.get(i));
            assertEquals(full.get(i).pairValue(), document.tokens.get(i).pairValue());
        }
    }

    private static String sampleText(int lines) {
        StringBuilder text = new StringBuilder(lines * 42);
        for (int i = 0; i < lines; i++) {
            if (i > 0) text.append('\n');
            text.append("    int value").append(i).append(" = count + 123; // sample");
        }
        return text.toString();
    }

    private static int firstLinesEnd(String text, int lines) {
        int offset = 0;
        for (int i = 0; i < lines; i++) {
            int newline = text.indexOf('\n', offset);
            if (newline < 0) return text.length();
            offset = newline + 1;
        }
        return offset;
    }

    private static int viewportLimit(JEditorPane editor) {
        Rectangle visible = editor.getVisibleRect();
        assertTrue(visible.width > 0 && visible.height > 0, "The prototype requires a visible viewport");
        int bottom = editor.viewToModel2D(new Point(visible.x, visible.y + Math.max(0, visible.height - 1)));
        assertTrue(bottom >= 0, "The visible viewport must map to the document");
        Element root = editor.getDocument().getDefaultRootElement();
        int line = root.getElementIndex(Math.max(bottom, editor.getCaretPosition()));
        int lineHeight = editor.getFontMetrics(editor.getFont()).getHeight();
        int bufferLines = (visible.height + lineHeight - 1) / lineHeight;
        Element end = root.getElement(Math.min(root.getElementCount() - 1, line + bufferLines));
        return Math.min(editor.getDocument().getLength(), end.getEndOffset());
    }

    private static String summary(double[] samples) {
        double[] sorted = samples.clone();
        Arrays.sort(sorted);
        int middle = sorted.length / 2;
        double median = sorted.length % 2 == 0 ? (sorted[middle - 1] + sorted[middle]) / 2 : sorted[middle];
        return String.format(Locale.ROOT, "%.1f/%.1f", median, sorted[sorted.length - 1]);
    }

    private static double measure(CheckedRunnable action) throws Exception {
        onEdt(() -> { });
        long start = System.nanoTime();
        onEdt(action);
        return (System.nanoTime() - start) / 1_000_000.0;
    }

    private static void paintVisible(JScrollPane scroll) {
        if (!scroll.isShowing() || scroll.getVisibleRect().isEmpty()) {
            throw new IllegalStateException("The benchmark window must remain visible");
        }
        scroll.paintImmediately(scroll.getVisibleRect());
    }

    private static void onEdt(CheckedRunnable action) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                action.run();
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    private interface CheckedRunnable {
        void run() throws Exception;
    }

    private static final class PlainKit extends DefaultEditorKit implements ViewFactory {
        @Override public ViewFactory getViewFactory() { return this; }
        @Override public View create(Element element) { return new PlainView(element); }
    }
}
