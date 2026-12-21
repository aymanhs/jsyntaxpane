package jsyntaxpane.workspace;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JEditorPane;
import javax.swing.Timer;
import javax.swing.event.CaretListener;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeExpansionListener;
import jsyntaxpane.util.DemoSettings;

/** Per-folder tab state for the standalone workspace demo. */
final class WorkspaceSession implements WorkspaceListener {
    private static final Logger LOG = Logger.getLogger(WorkspaceSession.class.getName());
    private final Path folder;
    private final Workspace workspace;
    private DemoSettings state;
    private boolean suspended;
    private boolean valid;
    private final Map<Path, JEditorPane> editors = new HashMap<>();
    private final Timer delayedSave = new Timer(500, e -> save());
    private final CaretListener caretChanged = e -> scheduleSave();

    WorkspaceSession(Path folder, Workspace workspace) {
        this.folder = folder.resolve("workspaces");
        this.workspace = workspace;
        delayedSave.setRepeats(false);
        workspace.addWorkspaceListener(this);
        workspace.getTree().addTreeExpansionListener(new TreeExpansionListener() {
            @Override public void treeExpanded(TreeExpansionEvent e) { scheduleSave(); }
            @Override public void treeCollapsed(TreeExpansionEvent e) { scheduleSave(); }
        });
        useRoot();
    }

    private void useRoot() {
        Path root = workspace.getRoot();
        state = new DemoSettings(folder.resolve(IndexCache.rootKey(root)));
        String storedRoot = state.get("root");
        valid = storedRoot == null || storedRoot.equals(root.toString());
        if (!valid) LOG.log(Level.WARNING, "Workspace session belongs to another folder: {0}", storedRoot);
    }

    void restore() {
        if (!valid) return;
        String savedCount = state.get("tab.count");
        int count = 0;
        try {
            if (savedCount != null) count = Integer.parseInt(savedCount);
            if (count < 0) throw new NumberFormatException("negative tab count");
        } catch (NumberFormatException ex) {
            LOG.log(Level.WARNING, "Invalid workspace tab count: " + savedCount, ex);
            return;
        }
        suspended = true;
        try {
            for (int i = 0; i < count; i++) {
                String saved = state.get("tab." + i);
                if (saved == null) {
                    LOG.log(Level.WARNING, "Missing workspace tab {0}", i);
                    break;
                }
                JEditorPane editor = open(saved);
                String caret = state.get("caret." + i);
                if (editor != null && caret != null) {
                    try {
                        int offset = Integer.parseInt(caret);
                        if (offset < 0) throw new NumberFormatException("negative caret position");
                        editor.setCaretPosition(Math.min(offset, editor.getDocument().getLength()));
                    } catch (NumberFormatException ex) {
                        LOG.log(Level.WARNING, "Invalid workspace caret position: " + caret, ex);
                    }
                }
            }
            restoreExpandedFolders();
            String selected = state.get("selected");
            if (selected != null && !selected.isEmpty()) {
                try {
                    Path path = workspace.getRoot().resolve(selected).normalize();
                    if (workspace.getEditor(path) != null) workspace.openFile(path);
                } catch (IOException | InvalidPathException ex) {
                    LOG.log(Level.WARNING, "Cannot select workspace tab " + selected, ex);
                }
            }
        } finally {
            suspended = false;
        }
    }

    private JEditorPane open(String saved) {
        try {
            return workspace.openFile(workspace.getRoot().resolve(saved).normalize());
        } catch (IOException | InvalidPathException ex) {
            LOG.log(Level.WARNING, "Cannot restore workspace tab " + saved, ex);
            return null;
        }
    }

    private void restoreExpandedFolders() {
        String savedCount = state.get("expanded.count");
        if (savedCount == null) return;
        try {
            int count = Integer.parseInt(savedCount);
            if (count < 0) throw new NumberFormatException("negative folder count");
            var expanded = new HashSet<Path>();
            for (int i = 0; i < count; i++) {
                String saved = state.get("expanded." + i);
                if (saved == null) {
                    LOG.log(Level.WARNING, "Missing expanded workspace folder {0}", i);
                    break;
                }
                Path path = workspace.getRoot().resolve(saved).normalize();
                if (path.startsWith(workspace.getRoot())) {
                    expanded.add(path);
                } else {
                    LOG.log(Level.WARNING, "Ignoring expanded folder outside workspace: {0}", saved);
                }
            }
            workspace.restoreExpandedFolders(expanded);
        } catch (NumberFormatException | InvalidPathException ex) {
            LOG.log(Level.WARNING, "Invalid expanded workspace folders", ex);
        }
    }

    private String storedPath(Path path) {
        Path root = workspace.getRoot();
        return (path.startsWith(root) ? root.relativize(path) : path).toString();
    }

    private void save() {
        if (suspended || !valid) return;
        delayedSave.stop();
        List<Path> files = workspace.getOpenFiles();
        Map<String, String> values = new HashMap<>();
        values.put("root", workspace.getRoot().toString());
        values.put("tab.count", Integer.toString(files.size()));
        for (int i = 0; i < files.size(); i++) {
            Path file = files.get(i);
            values.put("tab." + i, storedPath(file));
            values.put("caret." + i, Integer.toString(workspace.getEditor(file).getCaretPosition()));
        }
        var expanded = workspace.expandedFolders();
        values.put("expanded.count", Integer.toString(expanded.size()));
        int folderIndex = 0;
        for (Path path : expanded) values.put("expanded." + folderIndex++, storedPath(path));
        Path selected = workspace.getSelectedFile();
        values.put("selected", selected == null ? "" : storedPath(selected));
        state.replaceAll(values);
    }

    boolean close() {
        delayedSave.stop();
        save();
        boolean closed;
        suspended = true;
        try {
            closed = workspace.closeAll();
        } finally {
            suspended = false;
        }
        if (!closed) save();
        return closed;
    }

    boolean switchTo(Path folder) {
        Path root = folder.toAbsolutePath().normalize();
        if (root.equals(workspace.getRoot())) return true;
        if (!close()) return false;
        suspended = true;
        try {
            workspace.setRoot(root);
            useRoot();
        } finally {
            suspended = false;
        }
        restore();
        return true;
    }

    private void scheduleSave() {
        if (!suspended && valid) delayedSave.restart();
    }

    @Override public void fileOpened(Workspace w, Path file, JEditorPane editor) {
        editors.put(file, editor);
        editor.addCaretListener(caretChanged);
        save();
    }
    @Override public void fileClosed(Workspace w, Path file) {
        JEditorPane editor = editors.remove(file);
        if (editor != null) editor.removeCaretListener(caretChanged);
        save();
    }
    @Override public void selectedFileChanged(Workspace w, Path file) { save(); }
}
