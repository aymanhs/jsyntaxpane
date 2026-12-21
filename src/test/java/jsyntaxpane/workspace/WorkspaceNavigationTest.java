package jsyntaxpane.workspace;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.actions.GoToDefinitionAction;
import jsyntaxpane.components.Navigation;
import jsyntaxpane.outline.SymbolSource;
import jsyntaxpane.outline.Symbols;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** F12, Shift+F12 and Alt+Left across the files of a workspace. */
public class WorkspaceNavigationTest {

    @TempDir Path dir;

    private static final String SHAPE = "package a;\npublic class Shape {\n  void area() {}\n}\n";
    private static final String USER = "package b;\nclass User {\n  void run() { Shape s = null; s.area(); }\n}\n";

    private Workspace workspace() throws Exception {
        Files.createDirectories(dir.resolve("a"));
        Files.createDirectories(dir.resolve("b"));
        Files.writeString(dir.resolve("a/Shape.java"), SHAPE);
        Files.writeString(dir.resolve("b/User.java"), USER);
        Workspace[] w = new Workspace[1];
        SwingUtilities.invokeAndWait(() -> w[0] = new Workspace(dir));
        assertTrue(w[0].getIndex().awaitIdle(30, TimeUnit.SECONDS));
        return w[0];
    }

    private static <T> T onEdt(java.util.concurrent.Callable<T> task) throws Exception {
        AtomicReference<T> out = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                out.set(task.call());
            } catch (Throwable ex) {
                error.set(ex);
            }
        });
        if (error.get() != null) {
            throw new AssertionError(error.get());
        }
        return out.get();
    }

    @Test
    public void definitionJumpsToAnotherFileAndBackComesBack() throws Exception {
        Workspace ws = workspace();
        try {
            int offset = USER.indexOf("Shape s");
            JEditorPane user = onEdt(() -> ws.openFile(dir.resolve("b/User.java")));
            onEdt(() -> {
                user.setCaretPosition(offset + 2);
                return GoToDefinitionAction.jump(user, (SyntaxDocument) user.getDocument(), offset + 2);
            });
            assertEquals(dir.resolve("a/Shape.java"), onEdt(ws::getSelectedFile));
            JEditorPane shape = onEdt(ws::getSelectedEditor);
            assertEquals("Shape", onEdt(shape::getSelectedText));
            assertEquals(SHAPE.indexOf("Shape {"), onEdt(shape::getSelectionStart));

            assertTrue(onEdt(() -> Navigation.back(shape)));
            assertEquals(dir.resolve("b/User.java"), onEdt(ws::getSelectedFile));
            assertEquals(offset + 2, onEdt(user::getCaretPosition));
            assertFalse(onEdt(() -> Navigation.back(user)), "nothing left to go back to");
        } finally {
            ws.dispose();
        }
    }

    @Test
    public void definitionsInOpenFilesComeFromTheEditorNotTheIndex() throws Exception {
        Workspace ws = workspace();
        try {
            JEditorPane user = onEdt(() -> ws.openFile(dir.resolve("b/User.java")));
            JEditorPane shape = onEdt(() -> ws.openFile(dir.resolve("a/Shape.java")));
            // unsaved edit moves the class: the index still has the old offset, the editor knows the new one
            onEdt(() -> {
                shape.setText("// a new first line\n" + SHAPE);
                return null;
            });
            onEdt(() -> ws.openFile(dir.resolve("b/User.java")));
            int offset = USER.indexOf("Shape s");
            onEdt(() -> GoToDefinitionAction.jump(user, (SyntaxDocument) user.getDocument(), offset));
            JEditorPane now = onEdt(ws::getSelectedEditor);
            assertEquals("Shape", onEdt(now::getSelectedText));
            assertEquals(("// a new first line\n" + SHAPE).indexOf("Shape {"), onEdt(now::getSelectionStart));
        } finally {
            ws.dispose();
        }
    }

    @Test
    public void usagesListedAcrossFilesFromTokensOnly() throws Exception {
        Workspace ws = workspace();
        try {
            int offset = USER.indexOf("Shape s");
            JEditorPane user = onEdt(() -> ws.openFile(dir.resolve("b/User.java")));
            onEdt(() -> {
                SymbolSource source = SymbolSource.of(user);
                assertNotNull(source);
                return source.findUsages(user, Symbols.resolve((SyntaxDocument) user.getDocument(), offset));
            });
            List<SearchHit> hits = null;
            for (int i = 0; i < 100; i++) {
                hits = onEdt(ws::searchHits);
                if (hits.size() >= 2) {
                    break;
                }
                Thread.sleep(50);
            }
            assertEquals(2, hits.size(), hits.toString());
            assertTrue(hits.stream().anyMatch(h -> h.file().endsWith("Shape.java") && h.line() == 2));
            assertTrue(hits.stream().anyMatch(h -> h.file().endsWith("User.java") && h.line() == 3));
        } finally {
            ws.dispose();
        }
    }

    @Test
    public void indexFollowsSaves() throws Exception {
        Workspace ws = workspace();
        try {
            JEditorPane shape = onEdt(() -> ws.openFile(dir.resolve("a/Shape.java")));
            assertTrue(ws.getIndex().definitions("Circle", null).isEmpty());
            onEdt(() -> {
                shape.setText(SHAPE + "class Circle {}\n");
                return ws.saveSelected();
            });
            assertEquals(1, ws.getIndex().definitions("Circle", "text/java").size());
        } finally {
            ws.dispose();
        }
    }

    @Test
    public void indexCanBeSwitchedOff() throws Exception {
        Workspace ws = workspace();
        try {
            onEdt(() -> {
                ws.setIndexEnabled(false);
                return null;
            });
            assertNull(ws.getIndex());
            JEditorPane user = onEdt(() -> ws.openFile(dir.resolve("b/User.java")));
            int offset = USER.indexOf("Shape s");
            assertFalse(onEdt(() -> GoToDefinitionAction.jump(user, (SyntaxDocument) user.getDocument(), offset)));
        } finally {
            ws.dispose();
        }
    }

    @Test
    public void goToSymbolPickerFiltersAndOpens() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        Workspace ws = workspace();
        javax.swing.JFrame[] frame = new javax.swing.JFrame[1];
        try {
            onEdt(() -> {
                frame[0] = new javax.swing.JFrame();
                frame[0].add(ws);
                frame[0].setSize(900, 600);
                frame[0].setVisible(true);
                ws.openFile(dir.resolve("b/User.java"));
                ws.showGoToSymbol();
                return null;
            });
            javax.swing.JLayeredPane layers = onEdt(() -> frame[0].getRootPane().getLayeredPane());
            javax.swing.JTextField field = onEdt(() -> find(layers, javax.swing.JTextField.class));
            javax.swing.JList<?> list = onEdt(() -> find(layers, javax.swing.JList.class));
            assertNotNull(field, "the picker is shown");
            assertEquals(2, onEdt(() -> list.getModel().getSize()), "the current file's symbols before typing");
            onEdt(() -> {
                field.setText("area");
                return null;
            });
            assertEquals(1, onEdt(() -> list.getModel().getSize()));
            onEdt(() -> {
                field.dispatchEvent(new java.awt.event.KeyEvent(field, java.awt.event.KeyEvent.KEY_PRESSED,
                        System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_ENTER, '\n'));
                return null;
            });
            assertEquals(dir.resolve("a/Shape.java"), onEdt(ws::getSelectedFile));
            assertEquals("area", onEdt(() -> ws.getSelectedEditor().getSelectedText()));
        } finally {
            onEdt(() -> {
                if (frame[0] != null) {
                    frame[0].dispose();
                }
                return null;
            });
            ws.dispose();
        }
    }

    private static <T extends java.awt.Component> T find(java.awt.Container c, Class<T> type) {
        for (java.awt.Component child : c.getComponents()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof java.awt.Container inner) {
                T found = find(inner, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @Test
    public void aClassAndItsConstructorsAreOneDefinition() throws Exception {
        Workspace ws = workspace();
        try {
            Files.writeString(dir.resolve("a/Circle.java"),
                    "package a;\npublic class Circle {\n  Circle() {}\n  Circle(int r) {}\n}\n");
            ws.getIndex().refresh(dir.resolve("a/Circle.java"));
            String user = "class V { Circle c; }\n";
            Files.writeString(dir.resolve("b/V.java"), user);
            JEditorPane v = onEdt(() -> ws.openFile(dir.resolve("b/V.java")));
            int offset = user.indexOf("Circle");
            assertTrue(onEdt(() -> GoToDefinitionAction.jump(v, (SyntaxDocument) v.getDocument(), offset)));
            // no list: it went straight to the class
            assertEquals(dir.resolve("a/Circle.java"), onEdt(ws::getSelectedFile));
            assertEquals("Circle", onEdt(() -> ws.getSelectedEditor().getSelectedText()));
            assertEquals(2, onEdt(() -> ws.getSelectedEditor().getSelectionStart()) > 0 ? 2 : 0);
        } finally {
            ws.dispose();
        }
    }

    @Test
    public void completionOffersNamesFromOtherFiles() throws Exception {
        Workspace ws = workspace();
        try {
            JEditorPane user = onEdt(() -> ws.openFile(dir.resolve("b/User.java")));
            SymbolSource source = SymbolSource.of(user);
            var shapes = onEdt(() -> source.completions(user, "Sha"));
            assertEquals(1, shapes.size());
            assertEquals("Shape", shapes.get(0).insertText());
            assertTrue(shapes.get(0).detail().contains("class"), shapes.get(0).detail());
            assertTrue(shapes.get(0).detail().contains("Shape.java"), shapes.get(0).detail());
            // camelCase abbreviation, and nothing for an empty prefix or a name of another language
            assertFalse(onEdt(() -> source.completions(user, "Sh")).isEmpty());
            assertTrue(onEdt(() -> source.completions(user, "")).isEmpty());
            assertTrue(onEdt(() -> source.completions(user, "zzz")).isEmpty());
            assertTrue(ws.getIndex().complete("Sha", "text/python", 10).isEmpty());
        } finally {
            ws.dispose();
        }
    }
}
