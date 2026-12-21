/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.AdjustmentListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.util.Iterator;
import java.util.logging.Logger;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.SyntaxStyles;
import jsyntaxpane.Token;
import jsyntaxpane.util.Configuration;

/**
 * A minimap: the whole document drawn tiny, in the colors of the tokens, beside the editor, with a rectangle
 * for the part that is visible. Click or drag to scroll. Toggle it with the {@code toggle-minimap} action.
 * The configuration keys are {@code Minimap.Width} (the width in pixels, which is also the number of
 * columns drawn, 100) and {@code Minimap.LineHeight} (pixels per line, 2).
 *
 * <p>Docking works as for {@link OutlineComponent}: the editor's scroll pane is wrapped, where it is, with the
 * minimap on its right.
 */
public class MinimapComponent implements SyntaxComponent {
    private static final Logger LOG = Logger.getLogger(MinimapComponent.class.getName());
    private Configuration config;
    private int width = 100;
    private int lineHeight = 2;
    private Minimap map;
    private JPanel wrapper;
    private JScrollPane scroll;

    @Override
    public void config(Configuration config) {
        this.config = config;
        width = Math.max(20, config.getInteger("Minimap.Width", 100));
        lineHeight = Math.max(1, config.getInteger("Minimap.LineHeight", 2));
    }

