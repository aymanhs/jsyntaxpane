package jsyntaxpane;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.util.Iterator;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.Highlighter;
import jsyntaxpane.components.Markers;
import jsyntaxpane.components.TokenMarker;
import jsyntaxpane.lexers.RuleLexer;
import jsyntaxpane.util.Configuration;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class TokenMarkerTest {
    @Test
    public void occurrencesFollowViewportAndComponentLifecycle() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        JFrame[] frame = new JFrame[1];
        JEditorPane[] editor = new JEditorPane[1];
        JScrollPane[] scroll = new JScrollPane[1];
        String line = "needle " + "x".repeat(100) + " needle " + "z".repeat(70) + "\n";
        String text = line.repeat(250);
        int lineStart = line.length() * 100;
        int rightOccurrence = lineStart + line.lastIndexOf("needle");
        int[] newlyVisible = new int[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                DefaultSyntaxKit.initKit();
                editor[0] = new JEditorPane();
                scroll[0] = new JScrollPane(editor[0]);
                editor[0].setContentType("text/java");
                editor[0].setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
                editor[0].setText(text);
                frame[0] = new JFrame();
                frame[0].add(scroll[0]);
                frame[0].setSize(320, 160);
                frame[0].setVisible(true);
                editor[0].setCaretPosition(0);
            });
            flushEdt();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(isMarked(editor[0], 0));
                assertFalse(isMarked(editor[0], lineStart));
                assertFalse(isMarked(editor[0], line.lastIndexOf("needle")));
                moveViewport(scroll[0], editor[0], lineStart, 0);
            });
            flushEdt();
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(0, editor[0].getCaretPosition());
                assertFalse(isMarked(editor[0], 0));
                assertTrue(isMarked(editor[0], lineStart));
                assertFalse(isMarked(editor[0], rightOccurrence));
                moveViewport(scroll[0], editor[0], rightOccurrence, -20);
            });
            flushEdt();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(scroll[0].getViewport().getViewPosition().x > 0);
                assertFalse(isMarked(editor[0], lineStart));
                assertTrue(isMarked(editor[0], rightOccurrence));
                moveViewport(scroll[0], editor[0], rightOccurrence, 20);
            });
            flushEdt();
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(isMarked(editor[0], rightOccurrence));
                assertTrue(isMarked(editor[0], rightOccurrence + 3));
                DefaultSyntaxKit kit = (DefaultSyntaxKit) editor[0].getEditorKit();
                assertFalse(kit.toggleComponent(editor[0], TokenMarker.class.getName()));
                assertEquals(0, markerCount(editor[0]));
                scroll[0].getViewport().setViewPosition(new Point(0, 0));
            });
            flushEdt();
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(0, markerCount(editor[0]));
                DefaultSyntaxKit kit = (DefaultSyntaxKit) editor[0].getEditorKit();
                assertTrue(kit.toggleComponent(editor[0], TokenMarker.class.getName()));
            });
            flushEdt();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(isMarked(editor[0], 0));
                Rectangle visible = editor[0].getVisibleRect();
                int lastVisible = editor[0].viewToModel2D(new Point(visible.x, visible.y + visible.height - 1));
                Element lines = editor[0].getDocument().getDefaultRootElement();
                int nextLine = lines.getElementIndex(lastVisible) + 1;
                assertTrue(nextLine < lines.getElementCount());
                newlyVisible[0] = lines.getElement(nextLine).getStartOffset();
                assertFalse(isMarked(editor[0], newlyVisible[0]));
                frame[0].setSize(320, 360);
                frame[0].validate();
            });
            // the frame resize reaches the viewport through asynchronous component events
            awaitOnEdt(() -> isMarked(editor[0], newlyVisible[0]),
                    "The enlarged viewport must mark the newly visible occurrence");
            SwingUtilities.invokeAndWait(() -> {
                JScrollPane replacement = new JScrollPane(editor[0]);
                frame[0].getContentPane().removeAll();
                frame[0].add(replacement);
                frame[0].validate();
                scroll[0] = replacement;
                moveViewport(scroll[0], editor[0], lineStart, 0);
            });
            flushEdt();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(isMarked(editor[0], lineStart));
                assertFalse(isMarked(editor[0], 0));
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (frame[0] != null) frame[0].dispose();
            });
        }
    }

    @Test
    public void editsAndDocumentReplacementRefreshVisibleOccurrences() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        JFrame[] frame = new JFrame[1];
        JEditorPane[] editor = new JEditorPane[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                DefaultSyntaxKit.initKit();
                editor[0] = new JEditorPane();
                editor[0].setContentType("text/java");
                JScrollPane scroll = new JScrollPane(editor[0]);
                editor[0].setText("word word\nword");
                frame[0] = new JFrame();
                frame[0].add(scroll);
                frame[0].setSize(300, 180);
                frame[0].setVisible(true);
                editor[0].setCaretPosition(0);
            });
            flushEdt();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(isMarked(editor[0], 10));
                try {
                    editor[0].getDocument().insertString(9, "s", null);
                } catch (BadLocationException ex) {
                    throw new AssertionError(ex);
                }
            });
            flushEdt();
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(isMarked(editor[0], 5));
                SyntaxDocument replacement = new SyntaxDocument(RuleLexer.bundled("java").newLexer());
                try {
                    replacement.insertString(0, "fresh fresh", null);
                } catch (BadLocationException ex) {
                    throw new AssertionError(ex);
                }
                editor[0].setDocument(replacement);
                editor[0].setCaretPosition(0);
            });
            flushEdt();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(isMarked(editor[0], 0));
                assertTrue(isMarked(editor[0], 6), "Second occurrence missing; visible=" + editor[0].getVisibleRect()
                        + ", size=" + editor[0].getSize() + ", highlights=" + describeHighlights(editor[0]));
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (frame[0] != null) frame[0].dispose();
            });
        }
    }

    @Test
    public void tokenQueriesStayWithinVisibleRows() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        JFrame[] frame = new JFrame[1];
        TokenMarker[] marker = new TokenMarker[1];
        CountingDocument[] doc = new CountingDocument[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                DefaultSyntaxKit.initKit();
                JEditorPane editor = new JEditorPane();
                JScrollPane scroll = new JScrollPane(editor);
                editor.setContentType("text/java");
                DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
                assertFalse(kit.toggleComponent(editor, TokenMarker.class.getName()));
                doc[0] = new CountingDocument();
                try {
                    doc[0].insertString(0, ("needle " + "a".repeat(200) + "\n").repeat(2000), null);
                } catch (BadLocationException ex) {
                    throw new AssertionError(ex);
                }
                editor.setDocument(doc[0]);
                marker[0] = new TokenMarker();
                marker[0].config(new Configuration(TokenMarker.class));
                marker[0].install(editor);
                frame[0] = new JFrame();
                frame[0].add(scroll);
                frame[0].setSize(320, 160);
                frame[0].setVisible(true);
                editor.setCaretPosition(0);
                doc[0].queries = 0;
                doc[0].maxRange = 0;
                marker[0].markTokenAt(0);
                assertTrue(doc[0].queries > 0);
                assertTrue(doc[0].maxRange < 200, "A query must not scan the document");
                assertTrue(doc[0].queries < 30, "Queries should be bounded by visible rows");
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (marker[0] != null && frame[0] != null) {
                    marker[0].deinstall((JEditorPane) ((JScrollPane) frame[0].getContentPane().getComponent(0))
                            .getViewport().getView());
                }
                if (frame[0] != null) frame[0].dispose();
            });
        }
    }

    private static void moveViewport(JScrollPane scroll, JEditorPane editor, int offset, int xOffset) {
        try {
            Rectangle2D location = editor.modelToView2D(offset);
            assertNotNull(location);
            JViewport viewport = scroll.getViewport();
            viewport.setViewPosition(new Point(Math.max(0, (int) location.getX() + xOffset),
                    (int) location.getY()));
        } catch (BadLocationException ex) {
            throw new AssertionError(ex);
        }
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

    private static int markerCount(JEditorPane editor) {
        int count = 0;
        for (Highlighter.Highlight highlight : editor.getHighlighter().getHighlights()) {
            if (highlight.getPainter() instanceof Markers.SimpleMarker) count++;
        }
        return count;
    }

    private static String describeHighlights(JEditorPane editor) {
        StringBuilder result = new StringBuilder();
        for (Highlighter.Highlight highlight : editor.getHighlighter().getHighlights()) {
            result.append(highlight.getStartOffset()).append('-').append(highlight.getEndOffset()).append(' ');
        }
        return result.toString();
    }

    /** Polls a condition on the EDT, since viewport updates are delivered asynchronously. */
    private static void awaitOnEdt(java.util.function.BooleanSupplier condition, String message) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        boolean[] met = new boolean[1];
        while (true) {
            SwingUtilities.invokeAndWait(() -> met[0] = condition.getAsBoolean());
            if (met[0]) {
                return;
            }
            if (System.nanoTime() > deadline) {
                fail(message);
            }
            Thread.sleep(20);
        }
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> { });
    }

    private static final class CountingDocument extends SyntaxDocument {
        int queries;
        int maxRange;

        CountingDocument() {
            super(RuleLexer.bundled("java").newLexer());
        }

        @Override public Iterator<Token> getTokens(int start, int end) {
            queries++;
            maxRange = Math.max(maxRange, end - start);
            return super.getTokens(start, end);
        }
    }
}
