/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import javax.swing.event.CaretEvent;
import javax.swing.event.CaretListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.SyntaxStyles;
import jsyntaxpane.outline.Outline;
import jsyntaxpane.outline.OutlineNode;

/**
 * One line that shows where the caret is, as the chain of outline entries around it
 * ({@code Class › method}); clicking an entry moves the caret to it. It is empty for a language without an
 * outline. Dock it with {@link BreadcrumbComponent} or add it to your own layout; call {@link #dispose()}
 * when it is no longer needed.
 */
public class BreadcrumbBar extends JPanel {
    private static final String SEPARATOR = "  \u203a  ";
    private final JEditorPane target;
    private final Timer follow;
    private final Timer rebuild;
    private final CaretListener caretListener;
    private final DocumentListener documentListener;
    private final java.beans.PropertyChangeListener documentChange;
    private final java.beans.PropertyChangeListener colorChange = e -> update(true);
    private SyntaxDocument bound;
    private List<OutlineNode> shown = List.of();
    private Color textColor;
    private Color dimColor;
    private Color hoverColor;

    public BreadcrumbBar(JEditorPane target) {
        this.target = target;
        setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
        setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        setOpaque(true);
        colors();
        follow = new Timer(120, e -> update(false));
        follow.setRepeats(false);
        rebuild = new Timer(300, e -> update(true));
        rebuild.setRepeats(false);
        caretListener = new CaretListener() {
            @Override
            public void caretUpdate(CaretEvent e) {
                follow.restart();
            }
        };
        documentListener = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { rebuild.restart(); }
            public void removeUpdate(DocumentEvent e) { rebuild.restart(); }
            public void changedUpdate(DocumentEvent e) { }
        };
        documentChange = e -> bind();
        target.addCaretListener(caretListener);
        target.addPropertyChangeListener("document", documentChange);
        target.addPropertyChangeListener("background", colorChange);
        target.addPropertyChangeListener("foreground", colorChange);
        bind();
    }

    /** Derives the colors from the editor, light or dark. */
    private void colors() {
        Color back = target.getBackground();
        Color fore = target.getForeground();
        setBackground(SyntaxStyles.blend(back, fore, 0.06f));
        textColor = SyntaxStyles.blend(fore, back, 0.15f);
        dimColor = SyntaxStyles.blend(fore, back, 0.55f);
        hoverColor = SyntaxStyles.isDark(back) ? new Color(0x7fb2ff) : new Color(0x1a5fb4);
    }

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
        update(true);
    }

    /** The entries shown now, outermost first. */
    public List<OutlineNode> getPath() {
        return shown;
    }

    /** Recomputes the path at the caret; the labels are rebuilt only if it changed. */
    public void update(boolean documentChanged) {
        List<OutlineNode> path = List.of();
        if (bound != null) {
            Outline outline = bound.getOutline();
            if (outline.supported()) {
                path = outline.pathAt(Math.min(target.getCaretPosition(), bound.getLength()));
            }
        }
        if (!documentChanged && sameEntries(path, shown)) {
            return;
        }
        shown = path;
        removeAll();
        colors();
        Font font = target.getFont();
        font = font.deriveFont(Font.PLAIN, Math.max(10f, font.getSize2D() - 1f));
        if (path.isEmpty()) {
            JLabel none = new JLabel(bound != null && bound.getOutline().supported() ? "(top level)" : " ");
            none.setFont(font);
            none.setForeground(dimColor);
            add(none);
        }
        for (int i = 0; i < path.size(); i++) {
            if (i > 0) {
                JLabel separator = new JLabel(SEPARATOR);
                separator.setFont(font);
                separator.setForeground(dimColor);
                add(separator);
            }
            add(segment(path.get(i), font));
        }
        add(Box.createHorizontalGlue());
        revalidate();
        repaint();
    }

    private static boolean sameEntries(List<OutlineNode> a, List<OutlineNode> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i) != b.get(i)) {
                return false;
            }
        }
        return true;
    }

    private JLabel segment(OutlineNode node, Font font) {
        JLabel label = new JLabel(node.name(), OutlineIcons.icon(node.kind()), JLabel.LEADING);
        label.setFont(font);
        label.setForeground(textColor);
        label.setIconTextGap(4);
        label.setToolTipText(node.kind().grammarName() + " " + node.name());
        label.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        label.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                label.setForeground(hoverColor);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                label.setForeground(textColor);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                try {
                    OutlineSupport.goTo(target, node);
                    target.requestFocusInWindow();
                } catch (BadLocationException ex) {
                    // the document changed under us: the next update fixes the path
                }
            }
        });
        return label;
    }

    /** Stops listening to the editor. */
    public void dispose() {
        follow.stop();
        rebuild.stop();
        if (bound != null) {
            bound.removeDocumentListener(documentListener);
            bound = null;
        }
        target.removeCaretListener(caretListener);
        target.removePropertyChangeListener("document", documentChange);
        target.removePropertyChangeListener("background", colorChange);
        target.removePropertyChangeListener("foreground", colorChange);
    }
}
