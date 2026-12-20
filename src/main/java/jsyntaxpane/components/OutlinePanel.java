/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.Timer;
import javax.swing.event.CaretEvent;
import javax.swing.event.CaretListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.outline.Outline;
import jsyntaxpane.outline.OutlineKind;
import jsyntaxpane.outline.OutlineNode;

/**
 * A tree of the declarations of an editor's document (see {@link SyntaxDocument#getOutline()}). It follows
 * edits and the caret and moves the caret to an entry when you pick it, so it can be docked anywhere
 * ({@code add(new OutlinePanel(editor), BorderLayout.WEST)}) or shown in a popup, as the
 * {@code show-outline} action does.
 *
 * <p>Fields, constants and variables are hidden until their toggle is on; the filter field keeps the entries
 * whose name contains the text (and their parents). Call {@link #dispose()} when the panel is no longer
 * needed so it stops listening to the editor.
 */
public class OutlinePanel extends JPanel {
    /** The groups of entries that can be switched on and off; the others are always shown. */
    public enum Group {
        FIELDS("Fields", EnumSet.of(OutlineKind.FIELD, OutlineKind.PROPERTY)),
        CONSTANTS("Constants", EnumSet.of(OutlineKind.CONSTANT, OutlineKind.ENUM_CONSTANT)),
        VARIABLES("Variables", EnumSet.of(OutlineKind.VARIABLE));

        private final String label;
        private final Set<OutlineKind> kinds;

        Group(String label, Set<OutlineKind> kinds) {
            this.label = label;
            this.kinds = kinds;
        }
    }

    private final JEditorPane target;
    private final JTree tree = new JTree();
    private final JLabel status = new JLabel(" ");
    private final JTextField filterField = new JTextField();
    private final Set<Group> shown = EnumSet.noneOf(Group.class);
    private final java.util.Map<Group, JCheckBox> boxes = new java.util.EnumMap<>(Group.class);
    private final Timer rebuild;
    private final Timer follow;
    private final DocumentListener documentListener;
    private final CaretListener caretListener;
    private final java.beans.PropertyChangeListener documentChange;
    private SyntaxDocument bound;
    private boolean adjusting;
    private boolean navigateOnSelect = true;
    private Runnable onNavigate;
    private String filter = "";

