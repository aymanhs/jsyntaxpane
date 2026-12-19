package jsyntaxpane;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.PlainDocument;
import jsyntaxpane.components.GutterMarkers;
import jsyntaxpane.components.GutterMarkers.Marker;
import jsyntaxpane.components.GutterMarkers.Shape;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class GutterMarkersTest {
    private static final Marker FIRST = new Marker(Shape.CIRCLE, Color.RED);
    private static final Marker SECOND = new Marker(Shape.SQUARE, Color.BLUE);

    @Test
    public void markersFollowLinesAndDeletedLinesLoseTheirMarkers() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                JTextArea editor = new JTextArea("one\ntwo\nthree\nfour");
                GutterMarkers markers = GutterMarkers.get(editor);
                assertSame(markers, GutterMarkers.get(editor));
                markers.setMarker(2, FIRST);
                markers.setMarker(4, SECOND);
                Document doc = editor.getDocument();
                doc.insertString(0, "new\n", null);
                assertEquals(Arrays.asList(3, 5), new ArrayList<Integer>(markers.getMarkers().keySet()));
                Element markedLine = doc.getDefaultRootElement().getElement(2);
                doc.insertString(markedLine.getStartOffset(), "prefix", null);
                assertSame(FIRST, markers.getMarkers().get(3));
                markedLine = doc.getDefaultRootElement().getElement(2);
                doc.remove(markedLine.getStartOffset(), markedLine.getEndOffset() - markedLine.getStartOffset());
                assertEquals(Collections.singletonMap(4, SECOND), markers.getMarkers());
                doc.remove(doc.getDefaultRootElement().getElement(3).getStartOffset() - 1, 5);
                assertTrue(markers.getMarkers().isEmpty());
            } catch (BadLocationException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    public void mergingMarkedLinesKeepsFirstAndReplacementDocumentClearsMarkers() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                JTextArea editor = new JTextArea("one\ntwo\nthree");
                GutterMarkers markers = GutterMarkers.get(editor);
                markers.setMarker(1, FIRST);
                markers.setMarker(2, SECOND);
                Document old = editor.getDocument();
                old.remove(3, 1);
                assertEquals(Collections.singletonMap(1, FIRST), markers.getMarkers());
                editor.setDocument(new PlainDocument());
                assertTrue(markers.getMarkers().isEmpty());
                editor.getDocument().insertString(0, "new", null);
                markers.setMarker(1, SECOND);
                old.insertString(0, "\n", null);
                assertEquals(Collections.singletonMap(1, SECOND), markers.getMarkers());
            } catch (BadLocationException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    public void appCanAdjustMarkersAfterDocumentListenersComplete() throws Exception {
        AtomicReference<GutterMarkers> result = new AtomicReference<GutterMarkers>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                JTextArea editor = new JTextArea("one\ntwo");
                GutterMarkers markers = GutterMarkers.get(editor);
                result.set(markers);
                markers.setMarker(2, FIRST);
                editor.getDocument().addDocumentListener(new DocumentListener() {
                    @Override public void insertUpdate(DocumentEvent e) {
                        SwingUtilities.invokeLater(() -> markers.setMarker(1, SECOND));
                    }
                    @Override public void removeUpdate(DocumentEvent e) { }
                    @Override public void changedUpdate(DocumentEvent e) { }
                });
                editor.getDocument().insertString(0, "new\n", null);
                assertSame(FIRST, markers.getMarkers().get(3));
            } catch (BadLocationException ex) {
                throw new AssertionError(ex);
            }
        });
        SwingUtilities.invokeAndWait(() -> {
            assertSame(SECOND, result.get().getMarkers().get(1));
            assertSame(FIRST, result.get().getMarkers().get(3));
        });
    }

    @Test
    public void deletingTheFirstMarkedLineKeepsTheNextLineMarker() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                JTextArea editor = new JTextArea("one\ntwo\nthree");
                GutterMarkers markers = GutterMarkers.get(editor);
                markers.setMarker(1, FIRST);
                markers.setMarker(2, SECOND);
                editor.getDocument().remove(0, 4);
                assertEquals(Collections.singletonMap(1, SECOND), markers.getMarkers());
                markers.removeMarker(1);
                assertTrue(markers.getMarkers().isEmpty());
            } catch (BadLocationException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    public void markersFollowUndoAndRedoWithoutRestoringDeletedMarkers() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                JTextArea editor = new JTextArea();
                SyntaxDocument doc = new SyntaxDocument(RuleLexer.bundled("java").newLexer());
                editor.setDocument(doc);
                doc.insertString(0, "one\ntwo\nthree", null);
                doc.clearUndos();
                GutterMarkers markers = GutterMarkers.get(editor);
                markers.setMarker(2, FIRST);
                markers.setMarker(3, SECOND);
                doc.insertString(0, "new\n", null);
                assertEquals(Arrays.asList(3, 4), new ArrayList<Integer>(markers.getMarkers().keySet()));
                doc.doUndo();
                assertEquals(Arrays.asList(2, 3), new ArrayList<Integer>(markers.getMarkers().keySet()));
                doc.doRedo();
                assertEquals(Arrays.asList(3, 4), new ArrayList<Integer>(markers.getMarkers().keySet()));

                Element line = doc.getDefaultRootElement().getElement(2);
                doc.remove(line.getStartOffset(), line.getEndOffset() - line.getStartOffset());
                assertEquals(Collections.singletonMap(3, SECOND), markers.getMarkers());
                doc.doUndo();
                assertEquals(Collections.singletonMap(4, SECOND), markers.getMarkers());
            } catch (BadLocationException ex) {
                throw new AssertionError(ex);
            }
        });
    }
}
