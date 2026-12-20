/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import javax.swing.Icon;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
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
import jsyntaxpane.outline.Outline;
import jsyntaxpane.outline.OutlineKind;
import jsyntaxpane.outline.OutlineNode;

/**
 * A preliminary outline window for the {@link SyntaxTester}: a tree of the declarations of the editor's
 * document that follows edits and the caret, and moves the caret when you pick an entry. The real
 * component comes later; this one is to look at what the outline contains.
 */
final class OutlineViewer extends JFrame {
    private final JEditorPane target;
    final JTree tree = new JTree();
    private final JLabel status = new JLabel(" ");
    private final Timer rebuild;
    private final Timer follow;
    private final DocumentListener documentListener;
    private SyntaxDocument bound;
    private boolean adjusting;
    /** Fields, constants and the like are left out unless this is on. */
    private boolean showFields;
    private final javax.swing.JCheckBox fieldsBox = new javax.swing.JCheckBox("Fields");

    OutlineViewer(JEditorPane target) {
        super("Outline");
        this.target = target;
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setCellRenderer(new Renderer());
        tree.addTreeSelectionListener(e -> {
            if (!adjusting && e.getNewLeadSelectionPath() != null
                    && e.getNewLeadSelectionPath().getLastPathComponent() instanceof DefaultMutableTreeNode node
                    && node.getUserObject() instanceof OutlineNode outlineNode) {
                goTo(outlineNode);
            }
        });
        setLayout(new BorderLayout());
        fieldsBox.setFocusable(false);
        fieldsBox.addActionListener(e -> setShowFields(fieldsBox.isSelected()));
        add(fieldsBox, BorderLayout.NORTH);
        add(new JScrollPane(tree), BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        setSize(320, 600);
        setLocationRelativeTo(target);
        setLocation(getX() + target.getWidth() / 2 + 170, getY());

        rebuild = new Timer(300, e -> refresh());
        rebuild.setRepeats(false);
        follow = new Timer(120, e -> followCaret());
        follow.setRepeats(false);
        documentListener = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { rebuild.restart(); }
            public void removeUpdate(DocumentEvent e) { rebuild.restart(); }
            public void changedUpdate(DocumentEvent e) { }
        };
        target.addPropertyChangeListener("document", e -> bind());
        target.addCaretListener(new CaretListener() {
            @Override
            public void caretUpdate(CaretEvent e) {
                follow.restart();
            }
        });
        bind();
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

    void refresh() {
        if (bound == null) {
            show(null, "(this editor has no syntax document)");
            return;
        }
        long started = System.nanoTime();
        Outline outline = bound.getOutline();
        long micros = (System.nanoTime() - started) / 1000;
        if (!outline.supported()) {
            show(null, "(no outline for " + target.getContentType() + ")");
            return;
        }
        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        int[] count = {0};
        add(root, outline.roots(), count);
        adjusting = true;
        try {
            tree.setModel(new DefaultTreeModel(root));
            for (int row = 0; row < tree.getRowCount(); row++) {
                tree.expandRow(row);
            }
        } finally {
            adjusting = false;
        }
        status.setText(count[0] + " entries, built in " + micros + " \u00b5s");
        followCaret();
    }

    void setShowFields(boolean show) {
        showFields = show;
        fieldsBox.setSelected(show);
        refresh();
    }

    private static boolean isData(OutlineKind kind) {
        return switch (kind) {
            case FIELD, CONSTANT, VARIABLE, PROPERTY, ENUM_CONSTANT -> true;
            default -> false;
        };
    }

    private void show(Outline none, String message) {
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

    private void add(DefaultMutableTreeNode parent, List<OutlineNode> nodes, int[] count) {
        tree.setRootVisible(false);
        for (OutlineNode node : nodes) {
            if (!showFields && isData(node.kind())) {
                continue;
            }
            DefaultMutableTreeNode child = new DefaultMutableTreeNode(node);
            parent.add(child);
            count[0]++;
            add(child, node.children(), count);
        }
    }

    /** Selects the innermost entry around the caret, without moving the caret. */
    void followCaret() {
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

    private void goTo(OutlineNode node) {
        adjusting = true;
        try {
            target.setCaretPosition(Math.min(node.nameStart(), target.getDocument().getLength()));
            target.moveCaretPosition(Math.min(node.nameEnd(), target.getDocument().getLength()));
            java.awt.geom.Rectangle2D view = target.modelToView2D(node.nameStart());
            if (view != null) { // null while the editor is not laid out
                target.scrollRectToVisible(view.getBounds());
            }
            target.requestFocusInWindow();
        } catch (BadLocationException ex) {
            status.setText(ex.getMessage());
        } finally {
            adjusting = false;
        }
    }

    @Override
    public void dispose() {
        if (bound != null) {
            bound.removeDocumentListener(documentListener);
        }
        rebuild.stop();
        follow.stop();
        super.dispose();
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
