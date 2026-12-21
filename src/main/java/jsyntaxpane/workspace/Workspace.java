/*
 * Copyright 2008 Ayman Al-Sairafi ayman.alsairafi@gmail.com
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License
 *       at http://www.apache.org/licenses/LICENSE-2.0
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package jsyntaxpane.workspace;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import jsyntaxpane.DefaultSyntaxKit;

/**
 * A ready to use "open folder" component: the files of a folder as a tree on the left, the open files as tabs of
 * syntax highlighting editors on the right.
 *
 * <pre>
 * Workspace ws = new Workspace(Path.of("/my/project"));
 * frame.add(ws);
 * </pre>
 *
 * Double-click (or Enter) opens a file in a tab; Ctrl+S saves, Ctrl+Shift+S saves all, Ctrl+F4 closes the tab,
 * as does the x on the tab or a middle click. Tabs of changed files show a {@code *}. Files are UTF-8, their
 * line endings are kept, and binary or very large files are refused. The editors are ordinary jsyntaxpane
 * editors, so everything registered for a content type (completion providers, abbreviations...) works in them.
 *
 * <p>To add to it: {@link #addTreeAction} puts an entry in the tree's context menu, {@link #getTree()} and
 * {@link #getTabs()} give the Swing components, and {@link #addWorkspaceListener} reports files opening, saving
 * and closing.
 */
public class Workspace extends JPanel {

    private static final Set<String> DEFAULT_IGNORED = Set.of(".git", ".svn", ".hg", "node_modules", "__pycache__",
            ".idea", ".vscode", ".DS_Store", "target");
    private static final String PLACEHOLDER = "\u2026";

    /** A tree with narrow indentation (the look and feel's default wastes a lot of width on nested folders). */
    private final JTree tree = new JTree() {
        @Override
        public void updateUI() {
            super.updateUI();
            if (getUI() instanceof javax.swing.plaf.basic.BasicTreeUI ui) {
                ui.setLeftChildIndent(4);
                ui.setRightChildIndent(10);
            }
        }
    };
    private final DefaultTreeModel model = new DefaultTreeModel(null, true);
    private final JTabbedPane tabs = new JTabbedPane();
    private final JSplitPane split;
    private final JPopupMenu treeMenu = new JPopupMenu();
    private final List<JMenuItem> selectionItems = new ArrayList<>();
    private final List<WorkspaceListener> listeners = new CopyOnWriteArrayList<>();
    private final Map<Path, EditorTab> open = new LinkedHashMap<>();
    private final Set<String> ignored = new HashSet<>(DEFAULT_IGNORED);
    private boolean statusBars = true;
    private boolean dark;
    private boolean hideTabExtensions;
    private final WorkspaceSearch search = new WorkspaceSearch(this);
    private long maxFileSize = 5L * 1024 * 1024;
    private final WorkspaceSymbols symbols = new WorkspaceSymbols(this);
    private final JLabel indexStatus = new JLabel(" ");
    private WorkspaceIndex index;
    private boolean indexEnabled = true;
    private long lastRescan;
    private Path root;
    private FileNode rootNode;

    private final Action saveAction = new AbstractAction("Save") {
        @Override
        public void actionPerformed(ActionEvent e) {
            saveSelected();
        }
    };
    private final Action saveAllAction = new AbstractAction("Save All") {
        @Override
        public void actionPerformed(ActionEvent e) {
            saveAll();
        }
    };
    private final Action closeTabAction = new AbstractAction("Close Tab") {
        @Override
        public void actionPerformed(ActionEvent e) {
            EditorTab t = selectedTab();
            if (t != null) {
                closeTab(t, false);
            }
        }
    };

    private final Action quickOpenAction = new AbstractAction("Quick Open...") {
        @Override
        public void actionPerformed(ActionEvent e) {
            showQuickOpen();
        }
    };
    private final Action findInFilesAction = new AbstractAction("Find in Files...") {
        @Override
        public void actionPerformed(ActionEvent e) {
            showFindInFiles();
        }
    };

    private final Action goToSymbolAction = new AbstractAction("Go to Symbol...") {
        @Override
        public void actionPerformed(ActionEvent e) {
            showGoToSymbol();
        }
    };