    public OutlinePanel(JEditorPane target) {
        super(new BorderLayout());
        this.target = target;
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setCellRenderer(new Renderer());
        tree.addTreeSelectionListener(e -> {
            if (navigateOnSelect && !adjusting) {
                navigate();
            }
        });
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (!navigateOnSelect && e.getClickCount() == 2) {
                    navigate();
                }
            }
        });
        tree.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    navigate();
                }
            }
        });

        JPanel top = new JPanel(new BorderLayout());
        JPanel toggles = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        for (Group group : Group.values()) {
            JCheckBox box = new JCheckBox(group.label);
            box.setFocusable(false);
            box.addActionListener(e -> setShown(group, box.isSelected()));
            boxes.put(group, box);
            toggles.add(box);
        }
        top.add(toggles, BorderLayout.NORTH);
        filterField.putClientProperty("JTextField.placeholderText", "Filter");
        filterField.setToolTipText("Show only entries whose name contains this text");
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { setFilter(filterField.getText()); }
            public void removeUpdate(DocumentEvent e) { setFilter(filterField.getText()); }
            public void changedUpdate(DocumentEvent e) { }
        });
        filterField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                int code = e.getKeyCode();
                if (code == KeyEvent.VK_DOWN || code == KeyEvent.VK_UP) {
                    int rows = tree.getRowCount();
                    if (rows > 0) {
                        int row = tree.getLeadSelectionRow() + (code == KeyEvent.VK_DOWN ? 1 : -1);
                        tree.setSelectionRow(Math.max(0, Math.min(rows - 1, row)));
                        tree.scrollRowToVisible(tree.getLeadSelectionRow());
                    }
                    e.consume();
                } else if (code == KeyEvent.VK_ENTER) {
                    navigate();
                    e.consume();
                }
            }
        });
        top.add(filterField, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);
        add(new JScrollPane(tree), BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);

        rebuild = new Timer(300, e -> refresh());
        rebuild.setRepeats(false);
        follow = new Timer(120, e -> followCaret());
        follow.setRepeats(false);
        documentListener = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { rebuild.restart(); }
            public void removeUpdate(DocumentEvent e) { rebuild.restart(); }
            public void changedUpdate(DocumentEvent e) { }
        };
        documentChange = e -> bind();
        caretListener = new CaretListener() {
            @Override
            public void caretUpdate(CaretEvent e) {
                if (!adjusting) {
                    follow.restart();
                }
            }
        };
        target.addPropertyChangeListener("document", documentChange);
        target.addCaretListener(caretListener);
        bind();
    }

    /** The tree, for applications that want to style it or listen to it. */
    public JTree getTree() {
        return tree;
    }

    /** The filter text field, for a popup that wants to focus it. */
    public JTextField getFilterField() {
        return filterField;
    }

    /**
     * Whether selecting an entry moves the caret at once (the default, for a docked panel). A popup turns
     * this off: Enter or a double click then moves the caret and runs the {@link #setOnNavigate} action.
     */
    public void setNavigateOnSelect(boolean value) {
        navigateOnSelect = value;
    }

    /** An action run after the caret was moved to an entry, for example to close a popup. */
    public void setOnNavigate(Runnable action) {
        onNavigate = action;
    }

    /** Shows or hides a group of entries. */
    public void setShown(Group group, boolean show) {
        if (show ? shown.add(group) : shown.remove(group)) {
            boxes.get(group).setSelected(show);
            refresh();
        }
    }

    /** Keeps the entries whose name contains the text, ignoring case, and their parents; blank shows all. */
    public void setFilter(String text) {
        String normalized = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        if (!normalized.equals(filter)) {
            filter = normalized;
            refresh();
        }
    }

    /** Follows the target's current document. */
    private void bind() {
        if (bound != null) {
            bound.removeDocumentListener(documentListener);
            bound = null;
        }
        Document document = target.getDocument();
        if (document instanceof SyntaxDocument syntax) {
            bound = syntax;
            syntax.addDocumentListener(documentListener);
        }
        refresh();
    }

    /** Rebuilds the tree from the document's outline. */
    public void refresh() {
        if (bound == null) {
            show("(this editor has no syntax document)");
            return;
        }
        long started = System.nanoTime();
        Outline outline = bound.getOutline();
        long micros = (System.nanoTime() - started) / 1000;
        if (!outline.supported()) {
            show("(no outline for " + target.getContentType() + ")");
            return;
        }
        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        int[] count = {0};
        add(root, outline.roots(), count);
        adjusting = true;
        try {
            tree.setRootVisible(false);
            tree.setModel(new DefaultTreeModel(root));
            for (int row = 0; row < tree.getRowCount(); row++) {
                tree.expandRow(row);
            }
        } finally {
            adjusting = false;
        }
        status.setText(count[0] + " entries" + (filter.isEmpty() ? "" : " match") + ", built in " + micros + " \u00b5s");
        followCaret();
    }

    private boolean hidden(OutlineKind kind) {
        for (Group group : Group.values()) {
            if (group.kinds.contains(kind)) {
                return !shown.contains(group);
            }
        }
        return false;
    }

    private void show(String message) {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode(message);
        adjusting = true;
        try {
            tree.setModel(new DefaultTreeModel(root));
            tree.setRootVisible(true);
        } finally {
            adjusting = false;
        }
        status.setText(" ");
    }

    /** Adds the visible nodes; returns true if any was added (a parent of a match is kept). */
    private boolean add(DefaultMutableTreeNode parent, List<OutlineNode> nodes, int[] count) {
        boolean any = false;
        for (OutlineNode node : nodes) {
            if (hidden(node.kind())) {
                continue;
            }
            DefaultMutableTreeNode child = new DefaultMutableTreeNode(node);
            int before = count[0];
            count[0]++;
            boolean inside = add(child, node.children(), count);
            boolean matches = filter.isEmpty() || node.name().toLowerCase(Locale.ROOT).contains(filter);
            if (matches || inside) {
                parent.add(child);
                any = true;
            } else {
                count[0] = before;
            }
        }
        return any;
    }

    /** Selects the innermost entry around the caret, without moving the caret. */
    public void followCaret() {
        if (bound == null || !(tree.getModel().getRoot() instanceof DefaultMutableTreeNode root)) {
            return;
        }
        List<OutlineNode> path = bound.getOutline().pathAt(target.getCaretPosition());
        List<Object> nodes = new ArrayList<>();
        nodes.add(root);
        DefaultMutableTreeNode at = root;
        for (OutlineNode wanted : path) {
            DefaultMutableTreeNode next = null;
            for (Enumeration<?> e = at.children(); e.hasMoreElements();) {
                DefaultMutableTreeNode candidate = (DefaultMutableTreeNode) e.nextElement();
                if (candidate.getUserObject() == wanted) {
                    next = candidate;
                    break;
                }
            }
            if (next == null) {
                break; // a hidden entry, or the tree is older than the outline: select the deepest shown one
            }
            nodes.add(next);
            at = next;
        }
        adjusting = true;
        try {
            if (nodes.size() == 1) {
                tree.clearSelection();
            } else {
                TreePath treePath = new TreePath(nodes.toArray());
                tree.setSelectionPath(treePath);
                tree.scrollPathToVisible(treePath);
            }
        } finally {
            adjusting = false;
        }
    }

    /** Moves the caret to the selected entry. */
    private void navigate() {
        TreePath selected = tree.getSelectionPath();
        if (selected != null && selected.getLastPathComponent() instanceof DefaultMutableTreeNode node
                && node.getUserObject() instanceof OutlineNode outlineNode) {
            goTo(outlineNode);
            if (onNavigate != null) {
                onNavigate.run();
            }
        }
    }

    private void goTo(OutlineNode node) {
        adjusting = true;
        try {
            int length = target.getDocument().getLength();
            target.setCaretPosition(Math.min(node.nameStart(), length));
            target.moveCaretPosition(Math.min(node.nameEnd(), length));
            java.awt.geom.Rectangle2D view = target.modelToView2D(node.nameStart());
            if (view != null) { // null while the editor is not laid out
                target.scrollRectToVisible(view.getBounds());
            }
            if (navigateOnSelect) {
                target.requestFocusInWindow();
            }
        } catch (BadLocationException ex) {
            status.setText(ex.getMessage());
        } finally {
            adjusting = false;
        }
    }

    /** Stops listening to the editor. */
    public void dispose() {
        if (bound != null) {
            bound.removeDocumentListener(documentListener);
            bound = null;
        }
        target.removePropertyChangeListener("document", documentChange);
        target.removeCaretListener(caretListener);
        rebuild.stop();
        follow.stop();
    }

    /** A small round badge with a letter per kind: blue types, green functions, orange data. */
    private record Badge(String letter, Color color) implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.fillOval(x, y, 14, 14);
            g2.setColor(Color.WHITE);
            g2.setFont(g2.getFont().deriveFont(Font.BOLD, 10f));
            int width = g2.getFontMetrics().stringWidth(letter);
            g2.drawString(letter, x + (14 - width) / 2, y + 11);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 16;
        }

        @Override
        public int getIconHeight() {
            return 14;
        }
    }

    private static final class Renderer extends DefaultTreeCellRenderer {
        private static final Color TYPE = new Color(0x2674c4);
        private static final Color FUNCTION = new Color(0x3a9a4f);
        private static final Color DATA = new Color(0xd57012);

        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
                boolean leaf, int row, boolean hasFocus) {
            super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus);
            if (value instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof OutlineNode outline) {
                setText(outline.name());
                setToolTipText(outline.kind().grammarName());
                OutlineKind kind = outline.kind();
                setIcon(new Badge(letter(kind), kind.container() ? TYPE
                        : kind.ordinal() >= OutlineKind.FUNCTION.ordinal() && kind.ordinal() <= OutlineKind.CONSTRUCTOR.ordinal()
                        ? FUNCTION : DATA));
            }
            return this;
        }

        private static String letter(OutlineKind kind) {
            return switch (kind) {
                case CLASS -> "C";
                case INTERFACE -> "I";
                case ENUM -> "E";
                case STRUCT -> "S";
                case RECORD -> "R";
                case TRAIT -> "T";
                case MODULE -> "M";
                case ANNOTATION -> "@";
                case IMPL -> "P";
                case FUNCTION -> "F";
                case METHOD -> "m";
                case CONSTRUCTOR -> "c";
                case FIELD -> "f";
                case CONSTANT -> "k";
                case VARIABLE -> "v";
                case PROPERTY -> "p";
                case ENUM_CONSTANT -> "e";
                case HEADING -> "#";
                case SECTION -> "s";
                case KEY -> "y";
                case ALIAS -> "a";
            };
        }
    }
}
