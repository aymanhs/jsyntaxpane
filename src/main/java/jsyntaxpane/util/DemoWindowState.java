package jsyntaxpane.util;

import java.awt.Dimension;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JFrame;
import javax.swing.Timer;

/** Window size shared by the standalone demos. */
public final class DemoWindowState {
    private static final Logger LOG = Logger.getLogger(DemoWindowState.class.getName());
    private final JFrame frame;
    private final DemoSettings settings;
    private final Timer delayedSave;
    private Dimension normalSize;
    private boolean dirty;

    private DemoWindowState(JFrame frame, DemoSettings settings) {
        this.frame = frame;
        this.settings = settings;
        restore();
        normalSize = frame.getSize();
        delayedSave = new Timer(500, e -> save());
        delayedSave.setRepeats(false);
        frame.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) {
                if (!frame.isShowing()) return;
                if (!maximized()) normalSize = frame.getSize();
                dirty = true;
                delayedSave.restart();
            }
        });
        frame.addWindowStateListener(e -> {
            if (frame.isShowing()) {
                dirty = true;
                delayedSave.restart();
            }
        });
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { save(); }
            @Override public void windowClosed(WindowEvent e) { save(); }
        });
    }

    /** Restores the window after its default size has been set and tracks later changes. */
    public static void install(JFrame frame, DemoSettings settings) {
        new DemoWindowState(frame, settings);
    }

    private void restore() {
        String width = settings.get("window.width");
        String height = settings.get("window.height");
        if (width != null && height != null) {
            try {
                int w = Integer.parseInt(width);
                int h = Integer.parseInt(height);
                if (w <= 0 || h <= 0) throw new NumberFormatException("non-positive window size");
                Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
                frame.setSize(Math.min(Math.max(w, 300), screen.width),
                        Math.min(Math.max(h, 200), screen.height));
            } catch (NumberFormatException ex) {
                LOG.log(Level.WARNING, "Invalid demo window size: " + width + " x " + height, ex);
            }
        }
        if (settings.getBoolean("window.maximized", false)
                && Toolkit.getDefaultToolkit().isFrameStateSupported(Frame.MAXIMIZED_BOTH)) {
            frame.setExtendedState(frame.getExtendedState() | Frame.MAXIMIZED_BOTH);
        }
    }

    private boolean maximized() {
        return (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) != 0;
    }

    private void save() {
        delayedSave.stop();
        if (!dirty) return;
        dirty = false;
        settings.putAll(Map.of(
                "window.width", Integer.toString(normalSize.width),
                "window.height", Integer.toString(normalSize.height),
                "window.maximized", Boolean.toString(maximized())));
    }
}