    /** An empty workspace; call {@link #setRoot} to show a folder. */
    public Workspace() {
        super(new BorderLayout());
        DefaultSyntaxKit.initKit();
        tree.setModel(model);
        tree.setRootVisible(true);
        tree.setShowsRootHandles(true);
        tree.addTreeWillExpandListener(new TreeWillExpandListener() {
            @Override
            public void treeWillExpand(TreeExpansionEvent e) {
                if (e.getPath().getLastPathComponent() instanceof FileNode n) {
                    load(n);
                }
            }

            @Override
            public void treeWillCollapse(TreeExpansionEvent e) {
            }
        });
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    openSelected();
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                popup(e);
            }

            private void popup(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    TreePath p = tree.getPathForLocation(e.getX(), e.getY());
                    if (p != null) {
                        tree.setSelectionPath(p);
                    }
                    boolean any = getSelectedPath() != null;
                    selectionItems.forEach(i -> i.setEnabled(any));
                    treeMenu.show(tree, e.getX(), e.getY());
                }
            }
        });
        tree.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "open-file");
        tree.getActionMap().put("open-file", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openSelected();
            }
        });
        tree.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), "refresh");
        tree.getActionMap().put("refresh", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                refresh();
            }
        });
        addTreeAction("Open", this::openQuietly);

        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        tabs.addChangeListener(e -> {
            EditorTab t = selectedTab();
            for (WorkspaceListener l : listeners) {
                l.selectedFileChanged(this, t == null ? null : t.path);
            }
        });

        JPanel right = new JPanel(new BorderLayout());
        right.add(tabs, BorderLayout.CENTER);
        right.add(search.resultsPanel(), BorderLayout.SOUTH);
        indexStatus.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        indexStatus.setFont(indexStatus.getFont().deriveFont(indexStatus.getFont().getSize2D() - 1f));
        JPanel left = new JPanel(new BorderLayout());
        left.add(new JScrollPane(tree), BorderLayout.CENTER);
        left.add(indexStatus, BorderLayout.SOUTH);
        split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setDividerLocation(260);
        split.setContinuousLayout(true);
        add(split, BorderLayout.CENTER);

        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                java.awt.Window w = SwingUtilities.getWindowAncestor(this);
                if (w != null && !java.util.Arrays.stream(w.getWindowFocusListeners()).anyMatch(l -> l instanceof DiskWatcher)) {
                    w.addWindowFocusListener(new DiskWatcher());
                }
            }
        });

        int mask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_S, mask), saveAction);
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_S, mask | KeyEvent.SHIFT_DOWN_MASK), saveAllAction);
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_F4, mask), closeTabAction);
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_P, mask), quickOpenAction);
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_T, mask), goToSymbolAction);
        goToSymbolAction.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_T, mask));
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_F, mask | KeyEvent.SHIFT_DOWN_MASK), findInFilesAction);
        quickOpenAction.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_P, mask));
        findInFilesAction.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_F, mask | KeyEvent.SHIFT_DOWN_MASK));
        saveAction.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_S, mask));
        saveAllAction.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_S, mask | KeyEvent.SHIFT_DOWN_MASK));
        closeTabAction.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_F4, mask));
    }

    /** Checks the open files when the window comes back into focus. */
    private final class DiskWatcher extends java.awt.event.WindowAdapter {
        @Override
        public void windowGainedFocus(java.awt.event.WindowEvent e) {
            SwingUtilities.invokeLater(Workspace.this::checkExternalChanges);
        }
    }

    public Workspace(Path root) {
        this();
        setRoot(root);
    }

    private void bind(KeyStroke ks, Action action) {
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(ks, action.getValue(Action.NAME));
        getActionMap().put(action.getValue(Action.NAME), action);
    }

    // ---- the folder

    public Path getRoot() {
        return root;
    }

    /** Shows another folder. Open tabs are left as they are. */
    public void setRoot(Path folder) {
        this.root = folder.toAbsolutePath().normalize();
        rootNode = new FileNode(root, true);
        model.setRoot(rootNode);
        load(rootNode);
        tree.expandPath(new TreePath(rootNode.getPath()));
        updateTabTitles();
        restartIndex();
    }

    /** Reads the folders again (after files changed on disk), keeping the expanded folders expanded. */
    public void refresh() {
        if (root == null) {
            return;
        }
        Set<Path> expanded = expandedFolders();
        rootNode = new FileNode(root, true);
        model.setRoot(rootNode);
        reload(rootNode, expanded);
        rescanIndex();
    }

    Set<Path> expandedFolders() {
        Set<Path> expanded = new LinkedHashSet<>();
        Enumeration<TreePath> en = tree.getExpandedDescendants(new TreePath(rootNode.getPath()));
        while (en != null && en.hasMoreElements()) {
            if (en.nextElement().getLastPathComponent() instanceof FileNode f) {
                expanded.add(f.path);
            }
        }
        return expanded;
    }

    void restoreExpandedFolders(Set<Path> expanded) {
        if (expanded.contains(root)) {
            reload(rootNode, expanded);
        } else {
            tree.collapsePath(new TreePath(rootNode.getPath()));
        }
    }

    private void reload(FileNode node, Set<Path> expanded) {
        load(node);
        tree.expandPath(new TreePath(node.getPath()));
        for (int i = 0; i < node.getChildCount(); i++) {
            if (node.getChildAt(i) instanceof FileNode c && c.getAllowsChildren() && expanded.contains(c.path)) {
                reload(c, expanded);
            }
        }
    }

    /** Names of files and folders left out of the tree (default: version control folders, node_modules, target...). */
    public void setIgnored(Collection<String> names) {
        ignored.clear();
        ignored.addAll(names);
        refresh();
        restartIndex();
    }

    public Set<String> getIgnored() {
        return Set.copyOf(ignored);
    }

    private void load(FileNode node) {
        if (node.loaded) {
            return;
        }
        node.loaded = true;
        node.removeAllChildren();
        List<Path> children;
        try (Stream<Path> s = Files.list(node.path)) {
            children = s.filter(p -> !ignored.contains(p.getFileName().toString()))
                    .sorted(Comparator.comparing((Path p) -> !Files.isDirectory(p))
                            .thenComparing(p -> p.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
                    .toList();
        } catch (IOException | UncheckedIOException ex) {
            children = List.of();
        }
        for (Path p : children) {
            boolean dir = Files.isDirectory(p);
            FileNode child = new FileNode(p, dir);
            if (dir) {
                child.add(new DefaultMutableTreeNode(PLACEHOLDER, false));    // so it can be expanded
            }
            node.add(child);
        }
        model.nodeStructureChanged(node);
    }

    /** The file or folder selected in the tree, or null. */
    public Path getSelectedPath() {
        return tree.getLastSelectedPathComponent() instanceof FileNode f ? f.path : null;
    }

    public JTree getTree() {
        return tree;
    }

    public JTabbedPane getTabs() {
        return tabs;
    }

    public JSplitPane getSplitPane() {
        return split;
    }

    /**
     * Adds an entry to the tree's context menu; the handler gets the selected file or folder (the entry is
     * disabled when nothing is selected).
     */
    public void addTreeAction(String name, Consumer<Path> handler) {
        JMenuItem item = new JMenuItem(name);
        item.addActionListener(e -> {
            Path p = getSelectedPath();
            if (p != null) {
                handler.accept(p);
            }
        });
        selectionItems.add(item);
        treeMenu.add(item);
    }

    /** The tree's context menu, for anything {@link #addTreeAction} does not cover (separators, sub menus...). */
    public JPopupMenu getTreeMenu() {
        return treeMenu;
    }

    // ---- the files

    public void setMaxFileSize(long bytes) {
        maxFileSize = bytes;
        restartIndex();
    }

    /**
     * Opens the file in a tab, or selects its tab if it is already open. Refuses (IOException with a readable
     * message) binary files, files that are not UTF-8, and files over {@link #setMaxFileSize}.
     */
    public JEditorPane openFile(Path file) throws IOException {
        Path key = file.toAbsolutePath().normalize();
        EditorTab tab = open.get(key);
        if (tab == null) {
            tab = new EditorTab(key, ContentTypes.forFile(key), maxFileSize, dark);
            tab.status.setVisible(statusBars);
            EditorTab created = tab;
            symbols.install(tab.editor);
            tab.documentReplaced = () -> listeners.forEach(l -> l.editorReplaced(this, key, created.editor));
            open.put(key, tab);
            tabs.addTab(null, tab.view);
            int index = tabs.indexOfComponent(tab.view);
            tabs.setTabComponentAt(index, header(tab));
            tabs.setToolTipTextAt(index, key.toString());
            updateTabTitles();
            for (WorkspaceListener l : listeners) {
                l.fileOpened(this, key, tab.editor);
            }
        }
        tabs.setSelectedComponent(tab.view);
        EditorTab shown = tab;
        SwingUtilities.invokeLater(() -> shown.editor.requestFocusInWindow());
        return tab.editor;
    }

    private void openSelected() {
        Path p = getSelectedPath();
        if (p != null) {
            openQuietly(p);
        }
    }

    private void openQuietly(Path p) {
        if (Files.isRegularFile(p)) {
            try {
                openFile(p);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Cannot open file", JOptionPane.WARNING_MESSAGE);
            }
        }
    }

    public List<Path> getOpenFiles() {
        return List.copyOf(open.keySet());
    }

    /** The editor of an open file, or null. */
    public JEditorPane getEditor(Path file) {
        EditorTab t = open.get(file.toAbsolutePath().normalize());
        return t == null ? null : t.editor;
    }

    public JEditorPane getSelectedEditor() {
        EditorTab t = selectedTab();
        return t == null ? null : t.editor;
    }

    public Path getSelectedFile() {
        EditorTab t = selectedTab();
        return t == null ? null : t.path;
    }

    public boolean isModified(Path file) {
        EditorTab t = open.get(file.toAbsolutePath().normalize());
        return t != null && t.isModified();
    }

    public boolean hasUnsavedChanges() {
        return open.values().stream().anyMatch(EditorTab::isModified);
    }

    private EditorTab selectedTab() {
        Component c = tabs.getSelectedComponent();
        for (EditorTab t : open.values()) {
            if (t.view == c) {
                return t;
            }
        }
        return null;
    }

    /** The status bar under the file's tab (to add your own items), or null if the file is not open. */
    public TabStatusBar getStatusBar(Path file) {
        EditorTab t = open.get(file.toAbsolutePath().normalize());
        return t == null ? null : t.status;
    }

    private boolean checking;
    private boolean trimOnSave;
    private boolean finalNewlineOnSave;

    /** Remove trailing spaces and tabs from every line when saving (off by default). */
    public void setTrimOnSave(boolean value) {
        trimOnSave = value;
    }

    /** End files with a newline when saving (off by default). */
    public void setFinalNewlineOnSave(boolean value) {
        finalNewlineOnSave = value;
    }

    /**
     * Looks for open files that changed on disk: unmodified ones are reloaded, modified ones ask whether to
     * reload. Called when the window gets the focus again and when a tab is selected; call it yourself if
     * you know files changed.
     */
    public void checkExternalChanges() {
        if (checking) {
            return;
        }
        checking = true;
        if (System.nanoTime() - lastRescan > 3_000_000_000L) {
            rescanIndex();
        }
        try {
            for (EditorTab t : List.copyOf(open.values())) {
                if (!open.containsValue(t) || !t.changedOnDisk()) {
                    continue;
                }
                try {
                    if (t.isModified()) {
                        int r = JOptionPane.showConfirmDialog(this, t.name() + " changed on disk, and you have unsaved "
                                + "changes.\nReload it and lose them?", "File changed", JOptionPane.YES_NO_OPTION,
                                JOptionPane.WARNING_MESSAGE);
                        if (r == JOptionPane.YES_OPTION) {
                            t.reload(maxFileSize);
                        } else {
                            t.ignoreDiskChange();
                        }
                    } else {
                        t.reload(maxFileSize);
                    }
                } catch (IOException ex) {
                    t.ignoreDiskChange();
                    JOptionPane.showMessageDialog(this, ex.getMessage(), "Cannot reload file", JOptionPane.WARNING_MESSAGE);
                }
            }
        } finally {
            checking = false;
        }
    }

    /** Dark or light editors, for the open files and the ones opened later. */
    public void setDark(boolean value) {
        dark = value;
        open.values().forEach(t -> t.setDark(value));
    }

    public boolean isDark() {
        return dark;
    }

    /** Ctrl+P: type part of a file name, pick, Enter. */
    public void showQuickOpen() {
        search.quickOpen();
    }

    /** Ctrl+Shift+F: asks for text (prefilled from the selection) and lists the matches below the tabs. */
    public void showFindInFiles() {
        search.prompt();
    }

    /**
     * Searches the files under the root (honoring {@link #setIgnored}; skipping binary, non-UTF-8 and large files;
     * unsaved text of open files is used) and shows the hits in the results list.
     */
    public void findInFiles(String text, boolean regex, boolean ignoreCase) {
        search.run(text, regex, ignoreCase);
    }

    /** Ctrl+T: type part of a symbol name from any indexed file, Enter goes there. */
    public void showGoToSymbol() {
        if (index != null) {
            search.symbolPicker(index, symbols);
        }
    }

    public Action getGoToSymbolAction() {
        return goToSymbolAction;
    }

    /**
     * The index of the declarations in the files under the root, or null when there is no root or indexing is off
     * ({@link #setIndexEnabled}). It builds in the background after {@link #setRoot}; its timings are logged
     * by the {@code jsyntaxpane.workspace.WorkspaceIndex} logger.
     */
    public WorkspaceIndex getIndex() {
        return index;
    }

    /**
     * Turns the index on (the default) or off. Without it F12 finds declarations of the current file only and
     * Ctrl+T does nothing; for a huge folder you may prefer that.
     */
    public void setIndexEnabled(boolean enabled) {
        indexEnabled = enabled;
        restartIndex();
    }

    private void restartIndex() {
        if (index != null) {
            index.close();
            index = null;
        }
        if (indexEnabled && root != null) {
            WorkspaceIndex.Options defaults = WorkspaceIndex.Options.defaults();
            index = new WorkspaceIndex(root, new WorkspaceIndex.Options(ignored, maxFileSize, defaults.maxFiles(),
                    defaults.threads()));
            index.setCache(WorkspaceIndex.cacheFromConfig());
            WorkspaceIndex mine = index;
            index.addListener(stats -> SwingUtilities.invokeLater(() -> showIndexStatus(mine, stats)));
            index.start();
        }
        indexStatus.setText(index == null ? " " : "Indexing ...");
    }

    private void rescanIndex() {
        lastRescan = System.nanoTime();
        if (index != null) {
            index.rescan();
        }
    }

    private void showIndexStatus(WorkspaceIndex source, WorkspaceIndex.Stats stats) {
        if (source != index) {
            return;
        }
        indexStatus.setText(stats.running() && stats.total() > 0
                ? String.format("Indexing %,d / %,d files ...", stats.done(), stats.total())
                : stats.running() ? "Indexing ..."
                : String.format("%,d files, %,d symbols", stats.files(), stats.symbols()));
        indexStatus.setToolTipText(source.report().isEmpty() ? null : "<html>" + source.report()
                .replace("&", "&amp;").replace("<", "&lt;").replace("; ", ";<br>") + "</html>");
    }

    /** Lists the usages of a name in the results panel; the text of open files is given, the rest read from disk. */
    void findUsages(String name, String contentType, Map<Path, String> unsaved) {
        if (index != null) {
            search.usages(index, name, contentType, unsaved);
        }
    }

    /** Stops the background indexing. Call it when the workspace is discarded; it is also fine not to. */
    public void dispose() {
        indexEnabled = false;
        restartIndex();
    }

    public Action getQuickOpenAction() {
        return quickOpenAction;
    }

    public Action getFindInFilesAction() {
        return findInFilesAction;
    }

    /** The hits listed so far by {@link #findInFiles}. */
    public List<SearchHit> searchHits() {
        return search.hits();
    }

    long maxFileSize() {
        return maxFileSize;
    }

    Set<String> ignoredNames() {
        return ignored;
    }

    Map<Path, EditorTab> openTabs() {
        return open;
    }

    /** Shows or hides the status bars of all tabs, present and future (shown by default). */
    public void setStatusBarsVisible(boolean visible) {
        statusBars = visible;
        open.values().forEach(t -> t.status.setVisible(visible));
    }

    /** Saves the selected tab; false (after telling the user) if that failed. */
    public boolean saveSelected() {
        EditorTab t = selectedTab();
        return t == null || save(t);
    }

    /** Saves every changed file; false if one could not be saved. */
    public boolean saveAll() {
        boolean ok = true;
        for (EditorTab t : new ArrayList<>(open.values())) {
            if (t.isModified()) {
                ok &= save(t);
            }
        }
        return ok;
    }

    private boolean save(EditorTab t) {
        if (trimOnSave || finalNewlineOnSave) {
            jsyntaxpane.actions.TextEdits.cleanUp(t.editor.getDocument(), trimOnSave, finalNewlineOnSave);
        }
        try {
            t.save();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Cannot save " + t.name() + ": " + ex.getMessage(), "Save failed",
                    JOptionPane.ERROR_MESSAGE);
            return false;
        }
        if (index != null) {
            index.refresh(t.path);
        }
        for (WorkspaceListener l : listeners) {
            l.fileSaved(this, t.path);
        }
        return true;
    }

    /** Closes the file's tab, asking first if it has unsaved changes; false if the user cancelled. */
    public boolean closeFile(Path file) {
        return closeFile(file, false);
    }

    /** Closes the file's tab; with {@code discardChanges} nothing is asked and unsaved changes are lost. */
    public boolean closeFile(Path file, boolean discardChanges) {
        EditorTab t = open.get(file.toAbsolutePath().normalize());
        return t == null || closeTab(t, discardChanges);
    }

    /** Closes every tab (asking about unsaved changes); false if the user cancelled, leaving the rest open. */
    public boolean closeAll() {
        for (EditorTab t : new ArrayList<>(open.values())) {
            tabs.setSelectedComponent(t.view);
            if (!closeTab(t, false)) {
                return false;
            }
        }
        return true;
    }

    private boolean closeTab(EditorTab t, boolean discard) {
        if (t.isModified() && !discard) {
            int answer = JOptionPane.showOptionDialog(this, "Save changes to " + t.name() + "?", "Unsaved changes",
                    JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                    new String[] {"Save", "Don't Save", "Cancel"}, "Save");
            if (answer == 0) {
                if (!save(t)) {
                    return false;
                }
            } else if (answer != 1) {
                return false;
            }
        }
        open.remove(t.path);
        tabs.remove(t.view);
        updateTabTitles();
        for (WorkspaceListener l : listeners) {
            l.fileClosed(this, t.path);
        }
        return true;
    }

    public Action getSaveAction() {
        return saveAction;
    }

    public Action getSaveAllAction() {
        return saveAllAction;
    }

    public Action getCloseTabAction() {
        return closeTabAction;
    }

    public void addWorkspaceListener(WorkspaceListener l) {
        listeners.add(l);
    }

    public void removeWorkspaceListener(WorkspaceListener l) {
        listeners.remove(l);
    }

    void setHideTabExtensions(boolean hide) {
        hideTabExtensions = hide;
        if (hide) {
            updateTabTitles();
        } else {
            open.values().forEach(tab -> tab.setDisplayName(tab.name()));
        }
    }

    private static String withoutExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && dot < name.length() - 1 ? name.substring(0, dot) : name;
    }

    private void updateTabTitles() {
        if (!hideTabExtensions) return;
        Map<String, Integer> shortNames = new HashMap<>();
        for (EditorTab tab : open.values()) {
            shortNames.merge(withoutExtension(tab.name()), 1, Integer::sum);
        }
        Map<EditorTab, String> labels = new HashMap<>();
        Map<String, Integer> labelCounts = new HashMap<>();
        for (EditorTab tab : open.values()) {
            String shortened = withoutExtension(tab.name());
            String label = shortNames.get(shortened) > 1 ? tab.name() : shortened;
            labels.put(tab, label);
            labelCounts.merge(label, 1, Integer::sum);
        }
        labels.forEach((tab, label) -> {
            if (labelCounts.get(label) > 1) {
                label = root != null && tab.path.startsWith(root) ? root.relativize(tab.path).toString()
                        : tab.path.toString();
            }
            tab.setDisplayName(label);
        });
    }

    /** The tab header: the title (with a * when changed) and a close button. */
    private Component header(EditorTab t) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        p.setOpaque(false);
        p.setToolTipText(t.path.toString());
        JLabel title = new JLabel();
        title.setToolTipText(t.path.toString());
        t.setTitleLabel(title);
        JButton close = new JButton("\u00d7");
        close.setToolTipText("Close (Ctrl+F4)");
        close.setFocusable(false);
        close.setBorderPainted(false);
        close.setContentAreaFilled(false);
        close.setMargin(new java.awt.Insets(0, 2, 0, 2));
        close.setFont(close.getFont().deriveFont(java.awt.Font.BOLD, close.getFont().getSize2D() + 2));
        close.addActionListener(e -> closeTab(t, false));
        MouseAdapter forward = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isMiddleMouseButton(e)) {
                    closeTab(t, false);
                } else {
                    tabs.dispatchEvent(SwingUtilities.convertMouseEvent(e.getComponent(), e, tabs));
                }
            }
        };
        p.addMouseListener(forward);
        title.addMouseListener(forward);
        p.add(title);
        p.add(close);
        return p;
    }

    /** A file or folder in the tree. */
    private static final class FileNode extends DefaultMutableTreeNode {
        final Path path;
        boolean loaded;

        FileNode(Path path, boolean directory) {
            super(path, directory);
            this.path = path;
        }

        @Override
        public boolean isLeaf() {
            return !getAllowsChildren();
        }

        @Override
        public String toString() {
            Path n = path.getFileName();
            return n == null ? path.toString() : n.toString();
        }
    }
}
