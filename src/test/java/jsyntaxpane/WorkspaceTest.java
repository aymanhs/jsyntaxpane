package jsyntaxpane;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import jsyntaxpane.workspace.ContentTypes;
import jsyntaxpane.workspace.Workspace;
import jsyntaxpane.workspace.WorkspaceListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

public class WorkspaceTest {

    @TempDir
    Path dir;

    private void edt(ThrowingRunnable r) throws Exception {
        Throwable[] failure = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                failure[0] = t;
            }
        });
        if (failure[0] != null) {
            throw new AssertionError(failure[0]);
        }
    }

    interface ThrowingRunnable {
        void run() throws Exception;
    }

    @Test
    public void contentTypesByExtensionAndName() {
        assertEquals("text/java", ContentTypes.forFile(Path.of("src/Foo.java")));
        assertEquals("text/python", ContentTypes.forFile(Path.of("x.PY")));
        assertEquals("text/plain", ContentTypes.forFile(Path.of("README")));
        assertEquals("text/xml", ContentTypes.forFile(Path.of("pom.xml")));
        ContentTypes.register("Makefile", "text/bash");
        assertEquals("text/bash", ContentTypes.forFile(Path.of("/a/makefile")));
    }

    @Test
    public void registeredGrammarAddsAssociationsWithoutOverridingExplicitMappings() throws Exception {
        var first = jsyntaxpane.lexers.RuleLexer.read(new StringReader(
                "files exampleabc special.exampleabc .example-config\nstate CODE:\n  otherwise -> skip\n"));
        var second = jsyntaxpane.lexers.RuleLexer.read(new StringReader(
                "files newexampleabc\nstate CODE:\n  otherwise -> skip\n"));
        ContentTypes.register("special.exampleabc", "text/override");
        DefaultSyntaxKit.registerSyntax("text/exampleabc", "exampleabc", first);
        assertEquals("text/exampleabc", ContentTypes.forFile(Path.of("x.EXAMPLEABC")));
        assertEquals("text/exampleabc", ContentTypes.forFile(Path.of(".example-config")));
        assertEquals("text/override", ContentTypes.forFile(Path.of("special.exampleabc")));
        DefaultSyntaxKit.registerSyntax("text/exampleabc", "exampleabc", second);
        assertEquals("text/plain", ContentTypes.forFile(Path.of("x.exampleabc")));
        assertEquals("text/exampleabc", ContentTypes.forFile(Path.of("x.newexampleabc")));
        assertEquals("text/override", ContentTypes.forFile(Path.of("special.exampleabc")));
    }

    @Test
    public void treeLoadsLazilyAndHidesIgnoredFolders() throws Exception {
        Files.createDirectories(dir.resolve("src/pkg"));
        Files.createDirectories(dir.resolve(".git"));
        Files.createDirectories(dir.resolve("target"));
        Files.writeString(dir.resolve("src/pkg/A.java"), "class A {}");
        Files.writeString(dir.resolve("b.txt"), "b");
        edt(() -> {
            Workspace ws = new Workspace(dir);
            DefaultMutableTreeNode root = (DefaultMutableTreeNode) ws.getTree().getModel().getRoot();
            List<String> names = new ArrayList<>();
            for (int i = 0; i < root.getChildCount(); i++) {
                names.add(root.getChildAt(i).toString());
            }
            assertEquals(List.of("src", "b.txt"), names, "folders first; .git and target hidden");
            DefaultMutableTreeNode src = (DefaultMutableTreeNode) root.getChildAt(0);
            assertEquals("\u2026", src.getChildAt(0).toString(), "not loaded until expanded");
            ws.getTree().expandPath(new TreePath(src.getPath()));
            assertEquals("pkg", src.getChildAt(0).toString());
        });
    }

    @Test
    public void openEditSaveKeepsLineEndingsAndShowsTheModifiedMark() throws Exception {
        Path f = dir.resolve("Hello.java");
        Files.write(f, "class Hello {\r\n}\r\n".getBytes(StandardCharsets.UTF_8));
        List<String> events = new ArrayList<>();
        edt(() -> {
            Workspace ws = new Workspace(dir);
            ws.addWorkspaceListener(new WorkspaceListener() {
                @Override
                public void fileOpened(Workspace w, Path file, JEditorPane editor) {
                    events.add("opened " + file.getFileName());
                }

                @Override
                public void fileSaved(Workspace w, Path file) {
                    events.add("saved");
                }

                @Override
                public void fileClosed(Workspace w, Path file) {
                    events.add("closed");
                }
            });
            JEditorPane editor = ws.openFile(f);
            assertEquals("text/java", editor.getContentType());
            assertEquals("class Hello {\n}\n", editor.getText().replace("\r", ""));
            assertSame(editor, ws.openFile(f), "already open: the same tab");
            assertEquals(1, ws.getTabs().getTabCount());
            assertFalse(ws.isModified(f));
            assertEquals("Hello.java", title(ws, 0));

            editor.setCaretPosition(0);
            editor.replaceSelection("// hi\n");
            assertTrue(ws.isModified(f));
            assertEquals("Hello.java *", title(ws, 0));
            assertTrue(ws.hasUnsavedChanges());

            assertTrue(ws.saveSelected());
            assertFalse(ws.isModified(f));
            assertEquals("Hello.java", title(ws, 0));
            assertEquals("// hi\r\nclass Hello {\r\n}\r\n", new String(Files.readAllBytes(f), StandardCharsets.UTF_8));

            assertTrue(ws.closeFile(f));
            assertEquals(0, ws.getTabs().getTabCount());
        });
        assertEquals(List.of("opened Hello.java", "saved", "closed"), events);
    }

    private static String title(Workspace ws, int tab) {
        java.awt.Container header = (java.awt.Container) ws.getTabs().getTabComponentAt(tab);
        return ((JLabel) header.getComponent(0)).getText();
    }

    @Test
    public void undoCannotUndoTheLoad() throws Exception {
        Path f = dir.resolve("a.py");
        Files.writeString(f, "print(1)\n");
        edt(() -> {
            Workspace ws = new Workspace(dir);
            JEditorPane editor = ws.openFile(f);
            assertFalse(((SyntaxDocument) editor.getDocument()).canUndo());
        });
    }

    @Test
    public void binaryAndNonUtf8FilesAreRefused() throws Exception {
        Path bin = dir.resolve("x.bin");
        Files.write(bin, new byte[] {1, 2, 0, 3});
        Path latin = dir.resolve("l.txt");
        Files.write(latin, new byte[] {'a', (byte) 0xE9, 'b'});
        edt(() -> {
            Workspace ws = new Workspace(dir);
            IOException e1 = assertThrows(IOException.class, () -> ws.openFile(bin));
            assertTrue(e1.getMessage().contains("binary"));
            IOException e2 = assertThrows(IOException.class, () -> ws.openFile(latin));
            assertTrue(e2.getMessage().contains("UTF-8"));
            ws.setMaxFileSize(2);
            Path big = dir.resolve("big.txt");
            Files.writeString(big, "123456");
            assertThrows(IOException.class, () -> ws.openFile(big));
            assertEquals(0, ws.getTabs().getTabCount());
        });
    }

    @Test
    public void treeActionsReceiveTheSelectedPath() throws Exception {
        Files.writeString(dir.resolve("one.txt"), "1");
        edt(() -> {
            Workspace ws = new Workspace(dir);
            List<Path> got = new ArrayList<>();
            ws.addTreeAction("Mine", got::add);
            DefaultMutableTreeNode root = (DefaultMutableTreeNode) ws.getTree().getModel().getRoot();
            ws.getTree().setSelectionPath(new TreePath(((DefaultMutableTreeNode) root.getChildAt(0)).getPath()));
            assertEquals(dir.resolve("one.txt").toAbsolutePath().normalize(), ws.getSelectedPath());
            javax.swing.JMenuItem mine = null;
            for (java.awt.Component c : ws.getTreeMenu().getComponents()) {
                if (c instanceof javax.swing.JMenuItem item && item.getText().equals("Mine")) {
                    mine = item;
                }
            }
            assertNotNull(mine);
            mine.doClick();
            assertEquals(List.of(ws.getSelectedPath()), got);
        });
    }

    @Test
    public void completionWorksInWorkspaceEditors() throws Exception {
        Path f = dir.resolve("T.java");
        Files.writeString(f, "");
        edt(() -> {
            Workspace ws = new Workspace(dir);
            JEditorPane editor = ws.openFile(f);
            assertEquals("text/java", editor.getContentType());
            assertTrue(CompletionProviders.abbreviations("text/java").containsKey("psvm"));
        });
    }

    private static List<String> statusTexts(java.awt.Container c) {
        List<String> out = new ArrayList<>();
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof JLabel l && !l.getText().isBlank()) {
                out.add(l.getText());
            } else if (k instanceof java.awt.Container sub) {
                out.addAll(statusTexts(sub));
            }
        }
        return out;
    }

    @Test
    public void everyTabHasAStatusBar() throws Exception {
        Path f = dir.resolve("S.java");
        Files.write(f, "class S {\r\n    int x;\r\n}\r\n".getBytes(StandardCharsets.UTF_8));
        edt(() -> {
            Workspace ws = new Workspace(dir);
            JEditorPane editor = ws.openFile(f);
            jsyntaxpane.workspace.TabStatusBar bar = ws.getStatusBar(f);
            assertNotNull(bar);
            List<String> t = statusTexts(bar);
            assertTrue(t.contains("Ln 1, Col 1"), t.toString());
            assertTrue(t.contains("Java"), t.toString());
            assertTrue(t.contains("CRLF"), t.toString());
            assertTrue(t.contains("UTF-8"), t.toString());
            assertTrue(t.stream().anyMatch(s -> s.startsWith("Spaces") || s.equals("Tabs")), t.toString());

            editor.select(5, 19);
            t = statusTexts(bar);
            assertTrue(t.contains("Ln 2, Col 10"), t.toString());          // the caret is at the end of the selection
            assertTrue(t.contains("14 selected, 2 lines"), t.toString());

            ws.setStatusBarsVisible(false);
            assertFalse(bar.isVisible());
            bar.addLeading(new JLabel("custom"));
            assertTrue(statusTexts(bar).contains("custom"));
        });
        assertEquals("C++", ContentTypes.displayName("text/cpp"));
        assertEquals("Kotlin", ContentTypes.displayName("text/kotlin"));
    }
}
