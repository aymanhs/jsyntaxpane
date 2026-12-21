package jsyntaxpane.workspace;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceSessionTest {
    @TempDir Path dir;

    @Test
    void caretAndExpansionChangesAreSavedWhileWorkspaceStaysOpen() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path root = Files.createDirectory(dir.resolve("project"));
        Path folder = Files.createDirectory(root.resolve("folder"));
        Path file = Files.writeString(root.resolve("file.txt"), "abcdef");
        Path config = dir.resolve("config");
        Workspace[] workspace = new Workspace[1];
        WorkspaceSession[] session = new WorkspaceSession[1];
        CountDownLatch timerFinished = new CountDownLatch(1);
        try {
            SwingUtilities.invokeAndWait(() -> {
                workspace[0] = new Workspace(root);
                workspace[0].setIndexEnabled(false);
                session[0] = new WorkspaceSession(config, workspace[0]);
                try {
                    var editor = workspace[0].openFile(file);
                    workspace[0].restoreExpandedFolders(Set.of(root, folder));
                    editor.setCaretPosition(4);
                    Timer timer = new Timer(900, e -> timerFinished.countDown());
                    timer.setRepeats(false);
                    timer.start();
                } catch (java.io.IOException ex) {
                    throw new java.io.UncheckedIOException(ex);
                }
            });
            assertTrue(timerFinished.await(5, TimeUnit.SECONDS));
            var state = new jsyntaxpane.util.DemoSettings(
                    config.resolve("workspaces").resolve(IndexCache.rootKey(root)));
            assertEquals("4", state.get("caret.0"));
            assertEquals("2", state.get("expanded.count"));
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (session[0] != null) session[0].close();
                if (workspace[0] != null) workspace[0].dispose();
            });
        }
    }

    @Test
    void restoresCaretPositionsAndExpandedFoldersWhenFilesChange() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path root = Files.createDirectory(dir.resolve("project"));
        Path parent = Files.createDirectory(root.resolve("parent"));
        Path nested = Files.createDirectory(parent.resolve("nested"));
        Path file = Files.writeString(nested.resolve("file.txt"), "123456789");
        Path other = Files.writeString(root.resolve("other.txt"), "abcdef");
        Path config = dir.resolve("config");
        SwingUtilities.invokeAndWait(() -> {
            Workspace ws = new Workspace(root);
            ws.setIndexEnabled(false);
            WorkspaceSession session = new WorkspaceSession(config, ws);
            try {
                ws.restoreExpandedFolders(Set.of(root, parent, nested));
                ws.openFile(file).setCaretPosition(8);
                ws.openFile(other).setCaretPosition(4);
                assertTrue(session.close());
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            } finally {
                ws.dispose();
            }
        });
        Files.writeString(file, "123");
        SwingUtilities.invokeAndWait(() -> {
            Workspace ws = new Workspace(root);
            ws.setIndexEnabled(false);
            try {
                new WorkspaceSession(config, ws).restore();
                assertEquals(3, ws.getEditor(file).getCaretPosition());
                assertEquals(4, ws.getEditor(other).getCaretPosition());
                assertTrue(ws.expandedFolders().containsAll(Set.of(root, parent, nested)));
            } finally {
                ws.dispose();
            }
        });
    }

    @Test
    void restoresExpandedFoldersWithoutTabsAndSkipsMissingFolders() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path root = Files.createDirectory(dir.resolve("project"));
        Path kept = Files.createDirectory(root.resolve("kept"));
        Path missing = Files.createDirectory(root.resolve("missing"));
        Path config = dir.resolve("config");
        SwingUtilities.invokeAndWait(() -> {
            Workspace ws = new Workspace(root);
            ws.setIndexEnabled(false);
            WorkspaceSession session = new WorkspaceSession(config, ws);
            try {
                ws.restoreExpandedFolders(Set.of(root, kept, missing));
                assertTrue(session.close());
            } finally {
                ws.dispose();
            }
        });
        Files.delete(missing);
        SwingUtilities.invokeAndWait(() -> {
            Workspace ws = new Workspace(root);
            ws.setIndexEnabled(false);
            try {
                new WorkspaceSession(config, ws).restore();
                assertTrue(ws.getOpenFiles().isEmpty());
                assertTrue(ws.expandedFolders().containsAll(Set.of(root, kept)));
                assertFalse(ws.expandedFolders().contains(missing));
            } finally {
                ws.dispose();
            }
        });
    }

    @Test
    void restoresTabsAndSelectionWithoutReopeningClosedTabs() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path root = Files.createDirectory(dir.resolve("project"));
        Path config = dir.resolve("config");
        Path one = Files.writeString(root.resolve("one.txt"), "one");
        Path two = Files.writeString(root.resolve("two.txt"), "two");
        Path closed = Files.writeString(root.resolve("closed.txt"), "closed");
        Path external = Files.writeString(dir.resolve("external.txt"), "external");
        SwingUtilities.invokeAndWait(() -> {
            Workspace ws = new Workspace(root);
            ws.setIndexEnabled(false);
            WorkspaceSession session = new WorkspaceSession(config, ws);
            try {
                ws.openFile(one);
                ws.openFile(two);
                ws.openFile(closed);
                ws.closeFile(closed);
                ws.openFile(external);
                ws.openFile(one);
                assertTrue(session.close());
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            } finally {
                ws.dispose();
            }
        });
        Path state = config.resolve("workspaces").resolve(IndexCache.rootKey(root)).resolve("demo-state.properties");
        assertFalse(Files.readString(state).contains("closed.txt"));
        assertFalse(Files.readString(state).contains("tab.3"));
        SwingUtilities.invokeAndWait(() -> {
            Workspace ws = new Workspace(root);
            ws.setIndexEnabled(false);
            try {
                new WorkspaceSession(config, ws).restore();
                assertEquals(List.of(one, two, external), ws.getOpenFiles());
                assertEquals(one, ws.getSelectedFile());
            } finally {
                ws.dispose();
            }
        });
    }

    @Test
    void switchingFoldersRestoresEachFoldersOwnTabs() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path first = Files.createDirectory(dir.resolve("first"));
        Path second = Files.createDirectory(dir.resolve("second"));
        Path one = Files.writeString(first.resolve("one.txt"), "one");
        Path two = Files.writeString(second.resolve("two.txt"), "two");
        SwingUtilities.invokeAndWait(() -> {
            Workspace ws = new Workspace(first);
            ws.setIndexEnabled(false);
            WorkspaceSession session = new WorkspaceSession(dir.resolve("config"), ws);
            try {
                ws.openFile(one);
                assertTrue(session.switchTo(second));
                assertTrue(ws.getOpenFiles().isEmpty());
                ws.openFile(two).setCaretPosition(2);
                assertTrue(session.switchTo(first));
                assertEquals(List.of(one), ws.getOpenFiles());
                assertTrue(session.switchTo(second));
                assertEquals(List.of(two), ws.getOpenFiles());
                assertEquals(2, ws.getEditor(two).getCaretPosition());
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            } finally {
                ws.dispose();
            }
        });
    }

    @Test
    void missingFilesAreSkippedWithoutLosingOtherTabs() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path root = Files.createDirectory(dir.resolve("project"));
        Path one = Files.writeString(root.resolve("one.txt"), "one");
        Path missing = Files.writeString(root.resolve("missing.txt"), "missing");
        Path config = dir.resolve("config");
        SwingUtilities.invokeAndWait(() -> {
            Workspace ws = new Workspace(root);
            ws.setIndexEnabled(false);
            try {
                new WorkspaceSession(config, ws);
                ws.openFile(one);
                ws.openFile(missing);
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            } finally {
                ws.dispose();
            }
        });
        Files.delete(missing);
        SwingUtilities.invokeAndWait(() -> {
            Workspace ws = new Workspace(root);
            ws.setIndexEnabled(false);
            try {
                new WorkspaceSession(config, ws).restore();
                assertEquals(List.of(one), ws.getOpenFiles());
                assertEquals(one, ws.getSelectedFile());
            } finally {
                ws.dispose();
            }
        });
    }

    @Test
    void cancelledSwitchKeepsRemainingTabsAndTheirSession() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path first = Files.createDirectory(dir.resolve("first"));
        Path second = Files.createDirectory(dir.resolve("second"));
        Path one = Files.writeString(first.resolve("one.txt"), "one");
        Path changed = Files.writeString(first.resolve("changed.txt"), "changed");
        Path config = dir.resolve("config");
        SwingUtilities.invokeAndWait(() -> {
            Workspace ws = new Workspace(first);
            ws.setIndexEnabled(false);
            WorkspaceSession session = new WorkspaceSession(config, ws);
            boolean[] clicked = {false};
            int[] attempts = {0};
            Timer cancel = new Timer(100, e -> {
                attempts[0]++;
                for (Window window : Window.getWindows()) {
                    if (window instanceof JDialog dialog && dialog.isShowing()
                            && "Unsaved changes".equals(dialog.getTitle())) {
                        JButton button = findButton(dialog, "Cancel");
                        if (button != null) {
                            clicked[0] = true;
                            button.doClick();
                        } else if (attempts[0] >= 50) {
                            dialog.dispose();
                        }
                    }
                }
            });
            try {
                ws.openFile(one);
                var editor = ws.openFile(changed);
                editor.setText("unsaved");
                editor.setCaretPosition(3);
                assertTrue(ws.isModified(changed));
                cancel.start();
                assertFalse(session.switchTo(second));
                assertTrue(clicked[0], "the unsaved-change prompt was shown");
                assertEquals(first, ws.getRoot());
                assertEquals(List.of(changed), ws.getOpenFiles());
                assertTrue(ws.isModified(changed));
                Workspace reopened = new Workspace(first);
                reopened.setIndexEnabled(false);
                try {
                    new WorkspaceSession(config, reopened).restore();
                    assertEquals(List.of(changed), reopened.getOpenFiles());
                    assertEquals(3, reopened.getEditor(changed).getCaretPosition());
                } finally {
                    reopened.dispose();
                }
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            } finally {
                cancel.stop();
                ws.dispose();
            }
        });
    }

    private static JButton findButton(Container container, String text) {
        for (Component component : container.getComponents()) {
            if (component instanceof JButton button && text.equals(button.getText())) return button;
            if (component instanceof Container child) {
                JButton found = findButton(child, text);
                if (found != null) return found;
            }
        }
        return null;
    }
}
