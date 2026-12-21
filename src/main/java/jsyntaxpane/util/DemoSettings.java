package jsyntaxpane.util;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.Action;
import javax.swing.JEditorPane;
import jsyntaxpane.DefaultSyntaxKit;
import jsyntaxpane.actions.ToggleComponentAction;
import jsyntaxpane.components.ZoomSupport;

/** Persistent preferences shared by the standalone demos. */
public final class DemoSettings {
    private static final Logger LOG = Logger.getLogger(DemoSettings.class.getName());
    private static final Object WRITE_LOCK = new Object();
    private final Path folder;
    private final Path file;
    private final Properties values = new Properties();

    public DemoSettings(Path folder) {
        this.folder = folder;
        this.file = folder.resolve("demo-state.properties");
        try {
            values.putAll(read());
        } catch (IOException | IllegalArgumentException | SecurityException ex) {
            LOG.log(Level.WARNING, "Cannot read demo settings " + file, ex);
        }
    }

    public String get(String key) {
        return values.getProperty(key);
    }

    public Path folder() {
        return folder;
    }

    public boolean getBoolean(String key, boolean fallback) {
        String value = get(key);
        if (value == null) {
            return fallback;
        }
        if ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)) {
            return Boolean.parseBoolean(value);
        }
        LOG.log(Level.WARNING, "Invalid boolean for demo setting {0}: {1}", new Object[]{key, value});
        return fallback;
    }

    public void restoreTheme() {
        String theme = get("theme");
        if (theme != null) {
            try {
                DefaultSyntaxKit.setTheme(theme.isEmpty() ? null : theme);
            } catch (IllegalArgumentException ex) {
                LOG.log(Level.WARNING, "Cannot restore demo theme " + theme, ex);
            }
        }
    }

    public void restoreActionComponents(JEditorPane editor) {
        if (!(editor.getEditorKit() instanceof DefaultSyntaxKit kit)) return;
        Object[] keys = editor.getActionMap().allKeys();
        if (keys == null) return;
        for (Object key : keys) {
            Action action = editor.getActionMap().get(key);
            if (!(action instanceof ToggleComponentAction) || !(key instanceof String name)) continue;
            String component = kit.getConfig().getString("Action." + name + ".Component");
            if (component == null || get("component." + component) == null) continue;
            boolean installed = kit.isComponentInstalled(editor, component);
            boolean wanted = getBoolean("component." + component, installed);
            if (installed != wanted) kit.toggleComponent(editor, component);
            action.putValue(Action.SELECTED_KEY, wanted);
        }
    }

    /** Applies the saved zoom without changing the kit's reset size. */
    public boolean restoreZoom(JEditorPane editor) {
        String value = get("zoom");
        if (value == null) return false;
        try {
            float size = Float.parseFloat(value);
            if (!Float.isFinite(size) || size <= 0) throw new NumberFormatException("invalid font size");
            applyZoom(editor, size);
            return true;
        } catch (NumberFormatException ex) {
            LOG.log(Level.WARNING, "Invalid demo zoom: " + value, ex);
            return false;
        }
    }

    /** Applies a previously chosen size within the current kit's zoom limits. */
    public void applyZoom(JEditorPane editor, float size) {
        Configuration config = editor.getEditorKit() instanceof DefaultSyntaxKit kit
                ? kit.getConfig() : DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class);
        int min = config.getInteger("Zoom.MinSize", 6);
        int max = config.getInteger("Zoom.MaxSize", 72);
        size = Math.max(min, Math.min(max, size));
        editor.setFont(editor.getFont().deriveFont(size));
    }

    /** Saves user zoom actions, but not font changes made while installing a kit. */
    public boolean bindZoom(JEditorPane editor) {
        editor.addPropertyChangeListener(ZoomSupport.PROPERTY_ZOOM,
                e -> putAll(Map.of("zoom", e.getNewValue().toString())));
        return restoreZoom(editor);
    }

    public void put(String key, boolean value) {
        putAll(Map.of(key, Boolean.toString(value)));
    }

    public void putAll(Map<String, String> changes) {
        write(changes, false);
    }

    public void replaceAll(Map<String, String> changes) {
        write(changes, true);
    }

    private void write(Map<String, String> changes, boolean replace) {
        synchronized (WRITE_LOCK) {
            if (replace) values.clear();
            values.putAll(changes);
            Path temp = null;
            try {
                Files.createDirectories(folder);
                try (FileChannel channel = FileChannel.open(folder.resolve("demo-state.lock"),
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                        FileLock lock = channel.lock()) {
                    if (!lock.isValid()) {
                        throw new IOException("Cannot lock demo settings");
                    }
                    Properties merged = read();
                    if (replace) merged.clear();
                    merged.putAll(changes);
                    temp = Files.createTempFile(folder, "demo-state-", ".tmp");
                    try (var writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                        merged.store(writer, "JSyntaxPane demo preferences");
                    }
                    try {
                        Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    } catch (AtomicMoveNotSupportedException ex) {
                        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            } catch (IOException | IllegalArgumentException | SecurityException ex) {
                LOG.log(Level.WARNING, "Cannot save demo settings " + file, ex);
            } finally {
                if (temp != null) {
                    try {
                        Files.deleteIfExists(temp);
                    } catch (IOException ex) {
                        LOG.log(Level.WARNING, "Cannot remove temporary demo settings " + temp, ex);
                    }
                }
            }
        }
    }

    private Properties read() throws IOException {
        Properties result = new Properties();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            result.load(reader);
        } catch (NoSuchFileException ex) {
            return result;
        }
        return result;
    }
}