    @Override
    public void install(JEditorPane editor) {
        scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, editor);
        Container parent = scroll == null ? null : scroll.getParent();
        if (parent == null) {
            LOG.warning("The minimap needs the editor in a scroll pane that is in a container");
            return;
        }
        map = new Minimap(editor, scroll, config, width, lineHeight);
        wrapper = new JPanel(new BorderLayout());
        wrapper.setBorder(null);
        if (!OutlineSupport.swap(parent, scroll, wrapper)) {
            LOG.warning("The minimap cannot be docked in a " + parent.getLayout().getClass().getSimpleName());
            map.dispose();
            map = null;
            wrapper = null;
            return;
        }
        wrapper.add(scroll, BorderLayout.CENTER);
        wrapper.add(map, BorderLayout.EAST);
        wrapper.revalidate();
    }

    @Override
    public void deinstall(JEditorPane editor) {
        if (wrapper == null) {
            return;
        }
        Container parent = wrapper.getParent();
        wrapper.removeAll();
        if (parent != null) {
            OutlineSupport.swap(parent, wrapper, scroll);
        }
        map.dispose();
        map = null;
        wrapper = null;
    }

    /** The minimap while docked, else null. */
    public JComponent getMinimap() {
        return map;
    }

    /** The drawing; public to the package for tests. */
    static final class Minimap extends JComponent {
        private final JEditorPane editor;
        private final JScrollPane scroll;
        private final Configuration config;
        private final int cols;
        private final int lineHeight;
        private final Timer rebuild;
        private final DocumentListener docListener;
        private final PropertyChangeListener propListener;
        private final ChangeListener viewListener;
        private final AdjustmentListener barListener;
        private final Runnable themeListener = () -> {
            styles = null;
            image = null;
            repaint();
        };
        private SyntaxDocument watched;
        private BufferedImage image;
        private boolean imageDark;
        private SyntaxStyles styles;
        private boolean stylesDark;
        /** Tallest image drawn; a longer document is sampled (every n-th line) to stay within it. */
        private static final int MAX_IMAGE_HEIGHT = 12000;

        Minimap(JEditorPane editor, JScrollPane scroll, Configuration config, int cols, int lineHeight) {
            this.editor = editor;
            this.scroll = scroll;
            this.config = config;
            this.cols = cols;
            this.lineHeight = lineHeight;
            setOpaque(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(cols, 100));
            rebuild = new Timer(120, e -> {
                image = null;
                repaint();
            });
            rebuild.setRepeats(false);
            docListener = new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    schedule();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    schedule();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    schedule();
                }
            };
            propListener = e -> {
                if ("document".equals(e.getPropertyName())) {
                    watch();
                    schedule();
                } else {
                    image = null;
                    repaint();
                }
            };
            viewListener = e -> repaint();
            barListener = e -> repaint();
            editor.addPropertyChangeListener(propListener);
            JViewport vp = scroll.getViewport();
            vp.addChangeListener(viewListener);
            scroll.getVerticalScrollBar().addAdjustmentListener(barListener);
            watch();
            SyntaxStyles.addChangeListener(themeListener);
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    scrollTo(e.getY());
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    scrollTo(e.getY());
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        void dispose() {
            rebuild.stop();
            SyntaxStyles.removeChangeListener(themeListener);
            editor.removePropertyChangeListener(propListener);
            scroll.getViewport().removeChangeListener(viewListener);
            scroll.getVerticalScrollBar().removeAdjustmentListener(barListener);
            if (watched != null) {
                watched.removeDocumentListener(docListener);
                watched = null;
            }
        }

        private void watch() {
            if (watched != null) {
                watched.removeDocumentListener(docListener);
                watched = null;
            }
            if (editor.getDocument() instanceof SyntaxDocument d) {
                watched = d;
                d.addDocumentListener(docListener);
            }
        }

        private void schedule() {
            rebuild.restart();
        }

        /** Height of the whole document in the minimap, in pixels. */
        private int imageHeight() {
            return image == null ? 0 : image.getHeight();
        }

        /** Top of the part of the image that is shown: the image scrolls along when it is taller than the panel. */
        private int offset() {
            int overflow = imageHeight() - getHeight();
            if (overflow <= 0) {
                return 0;
            }
            JViewport vp = scroll.getViewport();
            int range = Math.max(1, vp.getViewSize().height - vp.getHeight());
            return (int) ((long) overflow * vp.getViewPosition().y / range);
        }

        private void scrollTo(int y) {
            if (image == null) {
                return;
            }
            JViewport vp = scroll.getViewport();
            int total = vp.getViewSize().height;
            double f = (double) (y + offset()) / imageHeight();
            int target = (int) (f * total - vp.getHeight() / 2.0);
            target = Math.max(0, Math.min(total - vp.getHeight(), target));
            vp.setViewPosition(new java.awt.Point(vp.getViewPosition().x, Math.max(0, target)));
        }

        private BufferedImage render(boolean dark) {
            String text;
            Iterator<Token> tokens;
            SyntaxDocument doc;
            if (!(editor.getDocument() instanceof SyntaxDocument d)) {
                return new BufferedImage(cols, 1, BufferedImage.TYPE_INT_ARGB);
            }
            doc = d;
            try {
                text = doc.getText(0, doc.getLength());
            } catch (BadLocationException ex) {
                return new BufferedImage(cols, 1, BufferedImage.TYPE_INT_ARGB);
            }
            int lines = 1;
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == '\n') {
                    lines++;
                }
            }
            int step = Math.max(1, (lines * lineHeight + MAX_IMAGE_HEIGHT - 1) / MAX_IMAGE_HEIGHT);
            int rows = (lines + step - 1) / step;
            int[] pixels = new int[cols * rows * lineHeight];
            if (styles == null || stylesDark != dark) {
                styles = SyntaxStyles.read(config, dark);
                stylesDark = dark;
            }
            tokens = doc.getTokens(0, doc.getLength());
            int line = 0;
            int col = 0;
            int pos = 0;
            while (tokens.hasNext()) {
                Token t = tokens.next();
                // advance (line, col) to the token start
                while (pos < t.start() && pos < text.length()) {
                    char c = text.charAt(pos++);
                    if (c == '\n') {
                        line++;
                        col = 0;
                    } else {
                        col += c == '\t' ? 4 : 1;
                    }
                }
                Color color = styles.getStyle(t.type(), t.kind()).getColor();
                int rgb = 0xB0000000 | (color.getRGB() & 0xFFFFFF);
                int end = Math.min(t.end(), text.length());
                for (int i = t.start(); i < end; i++) {
                    char c = text.charAt(i);
                    if (c == '\n') {
                        line++;
                        col = 0;
                    } else {
                        if (line % step == 0 && col < cols && !Character.isWhitespace(c)) {
                            int base = line / step * lineHeight * cols + col;
                            for (int r = 0; r < Math.max(1, lineHeight - 1); r++) {
                                pixels[base + r * cols] = rgb;
                            }
                        }
                        col += c == '\t' ? 4 : 1;
                    }
                }
                pos = Math.max(pos, end);
            }
            BufferedImage img = new BufferedImage(cols, rows * lineHeight, BufferedImage.TYPE_INT_ARGB);
            img.setRGB(0, 0, cols, rows * lineHeight, pixels, 0, cols);
            return img;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                Color bg = editor.getBackground();
                boolean dark = SyntaxStyles.isDark(bg);
                g.setColor(bg);
                g.fillRect(0, 0, getWidth(), getHeight());
                if (image == null || imageDark != dark) {
                    image = render(dark);
                    imageDark = dark;
                }
                int off = offset();
                g.drawImage(image, 0, -off, null);
                JViewport vp = scroll.getViewport();
                int total = Math.max(1, vp.getViewSize().height);
                int y = (int) ((long) imageHeight() * vp.getViewPosition().y / total) - off;
                int h = Math.max(6, (int) ((long) imageHeight() * vp.getHeight() / total));
                Color sel = editor.getSelectionColor();
                g.setColor(new Color(sel.getRed(), sel.getGreen(), sel.getBlue(), 70));
                g.fillRect(0, y, getWidth(), h);
                g.setColor(new Color(sel.getRed(), sel.getGreen(), sel.getBlue(), 160));
                g.drawRect(0, y, getWidth() - 1, h - 1);
                g.setColor(SyntaxStyles.blend(bg, editor.getForeground(), 0.25f));
                g.drawLine(0, 0, 0, getHeight());
            } finally {
                g.dispose();
            }
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(cols, 10);
        }
    }
}
