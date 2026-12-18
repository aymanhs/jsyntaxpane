package jsyntaxpane.workspace;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

public class WorkspaceSearchTest {

    @TempDir
    Path dir;

    @Test
    public void quickOpenRanking() {
        Path root = Path.of("/r");
        List<Path> files = List.of(Path.of("/r/src/main/Workspace.java"), Path.of("/r/src/test/WorkspaceTest.java"),
                Path.of("/r/docs/work/notes.txt"), Path.of("/r/pom.xml"));
        List<Path> r = WorkspaceSearch.rank(files, root, "workspace");
        assertEquals(Path.of("/r/src/main/Workspace.java"), r.get(0), "shorter name with same prefix first");
        assertEquals(2, r.size());
        assertEquals(List.of(Path.of("/r/pom.xml")), WorkspaceSearch.rank(files, root, "pxl"), "subsequence of the name");
        assertEquals(3, WorkspaceSearch.rank(files, root, "work").size(), "path matches too");
        assertTrue(WorkspaceSearch.rank(files, root, "zzz").isEmpty());
        assertEquals(4, WorkspaceSearch.rank(files, root, "").size());
    }

    @Test
    public void findInFilesUsesUnsavedTextSkipsIgnoredAndBinary() throws Exception {
        Files.createDirectories(dir.resolve("a"));
        Files.createDirectories(dir.resolve("target"));
        Files.writeString(dir.resolve("a/One.java"), "class One {\n  int needle = 1;\n}\n");
        Files.writeString(dir.resolve("target/Two.java"), "needle");
        Files.write(dir.resolve("bin.dat"), new byte[] {'n', 'e', 'e', 'd', 'l', 'e', 0, 1});
        Files.write(dir.resolve("Three.txt"), "x\r\nNEEDLE here\r\n".getBytes(StandardCharsets.UTF_8));
        Files.writeString(dir.resolve("Four.txt"), "nothing");
        Path[] four = new Path[1];
        Workspace[] w = new Workspace[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                w[0] = new Workspace(dir);
                JEditorPane ed = w[0].openFile(dir.resolve("Four.txt"));
                four[0] = dir.resolve("Four.txt");
                ed.setText("an unsaved needle");
                w[0].findInFiles("needle", false, true);
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
        List<SearchHit> hits = waitHits(w[0], 3);
        assertEquals(3, hits.size(), hits.toString());
        assertTrue(hits.stream().anyMatch(h -> h.file().endsWith("One.java") && h.line() == 2 && h.column() == 6));
        assertTrue(hits.stream().anyMatch(h -> h.file().endsWith("Three.txt") && h.line() == 2 && h.text().equals("NEEDLE here")));
        assertTrue(hits.stream().anyMatch(h -> h.file().endsWith("Four.txt")), "unsaved text is searched");
        assertTrue(hits.stream().noneMatch(h -> h.file().toString().contains("target") || h.file().endsWith("bin.dat")));
    }

    private List<SearchHit> waitHits(Workspace ws, int expected) throws Exception {
        for (int i = 0; i < 100; i++) {
            AtomicReference<List<SearchHit>> out = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> out.set(ws.searchHits()));
            if (out.get().size() >= expected) {
                Thread.sleep(100);
                SwingUtilities.invokeAndWait(() -> out.set(ws.searchHits()));
                return out.get();
            }
            Thread.sleep(50);
        }
        return new ArrayList<>();
    }

    @Test
    public void darkModeAndLanguageSwitchKeepTextCaretAndModifiedState() throws Exception {
        Path f = dir.resolve("T.java");
        Files.writeString(f, "class T {}\n");
        int[] replaced = new int[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                Workspace ws = new Workspace(dir);
                ws.addWorkspaceListener(new WorkspaceListener() {
                    @Override
                    public void editorReplaced(Workspace w, Path file, JEditorPane editor) {
                        replaced[0]++;
                    }
                });
                JEditorPane ed = ws.openFile(f);
                ed.setText("class T { int x; }\n");
                ed.setCaretPosition(6);
                assertTrue(ws.isModified(f));
                ws.setDark(true);
                assertEquals("class T { int x; }\n", ed.getText());
                assertEquals(6, ed.getCaretPosition());
                assertTrue(ws.isModified(f), "still modified");
                assertTrue(replaced[0] >= 1);
                // a modification made after the swap is tracked by the new document
                ws.saveSelected();
                assertFalse(ws.isModified(f));
                ed.getDocument().insertString(0, "// c\n", null);
                assertTrue(ws.isModified(f));
                assertEquals("text/java", ed.getContentType());
                // an editor opened later is dark too
                Files.writeString(dir.resolve("U.java"), "class U {}");
                JEditorPane u = ws.openFile(dir.resolve("U.java"));
                assertEquals(0x1e1e1e, u.getBackground().getRGB() & 0xffffff);
                assertFalse(ws.isModified(dir.resolve("U.java")));
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    public void reloadsFilesChangedOnDisk() throws Exception {
        Path f = dir.resolve("D.txt");
        Files.writeString(f, "one\n");
        SwingUtilities.invokeAndWait(() -> {
            try {
                Workspace ws = new Workspace(dir);
                JEditorPane ed = ws.openFile(f);
                ws.checkExternalChanges();
                assertEquals("one\n", ed.getText());
                Files.writeString(f, "two, longer\n");
                ws.checkExternalChanges();
                assertEquals("two, longer\n", ed.getText(), "unmodified tab follows the disk");
                assertFalse(ws.isModified(f));
                ws.saveSelected();      // our own save is not an external change
                ws.checkExternalChanges();
                assertEquals("two, longer\n", ed.getText());
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }
}
