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
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Stream;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Quick open (Ctrl+P) and find in files (Ctrl+Shift+F) of a {@link Workspace}. */
final class WorkspaceSearch {

    private static final int MAX_FILES = 50_000;
    private static final int MAX_HITS = 2_000;
    private static final int MAX_LISTED = 200;

    private final Workspace ws;
    private final JPanel results = new JPanel(new BorderLayout());
    private final DefaultListModel<SearchHit> hits = new DefaultListModel<>();
    private final JList<SearchHit> hitList = new JList<>(hits);
    private final JLabel summary = new JLabel(" ");
    private SwingWorker<?, ?> running;
    private JPanel overlay;

    WorkspaceSearch(Workspace ws) {
        this.ws = ws;
        hitList.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean f) {
                super.getListCellRendererComponent(l, v, i, sel, f);
                if (v instanceof SearchHit h) {
                    setText(relative(h.file()) + ":" + h.line() + "   " + h.text().strip());
                }
                return this;
            }
        });
        hitList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    jump();
                }
            }
        });
        hitList.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    jump();
                } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    results.setVisible(false);
                }
            }
        });
        JButton close = new JButton("\u00d7");
        close.setBorderPainted(false);
        close.setContentAreaFilled(false);
        close.setFocusable(false);
        close.addActionListener(e -> {
            cancel();
            results.setVisible(false);
            ws.revalidate();
        });
        JPanel head = new JPanel(new BorderLayout());
        head.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 2));
        head.add(summary, BorderLayout.CENTER);
        head.add(close, BorderLayout.EAST);
        JScrollPane scroll = new JScrollPane(hitList);
        scroll.setPreferredSize(new Dimension(100, 170));
        results.add(head, BorderLayout.NORTH);
        results.add(scroll, BorderLayout.CENTER);
        results.setVisible(false);
    }

    JComponent resultsPanel() {
        return results;
    }

    private String relative(Path p) {
        Path root = ws.getRoot();
        return root != null && p.startsWith(root) ? root.relativize(p).toString() : p.toString();
    }

    private void cancel() {
        if (running != null) {
            running.cancel(true);
            running = null;
        }
    }

    // ---- find in files

    void prompt() {
        if (ws.getRoot() == null) {
            return;
        }
        JTextField field = new JTextField(30);
        JEditorPane ed = ws.getSelectedEditor();
        if (ed != null && ed.getSelectedText() != null && !ed.getSelectedText().contains("\n")) {
            field.setText(ed.getSelectedText());
        }
        JCheckBox regex = new JCheckBox("Regular expression");
        JCheckBox ignoreCase = new JCheckBox("Ignore case", true);
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.add(new JLabel("Find in " + ws.getRoot().getFileName()), BorderLayout.NORTH);
        p.add(field, BorderLayout.CENTER);
        JPanel opts = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        opts.add(regex);
        opts.add(javax.swing.Box.createHorizontalStrut(12));
        opts.add(ignoreCase);
        p.add(opts, BorderLayout.SOUTH);
        field.addAncestorListener(new javax.swing.event.AncestorListener() {
            @Override public void ancestorAdded(javax.swing.event.AncestorEvent e) {
                SwingUtilities.invokeLater(() -> { field.requestFocusInWindow(); field.selectAll(); });
            }
            @Override public void ancestorRemoved(javax.swing.event.AncestorEvent e) { }
            @Override public void ancestorMoved(javax.swing.event.AncestorEvent e) { }
        });
        if (JOptionPane.showConfirmDialog(ws, p, "Find in Files", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION && !field.getText().isEmpty()) {
            run(field.getText(), regex.isSelected(), ignoreCase.isSelected());
        }
    }

    void run(String text, boolean regex, boolean ignoreCase) {
        cancel();
        Pattern pattern;
        try {
            pattern = Pattern.compile(regex ? text : Pattern.quote(text), ignoreCase ? Pattern.CASE_INSENSITIVE
                    | Pattern.UNICODE_CASE : 0);
        } catch (PatternSyntaxException ex) {
            JOptionPane.showMessageDialog(ws, ex.getDescription(), "Bad regular expression", JOptionPane.WARNING_MESSAGE);
            return;
        }
        // unsaved text of open files, read here on the EDT
        Map<Path, String> unsaved = new java.util.HashMap<>();
        ws.openTabs().forEach((path, tab) -> {
            if (tab.isModified()) {
                unsaved.put(path, tab.editor.getText());
            }
        });
        hits.clear();
        summary.setText("Searching for \"" + text + "\" ...");
        results.setVisible(true);
        ws.revalidate();
        long max = ws.maxFileSize();
        Path root = ws.getRoot();
        List<Path> files = listFiles();
        SwingWorker<Void, SearchHit> worker = new SwingWorker<>() {
            int count;

            @Override
            protected Void doInBackground() {
                for (Path f : files) {
                    if (isCancelled() || count >= MAX_HITS) {
                        break;
                    }
                    String content = unsaved.get(f);
                    if (content == null) {
                        try {
                            content = TextFiles.read(f, max);
                        } catch (IOException | UncheckedIOException ex) {
                            continue;
                        }
                    }
                    scan(f, content, pattern);
                }
                return null;
            }

            private void scan(Path f, String content, Pattern pattern) {
                int line = 1;
                int start = 0;
                int length = content.length();
                while (start <= length && count < MAX_HITS && !isCancelled()) {
                    int end = content.indexOf('\n', start);
                    if (end < 0) {
                        end = length;
                    }
                    String text = content.substring(start, end);
                    if (text.endsWith("\r")) {
                        text = text.substring(0, text.length() - 1);
                    }
                    Matcher m = pattern.matcher(text);
                    if (m.find() && m.end() > m.start()) {
                        count++;
                        publish(new SearchHit(f, line, m.start(), m.end() - m.start(), text));
                    }
                    start = end + 1;
                    line++;
                }
            }

            @Override
            protected void process(List<SearchHit> chunk) {
                chunk.forEach(hits::addElement);
                summary.setText(hits.size() + " matches so far ...");
            }

            @Override
            protected void done() {
                int n = hits.size();
                summary.setText(isCancelled() ? "Cancelled" : n >= MAX_HITS ? "First " + n + " matches (refine the search)"
                        : n + (n == 1 ? " match" : " matches") + " for \"" + text + "\" in " + root.getFileName());
            }
        };
        running = worker;
        worker.execute();
    }

    /** Lists where the index finds the name used, in the results panel, searching in the background. */
    void usages(WorkspaceIndex index, String name, String contentType, Map<Path, String> unsaved) {
        cancel();
        hits.clear();
        summary.setText("Finding usages of \"" + name + "\" ...");
        results.setVisible(true);
        ws.revalidate();
        boolean indexing = index.stats().running();
        SwingWorker<Void, SearchHit> worker = new SwingWorker<>() {
            int count;

            @Override
            protected Void doInBackground() {
                index.usages(name, contentType, unsaved, h -> {
                    publish(h);
                    return ++count < MAX_HITS && !isCancelled();
                });
                return null;
            }

            @Override
            protected void process(List<SearchHit> chunk) {
                chunk.forEach(hits::addElement);
                summary.setText(hits.size() + " usages so far ...");
            }

            @Override
            protected void done() {
                int n = hits.size();
                long files = java.util.stream.IntStream.range(0, n).mapToObj(i -> hits.get(i).file()).distinct().count();
                summary.setText(isCancelled() ? "Cancelled" : n + (n == 1 ? " usage" : " usages") + " of \"" + name
                        + "\" in " + files + (files == 1 ? " file" : " files")
                        + (indexing ? " (the index is still being built: more may follow)" : ""));
            }
        };
        running = worker;
        worker.execute();
    }

    /** The hits found so far. */
    List<SearchHit> hits() {
        List<SearchHit> out = new ArrayList<>();
        for (int i = 0; i < hits.size(); i++) {
            out.add(hits.get(i));
        }
        return out;
    }

    boolean isRunning() {
        return running != null && !running.isDone();
    }

    private void jump() {
        SearchHit h = hitList.getSelectedValue();
        if (h == null) {
            return;
        }
        try {
            JEditorPane from = ws.getSelectedEditor();
            if (from != null) {
                jsyntaxpane.components.Navigation.remember(from);
            }
            JEditorPane ed = ws.openFile(h.file());
            jumpTo(ed, h);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(ws, ex.getMessage(), "Cannot open file", JOptionPane.WARNING_MESSAGE);
        }
    }

    private static void jumpTo(JEditorPane ed, SearchHit h) {
        javax.swing.text.Element root = ed.getDocument().getDefaultRootElement();
        int idx = Math.min(h.line(), root.getElementCount()) - 1;
        int start = root.getElement(idx).getStartOffset() + h.column();
        int end = Math.min(start + h.length(), ed.getDocument().getLength());
        ed.setCaretPosition(start);
        ed.moveCaretPosition(end);
        ed.requestFocusInWindow();
    }

    // ---- files

    /** The files under the root, ignored folders left out. */
    List<Path> listFiles() {
        List<Path> out = new ArrayList<>();
        Path root = ws.getRoot();
        if (root != null) {
            walk(root, out);
        }
        return out;
    }

    private void walk(Path dir, List<Path> out) {
        List<Path> children;
        try (Stream<Path> s = Files.list(dir)) {
            children = s.filter(p -> !ws.ignoredNames().contains(p.getFileName().toString())).sorted().toList();
        } catch (IOException | UncheckedIOException ex) {
            return;
        }
        for (Path c : children) {
            if (out.size() >= MAX_FILES) {
                return;
            }
            if (Files.isDirectory(c)) {
                if (!Files.isSymbolicLink(c)) {
                    walk(c, out);
                }
            } else if (Files.isRegularFile(c)) {
                out.add(c);
            }
        }
    }

    // ---- quick open

    /** Score of the query against a path, or -1: name hits beat path hits, prefix and word starts beat scattered letters. */
    static int score(String query, String relative) {
        String q = query.toLowerCase(Locale.ROOT);
        String path = relative.toLowerCase(Locale.ROOT);
        int slash = path.lastIndexOf('/');
        String name = path.substring(slash + 1);
        if (q.isEmpty()) {
            return 0;
        }
        if (name.startsWith(q)) {
            return 1000 - name.length();
        }
        int at = name.indexOf(q);
        if (at >= 0) {
            return 800 - at - name.length();
        }
        at = path.indexOf(q);
        if (at >= 0) {
            return 500 - path.length() / 4;
        }
        int pos = 0;
        for (int i = 0; i < q.length(); i++) {
            pos = name.indexOf(q.charAt(i), pos);
            if (pos < 0) {
                return -1;
            }
            pos++;
        }
        return 200 - name.length();
    }

    static List<Path> rank(List<Path> files, Path root, String query) {
        record Scored(Path path, int score) { }
        List<Scored> scored = new ArrayList<>();
        for (Path f : files) {
            String rel = (root != null && f.startsWith(root) ? root.relativize(f) : f).toString().replace('\\', '/');
            int s = score(query, rel);
            if (s >= 0) {
                scored.add(new Scored(f, s));
            }
        }
        scored.sort((a, b) -> b.score != a.score ? Integer.compare(b.score, a.score)
                : a.path.toString().compareTo(b.path.toString()));
        return scored.stream().limit(MAX_LISTED).map(Scored::path).toList();
    }

    void quickOpen() {
        if (ws.getRoot() == null) {
            return;
        }
        List<Path> files = listFiles();
        picker(query -> rank(files, ws.getRoot(), query),
                p -> p.getFileName() + "    " + relative(p.getParent() == null ? p : p.getParent()),
                p -> {
                    try {
                        ws.openFile(p);
                    } catch (IOException ex) {
                        JOptionPane.showMessageDialog(ws, ex.getMessage(), "Cannot open file",
                                JOptionPane.WARNING_MESSAGE);
                    }
                });
    }

    /** Ctrl+T: type part of a symbol name; the current file's symbols are listed until you type. */
    void symbolPicker(WorkspaceIndex index, WorkspaceSymbols symbols) {
        Path current = ws.getSelectedFile();
        picker(query -> {
            if (!query.isEmpty()) {
                return index.search(query, MAX_LISTED);
            }
            return current == null ? List.<Symbol>of() : index.symbolsIn(current);
        }, s -> {
            String where = relative(s.file()) + ":" + s.line();
            return (s.container().isEmpty() ? s.name() : s.container() + "." + s.name()) + "    "
                    + s.kind().grammarName() + "    " + where;
        }, s -> {
            int[] at = symbols.locate(s);
            symbols.open(ws.getSelectedEditor(), s.file(), at[0], at[1]);
        });
    }

    /** A box over the workspace: a text field filters a list, Enter or double-click accepts. */
    private <T> void picker(java.util.function.Function<String, List<T>> source,
            java.util.function.Function<T, String> label, java.util.function.Consumer<T> accept) {
        if (overlay != null || ws.getRootPane() == null) {
            return;
        }
        JTextField field = new JTextField();
        DefaultListModel<T> model = new DefaultListModel<>();
        JList<T> list = new JList<>(model);
        list.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean f) {
                super.getListCellRendererComponent(l, v, i, sel, f);
                @SuppressWarnings("unchecked")
                T item = (T) v;
                setText(label.apply(item));
                return this;
            }
        });
        Runnable refill = () -> {
            model.clear();
            source.apply(field.getText().trim()).forEach(model::addElement);
            if (!model.isEmpty()) {
                list.setSelectedIndex(0);
            }
        };
        refill.run();
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { refill.run(); }
            @Override public void removeUpdate(DocumentEvent e) { refill.run(); }
            @Override public void changedUpdate(DocumentEvent e) { }
        });
        Runnable acceptSelected = () -> {
            T item = list.getSelectedValue();
            closeOverlay();
            if (item != null) {
                accept.accept(item);
            }
        };
        field.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                int i = list.getSelectedIndex();
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_DOWN -> select(list, Math.min(i + 1, model.size() - 1));
                    case KeyEvent.VK_UP -> select(list, Math.max(i - 1, 0));
                    case KeyEvent.VK_ENTER -> acceptSelected.run();
                    case KeyEvent.VK_ESCAPE -> closeOverlay();
                    default -> { return; }
                }
                e.consume();
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    acceptSelected.run();
                }
            }
        });
        field.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                if (!e.isTemporary()) {
                    SwingUtilities.invokeLater(WorkspaceSearch.this::closeOverlay);
                }
            }
        });
        overlay = new JPanel(new BorderLayout());
        overlay.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(
                UIManager.getColor("Component.borderColor") != null ? UIManager.getColor("Component.borderColor")
                        : java.awt.Color.GRAY), BorderFactory.createEmptyBorder(4, 4, 4, 4)));
        overlay.add(field, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(list);
        sp.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        overlay.add(sp, BorderLayout.CENTER);
        JLayeredPane layers = ws.getRootPane().getLayeredPane();
        int w = Math.min(560, layers.getWidth() - 20);
        int h = Math.min(300, layers.getHeight() - 20);
        overlay.setBounds((layers.getWidth() - w) / 2, 10, w, h);
        layers.add(overlay, JLayeredPane.POPUP_LAYER);
        layers.repaint();
        field.requestFocusInWindow();
    }

    private static void select(JList<?> list, int i) {
        if (i >= 0) {
            list.setSelectedIndex(i);
            list.ensureIndexIsVisible(i);
        }
    }

    private void closeOverlay() {
        if (overlay != null) {
            JPanel o = overlay;
            overlay = null;
            java.awt.Container parent = o.getParent();
            if (parent != null) {
                parent.remove(o);
                parent.repaint();
            }
            JEditorPane ed = ws.getSelectedEditor();
            if (ed != null) {
                ed.requestFocusInWindow();
            }
        }
    }
}
