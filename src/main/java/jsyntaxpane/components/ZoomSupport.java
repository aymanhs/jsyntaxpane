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
package jsyntaxpane.components;

import java.awt.Font;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import jsyntaxpane.util.Configuration;

/**
 * Zooms an editor: Ctrl + mouse wheel (Cmd on macOS), Ctrl + / Ctrl - and
 * Ctrl 0 to reset. Zooming changes the editor font size; the line numbers
 * follow the font. Plain wheel scrolling keeps working.
 *
 * <p>Configuration: {@code Zoom.Enabled} (default true), {@code Zoom.MinSize}
 * (6) and {@code Zoom.MaxSize} (72), in points.
 */
public final class ZoomSupport implements MouseWheelListener {
    /** Fired when a zoom action changes the editor's font size. */
    public static final String PROPERTY_ZOOM = "jsyntaxpane.zoom";
    private final JEditorPane pane;
    private final int minSize;
    private final int maxSize;
    private final float baseSize;
    private final int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();

    private ZoomSupport(JEditorPane pane, Configuration config) {
        this.pane = pane;
        this.minSize = config.getInteger("Zoom.MinSize", 6);
        this.maxSize = config.getInteger("Zoom.MaxSize", 72);
        this.baseSize = pane.getFont().getSize2D();
    }

    /** Installs zoom on the editor unless disabled in the configuration. */
    public static void install(JEditorPane pane, Configuration config) {
        if (!config.getBoolean("Zoom.Enabled", true)) {
            return;
        }
        ZoomSupport zoom = new ZoomSupport(pane, config);
        pane.addMouseWheelListener(zoom);
        bind(pane, "zoom-in", "Zoom in", new int[] {KeyEvent.VK_EQUALS, KeyEvent.VK_PLUS, KeyEvent.VK_ADD}, zoom, 1);
        bind(pane, "zoom-out", "Zoom out", new int[] {KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT}, zoom, -1);
        bind(pane, "zoom-reset", "Reset zoom", new int[] {KeyEvent.VK_0, KeyEvent.VK_NUMPAD0}, zoom, 0);
    }

    /** Removes the wheel listener; the key bindings go away with the kit's input map. */
    public static void deinstall(JEditorPane pane) {
        for (MouseWheelListener l : pane.getMouseWheelListeners()) {
            if (l instanceof ZoomSupport) {
                pane.removeMouseWheelListener(l);
            }
        }
    }

    private static void bind(JEditorPane pane, String name, String description, int[] keys, ZoomSupport zoom, int direction) {
        AbstractAction action = new AbstractAction(description) {
            @Override
            public void actionPerformed(ActionEvent e) {
                zoom.zoom(direction);
            }
        };
        action.putValue(Action.SHORT_DESCRIPTION, description);
        pane.getActionMap().put(name, action);
        for (int key : keys) {
            pane.getInputMap().put(KeyStroke.getKeyStroke(key, zoom.menuMask), name);
        }
    }

    /** Zooms in (1), out (-1) or back to the original size (0). */
    void zoom(int direction) {
        Font font = pane.getFont();
        float size = direction == 0 ? baseSize : Math.max(minSize, Math.min(maxSize, step(font.getSize2D(), direction)));
        if (size != font.getSize2D()) {
            pane.setFont(font.deriveFont(size));
            pane.firePropertyChange(PROPERTY_ZOOM, font.getSize2D(), size);
        }
    }

    /** One step: 1 pt up to 12 pt, then 2 pt, so that large sizes do not need many notches. */
    private static float step(float size, int direction) {
        float step = size >= 12 ? 2 : 1;
        return size + direction * step;
    }

    @Override
    public void mouseWheelMoved(MouseWheelEvent e) {
        if ((e.getModifiersEx() & menuMask) != 0) {
            // precise rotation is fractional on touchpads; accumulate by sign only
            zoom(e.getWheelRotation() < 0 ? 1 : e.getWheelRotation() > 0 ? -1 : 0);
            e.consume();
            return;
        }
        // having a wheel listener stops Swing passing the event up: hand it to the scroll pane
        if (SwingUtilities.getAncestorOfClass(JScrollPane.class, pane) instanceof JScrollPane scroll) {
            MouseWheelEvent forwarded = (MouseWheelEvent) SwingUtilities.convertMouseEvent(pane, e, scroll);
            for (MouseWheelListener l : scroll.getMouseWheelListeners()) {
                l.mouseWheelMoved(forwarded);
            }
        }
    }
}
