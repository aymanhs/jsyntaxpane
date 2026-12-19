package jsyntaxpane;

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.text.Segment;
import javax.swing.text.Highlighter;
import jsyntaxpane.components.Markers;
import jsyntaxpane.components.TokenMarker;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

public class ViewportRuleDocumentTest {
    @Test
    public void paintStaysPartialButQueriesReturnExactTokens() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        String text = "class Example {\n" + "  int value = 42;\n".repeat(300) + "}\n";
        onEdt(() -> {
            doc[0] = new AsyncRuleDocument(definition, () -> {}, () -> await(blocked, release));
            doc[0].insertString(0, text, null);
            assertFalse(doc[0].tokens.isEmpty());
            assertTrue(doc[0].tokens.getLast().end() < text.length() / 2);
            Iterator<Token> visible = doc[0].getPaintTokens(0, 20);
            assertTrue(visible.hasNext());
            assertFalse(doc[0].getPaintTokens(text.length() - 3, text.length()).hasNext());
            assertTrue(doc[0].tokens.getLast().end() < text.length() / 2);
        });
        assertTrue(blocked.await(5, TimeUnit.SECONDS));
        onEdt(() -> {
            Token last = doc[0].getTokenAt(text.length() - 2);
            assertEquals(TokenType.OPERATOR, last.type());
            assertEquals(-3, last.pairValue());
            assertFull(definition, doc[0]);
            doc[0].close();
        });
        release.countDown();
    }

    @Test
    public void backgroundResultsAreDiscardedAfterEdits() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch repainted = new CountDownLatch(1);
        AtomicInteger runs = new AtomicInteger();
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        String text = "int value = 42;\n".repeat(300);
        onEdt(() -> {
            doc[0] = new AsyncRuleDocument(definition, repainted::countDown, () -> {
                if (runs.incrementAndGet() == 1) await(firstStarted, release);
            });
            doc[0].insertString(0, text, null);
        });
        assertTrue(firstStarted.await(5, TimeUnit.SECONDS));
        onEdt(() -> doc[0].insertString(0, "/*", null));
        release.countDown();
        assertTrue(repainted.await(10, TimeUnit.SECONDS));
        onEdt(() -> {
            assertEquals(TokenType.COMMENT, doc[0].getTokenAt(doc[0].getLength() - 2).type());
            assertFull(definition, doc[0]);
            doc[0].close();
        });
    }

    @Test
    public void pairLookupCompletesTheUnscannedSuffix() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        String text = "{\n" + "int value;\n".repeat(300) + "}\n";
        onEdt(() -> {
            doc[0] = new AsyncRuleDocument(definition, () -> {}, () -> await(blocked, release));
            doc[0].insertString(0, text, null);
        });
        assertTrue(blocked.await(5, TimeUnit.SECONDS));
        onEdt(() -> {
            Token pair = doc[0].getPairFor(doc[0].getTokenAt(0));
            assertNotNull(pair);
            assertEquals(text.length() - 2, pair.start());
            doc[0].close();
        });
        release.countDown();
    }

    @Test
    public void scrollingShowsPendingTextThenRepaintsCompletedTokens() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch painted = new CountDownLatch(1);
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        String text = "int value;\n".repeat(300);
        onEdt(() -> {
            doc[0] = new AsyncRuleDocument(definition, painted::countDown, () -> await(blocked, release));
            doc[0].insertString(0, text, null);
            assertFalse(doc[0].getPaintTokens(text.length() - 8, text.length()).hasNext());
        });
        assertTrue(blocked.await(5, TimeUnit.SECONDS));
        release.countDown();
        assertTrue(painted.await(10, TimeUnit.SECONDS));
        onEdt(() -> {
            assertTrue(doc[0].getPaintTokens(text.length() - 8, text.length()).hasNext());
            assertFull(definition, doc[0]);
            doc[0].close();
        });
    }

    @Test
    public void undoAndRedoDoNotPublishOutdatedTokens() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        onEdt(() -> {
            doc[0] = new AsyncRuleDocument(definition, () -> {}, () -> await(blocked, release));
            doc[0].insertString(0, "int value;\n".repeat(300), null);
            doc[0].clearUndos();
            doc[0].insertString(0, "/*", null);
            doc[0].doUndo();
            assertEquals(TokenType.KEYWORD, doc[0].getTokenAt(doc[0].getLength() - 10).type());
            assertFull(definition, doc[0]);
            doc[0].doRedo();
            assertEquals(TokenType.COMMENT, doc[0].getTokenAt(doc[0].getLength() - 10).type());
            assertFull(definition, doc[0]);
            doc[0].close();
        });
        release.countDown();
    }

    @Test
    public void editsReuseEarlierCheckpointsAndStayExact() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        CountDownLatch repainted = new CountDownLatch(1);
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        String text = "int value = 42;\r\n".repeat(400);
        onEdt(() -> {
            doc[0] = new AsyncRuleDocument(definition, repainted::countDown);
            doc[0].insertString(0, text, null);
        });
        assertTrue(repainted.await(10, TimeUnit.SECONDS));
        onEdt(() -> {
            int position = text.indexOf("int", text.length() / 2);
            doc[0].insertString(position, "/*", null);
            assertTrue(doc[0].lastLexedFrom > position / 2);
            doc[0].getTokens(0, doc[0].getLength());
            assertFull(definition, doc[0]);
            doc[0].remove(position, 2);
            assertTrue(doc[0].lastLexedFrom > position / 2);
            doc[0].getTokens(0, doc[0].getLength());
            assertFull(definition, doc[0]);
            doc[0].close();
        });
    }

    @Test
    public void nearbyPairAndNextTokenDoNotForceCompletion() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        String text = "{}\n" + "int value;\n".repeat(300);
        onEdt(() -> {
            doc[0] = new AsyncRuleDocument(definition, () -> {}, () -> await(blocked, release));
            doc[0].insertString(0, text, null);
        });
        assertTrue(blocked.await(5, TimeUnit.SECONDS));
        onEdt(() -> {
            Token open = doc[0].getTokenAt(0);
            Token close = doc[0].getPairFor(open);
            assertNotNull(close);
            assertEquals(1, close.start());
            assertEquals(close, doc[0].getNextToken(open));
            assertEquals(open, doc[0].getPairFor(close));
            assertTrue(doc[0].tokens.getLast().end() < text.length() / 2);
            doc[0].close();
        });
        release.countDown();
    }

    @Test
    public void rejectsOffEdtEditsBeforeChangingTextAndWorksAfterClose() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        onEdt(() -> {
            doc[0] = new AsyncRuleDocument(definition, () -> {});
            doc[0].insertString(0, "int value;\n", null);
        });
        assertThrows(IllegalStateException.class, () -> doc[0].insertString(0, "x", null));
        assertThrows(IllegalStateException.class, () -> doc[0].remove(0, 1));
        assertThrows(IllegalStateException.class, () -> doc[0].replace(0, 1, "x", null));
        assertThrows(IllegalStateException.class, doc[0]::doUndo);
        onEdt(() -> {
            assertEquals("int value;\n", doc[0].getText(0, doc[0].getLength()));
            doc[0].close();
            doc[0].insertString(0, "/*", null);
            assertFull(definition, doc[0]);
        });
    }

    @Test
    public void repeatedStateChangingEditsMatchFullLexing() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        String[] insertions = {"/*", "*/", "\"", "\n", "\r", "{}", "x"};
        Random random = new Random(91827);
        onEdt(() -> {
            AsyncRuleDocument doc = new AsyncRuleDocument(definition, () -> {});
            try {
                doc.insertString(0, "int value = 42;\r\n".repeat(250), null);
                for (int i = 0; i < 50; i++) {
                    int position = random.nextInt(doc.getLength() + 1);
                    if (random.nextBoolean() || position == doc.getLength()) {
                        doc.insertString(position, insertions[random.nextInt(insertions.length)], null);
                    } else {
                        doc.remove(position, Math.min(1 + random.nextInt(3), doc.getLength() - position));
                    }
                    doc.getTokens(0, doc.getLength());
                    assertFull(definition, doc);
                }
            } finally {
                doc.close();
            }
        });
    }

    @Test
    public void editorScrollingCaretAndUndoKeepQueriesExact() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        onEdt(() -> {
            JFrame frame = new JFrame();
            JEditorPane editor = new JEditorPane();
            editor.setEditorKit(new DefaultSyntaxKit(definition.newLexer()));
            AsyncRuleDocument doc = new AsyncRuleDocument(definition, editor::repaint);
            try {
                editor.setDocument(doc);
                frame.add(new JScrollPane(editor));
                frame.setSize(400, 300);
                frame.setVisible(true);
                String text = "{\n" + "int value = 42;\n".repeat(300) + "}\n";
                doc.insertString(0, text, null);
                doc.clearUndos();
                editor.setCaretPosition(text.length() - 2);
                editor.scrollRectToVisible(editor.modelToView2D(text.length() - 2).getBounds());
                assertEquals(0, doc.getPairFor(doc.getTokenAt(text.length() - 2)).start());
                doc.insertString(text.length() - 2, "/*", null);
                doc.doUndo();
                doc.getTokens(0, doc.getLength());
                assertFull(definition, doc);
                doc.doRedo();
                doc.getTokens(0, doc.getLength());
                assertFull(definition, doc);
            } finally {
                doc.close();
                frame.dispose();
            }
        });
    }

    @Test
    public void backgroundPublishesIntermediatePrefixes() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        CountDownLatch completed = new CountDownLatch(1);
        AtomicBoolean sawPartialProgress = new AtomicBoolean();
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        onEdt(() -> {
            doc[0] = new AsyncRuleDocument(definition, () -> {});
            doc[0].addPropertyChangeListener(AsyncRuleDocument.HIGHLIGHT_PROGRESS, event -> {
                if (doc[0].isHighlightingComplete()) completed.countDown();
                else if ((Integer) event.getNewValue() > 2000) sawPartialProgress.set(true);
            });
            doc[0].insertString(0, "int value = 42;\n".repeat(5000), null);
        });
        assertTrue(completed.await(15, TimeUnit.SECONDS));
        onEdt(() -> {
            assertTrue(sawPartialProgress.get(), "Expected an intermediate highlighted prefix");
            assertFull(definition, doc[0]);
            doc[0].close();
        });
    }

    @Test
    public void longFirstLineIsDeferredWithoutBlockingTheInitialScan() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        CountDownLatch completed = new CountDownLatch(1);
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        onEdt(() -> {
            doc[0] = new AsyncRuleDocument(definition, () -> {});
            doc[0].addPropertyChangeListener(AsyncRuleDocument.HIGHLIGHT_PROGRESS, event -> {
                if (doc[0].isHighlightingComplete()) completed.countDown();
            });
            doc[0].insertString(0, "x".repeat(200_000), null);
            assertFalse(doc[0].isHighlightingComplete());
            assertNull(doc[0].getAvailableTokenAt(0));
        });
        assertTrue(completed.await(15, TimeUnit.SECONDS));
        onEdt(() -> {
            assertFull(definition, doc[0]);
            doc[0].close();
        });
    }

    @Test
    public void backgroundFailureIsReportedAndClearedOnEdit() throws Exception {
        RuleLexer.Builder builder = RuleLexer.builder("CODE");
        RuleLexer.StateBuilder state = builder.state("CODE");
        state.regex("(?=boom)", TokenType.IDENTIFIER);
        state.otherwise(TokenType.DEFAULT);
        RuleLexer.Definition definition = builder.build();
        CountDownLatch failed = new CountDownLatch(1);
        CountDownLatch completed = new CountDownLatch(1);
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        Logger logger = Logger.getLogger(AsyncRuleDocument.class.getName());
        List<LogRecord> records = Collections.synchronizedList(new ArrayList<>());
        Handler handler = new Handler() {
            @Override public void publish(LogRecord record) { records.add(record); }
            @Override public void flush() { }
            @Override public void close() { }
        };
        boolean useParentHandlers = logger.getUseParentHandlers();
        logger.setUseParentHandlers(false);
        logger.addHandler(handler);
        try {
            onEdt(() -> {
                doc[0] = new AsyncRuleDocument(definition, () -> {});
                doc[0].addPropertyChangeListener(AsyncRuleDocument.HIGHLIGHT_FAILURE, event -> {
                    if (event.getNewValue() != null) failed.countDown();
                });
                doc[0].addPropertyChangeListener(AsyncRuleDocument.HIGHLIGHT_PROGRESS, event -> {
                    if (doc[0].isHighlightingComplete()) completed.countDown();
                });
                doc[0].insertString(0, "safe\n".repeat(200) + "boom\n", null);
            });
            assertTrue(failed.await(10, TimeUnit.SECONDS));
            onEdt(() -> {
                Throwable failure = doc[0].getHighlightingFailure();
                assertInstanceOf(IllegalArgumentException.class, failure);
                assertEquals(1, records.size());
                assertEquals(Level.SEVERE, records.get(0).getLevel());
                assertEquals("Background lexing failed", records.get(0).getMessage());
                assertSame(failure, records.get(0).getThrown());
                assertFalse(doc[0].isHighlightingComplete());
                doc[0].remove(doc[0].getLength() - 5, 4);
                assertNull(doc[0].getHighlightingFailure());
                if (doc[0].isHighlightingComplete()) completed.countDown();
            });
            assertTrue(completed.await(10, TimeUnit.SECONDS));
            onEdt(() -> {
                assertFull(definition, doc[0]);
                assertEquals(1, records.size());
            });
        } finally {
            try {
                onEdt(() -> {
                    if (doc[0] != null) doc[0].close();
                });
            } finally {
                logger.removeHandler(handler);
                logger.setUseParentHandlers(useParentHandlers);
            }
        }
    }

    @Test
    public void automaticPairMarkerDoesNotForcePendingSuffix() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch completed = new CountDownLatch(1);
        JFrame[] frame = new JFrame[1];
        JEditorPane[] editor = new JEditorPane[1];
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        String text = "{\n" + "int value;\n".repeat(500) + "}\n";
        try {
            onEdt(() -> {
                editor[0] = new JEditorPane();
                editor[0].setEditorKit(new DefaultSyntaxKit(definition.newLexer()));
                doc[0] = new AsyncRuleDocument(definition, editor[0]::repaint, () -> await(blocked, release));
                doc[0].addPropertyChangeListener(AsyncRuleDocument.HIGHLIGHT_PROGRESS, event -> {
                    if (doc[0].isHighlightingComplete()) completed.countDown();
                });
                editor[0].setDocument(doc[0]);
                frame[0] = new JFrame();
                frame[0].add(new JScrollPane(editor[0]));
                frame[0].setSize(400, 300);
                frame[0].setVisible(true);
                doc[0].insertString(0, text, null);
                editor[0].setCaretPosition(1);
                assertFalse(doc[0].isHighlightingComplete());
                assertTrue(isMarked(editor[0], 0));
                assertFalse(isMarked(editor[0], text.length() - 2));
            });
            assertTrue(blocked.await(5, TimeUnit.SECONDS));
            release.countDown();
            assertTrue(completed.await(10, TimeUnit.SECONDS));
            onEdt(() -> assertTrue(isMarked(editor[0], text.length() - 2)));
        } finally {
            release.countDown();
            onEdt(() -> {
                if (doc[0] != null) doc[0].close();
                if (frame[0] != null) frame[0].dispose();
            });
        }
    }

    @Test
    public void occurrenceMarkerDoesNotForceAnUnscannedViewport() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch completed = new CountDownLatch(1);
        JFrame[] frame = new JFrame[1];
        JEditorPane[] editor = new JEditorPane[1];
        JScrollPane[] scroll = new JScrollPane[1];
        AsyncRuleDocument[] doc = new AsyncRuleDocument[1];
        String text = "value\n".repeat(500);
        int far = "value\n".length() * 400;
        try {
            onEdt(() -> {
                editor[0] = new JEditorPane();
                editor[0].setEditorKit(new DefaultSyntaxKit(definition.newLexer()));
                ((DefaultSyntaxKit) editor[0].getEditorKit())
                        .installComponent(editor[0], TokenMarker.class.getName());
                doc[0] = new AsyncRuleDocument(definition, editor[0]::repaint, () -> await(blocked, release));
                doc[0].addPropertyChangeListener(AsyncRuleDocument.HIGHLIGHT_PROGRESS, event -> {
                    if (doc[0].isHighlightingComplete()) completed.countDown();
                });
                editor[0].setDocument(doc[0]);
                frame[0] = new JFrame();
                scroll[0] = new JScrollPane(editor[0]);
                frame[0].add(scroll[0]);
                frame[0].setSize(400, 300);
                frame[0].setVisible(true);
                doc[0].insertString(0, text, null);
                editor[0].setCaretPosition(0);
            });
            assertTrue(blocked.await(5, TimeUnit.SECONDS));
            onEdt(() -> {
                frame[0].validate();
                scroll[0].getViewport().setViewPosition(new Point(0, (int) editor[0].modelToView2D(far).getY()));
            });
            onEdt(() -> {
                assertFalse(doc[0].isHighlightingComplete());
                assertFalse(isMarked(editor[0], far));
            });
            release.countDown();
            assertTrue(completed.await(10, TimeUnit.SECONDS));
            onEdt(() -> assertTrue(isMarked(editor[0], far),
                    "visible=" + editor[0].getVisibleRect() + ", far=" + editor[0].modelToView2D(far)
                    + ", caret=" + editor[0].getCaretPosition()
                    + ", highlights=" + editor[0].getHighlighter().getHighlights().length));
        } finally {
            release.countDown();
            onEdt(() -> {
                if (doc[0] != null) doc[0].close();
                if (frame[0] != null) frame[0].dispose();
            });
        }
    }

    @Test
    public void rapidEditsAcrossMultipleDocumentsDiscardStaleWork() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        AsyncRuleDocument[] docs = new AsyncRuleDocument[4];
        onEdt(() -> {
            for (int i = 0; i < docs.length; i++) {
                docs[i] = new AsyncRuleDocument(definition, () -> {});
                docs[i].insertString(0, "int value = 42;\n".repeat(2000), null);
            }
            for (int i = 0; i < 80; i++) {
                AsyncRuleDocument doc = docs[i % docs.length];
                doc.insertString(0, "/*", null);
                doc.remove(0, 2);
            }
            for (AsyncRuleDocument doc : docs) {
                doc.getTokens(0, doc.getLength());
                assertFull(definition, doc);
            }
        });
        onEdt(() -> {
            for (AsyncRuleDocument doc : docs) {
                assertFull(definition, doc);
                doc.close();
            }
        });
    }

    private static boolean isMarked(JEditorPane editor, int position) {
        for (Highlighter.Highlight highlight : editor.getHighlighter().getHighlights()) {
            if (highlight.getPainter() instanceof Markers.SimpleMarker
                    && highlight.getStartOffset() <= position && position < highlight.getEndOffset()) {
                return true;
            }
        }
        return false;
    }

    private static void assertFull(RuleLexer.Definition definition, SyntaxDocument doc) throws Exception {
        String text = doc.getText(0, doc.getLength());
        List<Token> expected = new ArrayList<>();
        definition.newLexer().parse(new Segment(text.toCharArray(), 0, text.length()), 0, expected);
        assertEquals(expected.size(), doc.tokens.size());
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i), doc.tokens.get(i));
            assertEquals(expected.get(i).pairValue(), doc.tokens.get(i).pairValue());
            assertEquals(expected.get(i).symbolFlags(), doc.tokens.get(i).symbolFlags());
        }
    }

    private static void await(CountDownLatch entered, CountDownLatch release) {
        entered.countDown();
        try {
            release.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static void onEdt(Checked action) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                action.run();
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }

    private interface Checked {
        void run() throws Exception;
    }
}
