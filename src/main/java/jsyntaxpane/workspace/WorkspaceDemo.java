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

import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.beans.PropertyChangeListener;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.Icon;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JEditorPane;
import jsyntaxpane.SyntaxDocument;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.Document;
import jsyntaxpane.DefaultSyntaxKit;
import jsyntaxpane.ToolIcons;
import jsyntaxpane.actions.ActionUtils;
import jsyntaxpane.components.BreadcrumbComponent;
import jsyntaxpane.components.MinimapComponent;
import jsyntaxpane.components.OutlineComponent;
import jsyntaxpane.components.ZoomSupport;
import jsyntaxpane.util.DemoSettings;
import jsyntaxpane.util.DemoWindowState;

/**
 * Demo of {@link Workspace}: {@code java -cp jsyntaxpane.jar jsyntaxpane.workspace.WorkspaceDemo [folder]}.
 * Shows the folder given, or the current one.
 */
public final class WorkspaceDemo {

    private WorkspaceDemo() {
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            setLookAndFeel(false);
            Path config = Path.of(System.getProperty("user.home"), ".jsyntaxpane");
            DefaultSyntaxKit.initKit(config);
            Path folder = Path.of(args.length > 0 ? args[0] : ".");
            if (!Files.isDirectory(folder)) {
                System.err.println("Not a folder: " + folder);
                System.exit(2);
            }
            JFrame frame = createFrame(folder, new DemoSettings(config));
            frame.setVisible(true);
        });
    }

    static JFrame createFrame(Path folder) {
        return createFrame(folder, null);
    }

    static JFrame createFrame(Path folder, DemoSettings settings) {
        if (settings != null) settings.restoreTheme();
        Workspace ws = new Workspace(folder);
        ws.setHideTabExtensions(true);
        ws.getTabs().putClientProperty("JTabbedPane.tabInsets", new java.awt.Insets(2, 4, 2, 4));
        ws.getTabs().putClientProperty("JTabbedPane.tabHeight", 24);
        WorkspaceSession session = settings == null ? null : new WorkspaceSession(settings.folder(), ws);
        ws.addTreeAction("Copy path", p -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(p.toString()), null));

        JFrame frame = new JFrame("Workspace: " + ws.getRoot());
        frame.add(ws);
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (session == null ? ws.closeAll() : session.close()) {
                    frame.dispose();
                }
            }
        });
        JToggleButton dark = toggle("Dark", ToolIcons.dark(), "Toggle dark mode");
        JToggleButton wrap = toggle("Wrap", ToolIcons.wrap(), "Toggle word wrap");
        JToggleButton rainbow = toggle("Rainbow", ToolIcons.rainbow(), "Color brackets by nesting depth");
        JToggleButton tabs = toggle("Tabs", ToolIcons.tab(), "Indent with tabs instead of spaces");
        EditorOptions defaults = new EditorOptions();
        if (settings != null) {
            defaults.wrap = settings.getBoolean("wrap", defaults.wrap);
            defaults.rainbow = settings.getBoolean("rainbow", defaults.rainbow);
            defaults.tabs = settings.getBoolean("tabs", defaults.tabs);
        }
        Map<Path, JEditorPane> trackedEditors = new HashMap<>();
        Map<JEditorPane, Document> documents = new IdentityHashMap<>();
        Map<JEditorPane, Float> editorZooms = new IdentityHashMap<>();
        PropertyChangeListener zoomChanged = e -> editorZooms.put((JEditorPane) e.getSource(), (Float) e.getNewValue());
        Runnable updateOptions = () -> {
            JEditorPane editor = ws.getSelectedEditor();
            wrap.setSelected(editor == null ? defaults.wrap : DefaultSyntaxKit.isWordWrap(editor));
            rainbow.setSelected(editor == null ? defaults.rainbow : DefaultSyntaxKit.isRainbowBrackets(editor));
            tabs.setSelected(editor == null ? defaults.tabs : ActionUtils.usesTabs(editor));
        };
        PropertyChangeListener optionChanged = e -> {
            if (e.getSource() == ws.getSelectedEditor()) {
                updateOptions.run();
            }
        };
        EditorComponentToggle outline = new EditorComponentToggle(ws, "Outline", ToolIcons.outline(),
                "Dock the outline beside the editor", "toggle-outline", OutlineComponent.class.getName(), settings);
        EditorComponentToggle breadcrumbs = new EditorComponentToggle(ws, "Breadcrumbs", ToolIcons.breadcrumbs(),
                "Show the caret's location", "toggle-breadcrumbs", BreadcrumbComponent.class.getName(), settings);
        EditorComponentToggle sticky = new EditorComponentToggle(ws, "Sticky scroll", ToolIcons.stickyScroll(),
                "Keep the class and method of the top line in view", "toggle-sticky-scroll",
                jsyntaxpane.components.StickyScrollComponent.class.getName(), settings);
        EditorComponentToggle minimap = new EditorComponentToggle(ws, "Minimap", ToolIcons.minimap(),
                "Show a minimap of the document", "toggle-minimap", MinimapComponent.class.getName(), settings);
        JButton keysButton = button("Keys", "Editor keyboard shortcuts", null, e -> showEditorKeys(ws));
        keysButton.setIcon(ToolIcons.keys());
        keysButton.setName("editorKeys");
        keysButton.setEnabled(false);
        JMenuItem editorKeys = new JMenuItem("Editor shortcuts...");
        editorKeys.addActionListener(e -> showEditorKeys(ws));
        editorKeys.setEnabled(false);
        Runnable updateKeys = () -> {
            String hot = updateKeysButton(keysButton, ws.getSelectedEditor());
            editorKeys.setEnabled(keysButton.isEnabled());
            editorKeys.setText("Editor shortcuts" + hot + "...");
        };
        Runnable updateEditorControls = () -> {
            updateKeys.run();
            updateOptions.run();
            outline.bind(ws.getSelectedEditor());
            breadcrumbs.bind(ws.getSelectedEditor());
            sticky.bind(ws.getSelectedEditor());
            minimap.bind(ws.getSelectedEditor());
        };
        ws.addWorkspaceListener(new WorkspaceListener() {
            @Override
            public void fileOpened(Workspace w, Path file, JEditorPane editor) {
                trackedEditors.put(file, editor);
                documents.put(editor, editor.getDocument());
                editor.addPropertyChangeListener(DefaultSyntaxKit.PROPERTY_WORD_WRAP, optionChanged);
                editor.addPropertyChangeListener(DefaultSyntaxKit.PROPERTY_RAINBOW, optionChanged);
                editor.addPropertyChangeListener(SyntaxDocument.USE_TABS_PROPERTY, optionChanged);
                applyOptions(editor, defaults.wrap, defaults.rainbow, defaults.tabs);
                if (settings != null) {
                    if (settings.bindZoom(editor)) editorZooms.put(editor, editor.getFont().getSize2D());
                    editor.addPropertyChangeListener(ZoomSupport.PROPERTY_ZOOM, zoomChanged);
                    settings.restoreActionComponents(editor);
                }
                outline.applyDefault(editor);
                breadcrumbs.applyDefault(editor);
                sticky.applyDefault(editor);
                minimap.applyDefault(editor);
                updateOptions.run();
            }

            @Override
            public void editorReplaced(Workspace w, Path file, JEditorPane editor) {
                Float zoom = editorZooms.get(editor);
                if (settings != null && zoom != null) {
                    settings.applyZoom(editor, zoom);
                    editorZooms.put(editor, editor.getFont().getSize2D());
                }
                if (documents.put(editor, editor.getDocument()) != editor.getDocument()) {
                    applyOptions(editor, defaults.wrap, defaults.rainbow, defaults.tabs);
                    if (settings != null) settings.restoreActionComponents(editor);
                    outline.applyDefault(editor);
                    breadcrumbs.applyDefault(editor);
                    sticky.applyDefault(editor);
                    minimap.applyDefault(editor);
                }
                SwingUtilities.invokeLater(updateEditorControls);
            }

            @Override
            public void fileClosed(Workspace w, Path file) {
                JEditorPane editor = trackedEditors.remove(file);
                if (editor != null) {
                    editor.removePropertyChangeListener(DefaultSyntaxKit.PROPERTY_WORD_WRAP, optionChanged);
                    editor.removePropertyChangeListener(DefaultSyntaxKit.PROPERTY_RAINBOW, optionChanged);
                    editor.removePropertyChangeListener(SyntaxDocument.USE_TABS_PROPERTY, optionChanged);
                    editor.removePropertyChangeListener(ZoomSupport.PROPERTY_ZOOM, zoomChanged);
                    editorZooms.remove(editor);
                    documents.remove(editor);
                }
            }

            @Override
            public void selectedFileChanged(Workspace w, Path file) {
                updateEditorControls.run();
            }
        });
        dark.addActionListener(e -> {
            setLookAndFeel(dark.isSelected());          // the whole window first: the editors take their colors from it
            SwingUtilities.updateComponentTreeUI(frame);
            SwingUtilities.updateComponentTreeUI(ws.getTreeMenu());
            ws.setDark(dark.isSelected());
            if (settings != null) settings.put("dark", dark.isSelected());
        });
        javax.swing.JComboBox<String> themes = themeBox();
        if (DefaultSyntaxKit.getTheme() != null) {
            themes.setSelectedItem(DefaultSyntaxKit.getTheme());
        }
        themes.addActionListener(e -> {
            String name = themes.getSelectedIndex() <= 0 ? null : (String) themes.getSelectedItem();
            DefaultSyntaxKit.setTheme(name);             // open editors repaint at once
            Boolean wantDark = DefaultSyntaxKit.isDarkTheme(name);
            if (wantDark != null && wantDark != dark.isSelected()) {
                dark.doClick();                          // a dark theme only shows on a dark editor
            }
            if (settings != null) settings.putAll(Map.of("theme", name == null ? "" : name,
                    "dark", Boolean.toString(dark.isSelected())));
        });
        boolean initialDark = Boolean.TRUE.equals(DefaultSyntaxKit.isDarkTheme(DefaultSyntaxKit.getTheme()));
        if (settings != null) initialDark = settings.getBoolean("dark", initialDark);
        if (initialDark) {
            dark.setSelected(true);
            setLookAndFeel(true);
            SwingUtilities.updateComponentTreeUI(frame);
            SwingUtilities.updateComponentTreeUI(ws.getTreeMenu());
            ws.setDark(true);
        }
        wrap.addActionListener(e -> {
            defaults.wrap = wrap.isSelected();
            if (settings != null) settings.put("wrap", defaults.wrap);
            for (Path file : ws.getOpenFiles()) {
                DefaultSyntaxKit.setWordWrap(ws.getEditor(file), defaults.wrap);
            }
        });
        rainbow.addActionListener(e -> {
            defaults.rainbow = rainbow.isSelected();
            if (settings != null) settings.put("rainbow", defaults.rainbow);
            for (Path file : ws.getOpenFiles()) {
                DefaultSyntaxKit.setRainbowBrackets(ws.getEditor(file), defaults.rainbow);
            }
        });
        tabs.addActionListener(e -> {
            defaults.tabs = tabs.isSelected();
            if (settings != null) settings.put("tabs", defaults.tabs);
            for (Path file : ws.getOpenFiles()) {
                ActionUtils.setUseTabs(ws.getEditor(file), defaults.tabs);
            }
        });
        JToolBar tools = new JToolBar();
        tools.setFloatable(false);
        JButton openButton = button("Open", "Open folder", null, e -> chooseFolder(ws, frame, session));
        openButton.setIcon(ToolIcons.folder());
        tools.add(openButton);
        tools.add(button("Save", null, ws.getSaveAction(), null));
        tools.add(button("Save All", null, ws.getSaveAllAction(), null));
        tools.addSeparator();
        tools.add(button("Quick Open", null, ws.getQuickOpenAction(), null));
        tools.add(button("Go to Symbol", null, ws.getGoToSymbolAction(), null));
        tools.add(button("Find in Files", null, ws.getFindInFilesAction(), null));
        tools.addSeparator();
        tools.add(dark);
        tools.add(themes);
        tools.add(wrap);
        tools.add(rainbow);
        tools.add(tabs);
        tools.addSeparator();
        tools.add(outline.button);
        tools.add(breadcrumbs.button);
        tools.add(sticky.button);
        tools.add(minimap.button);
        tools.addSeparator();
        tools.add(keysButton);
        frame.add(tools, java.awt.BorderLayout.NORTH);

        JMenuBar bar = new JMenuBar();
        JMenu file = new JMenu("File");
        JMenuItem openFolder = new JMenuItem("Open Folder...");
        openFolder.addActionListener(e -> chooseFolder(ws, frame, session));
        javax.swing.JCheckBoxMenuItem trim = new javax.swing.JCheckBoxMenuItem("Trim trailing whitespace on save");
        if (settings != null) trim.setSelected(settings.getBoolean("workspace.trim", false));
        ws.setTrimOnSave(trim.isSelected());
        trim.addActionListener(e -> {
            ws.setTrimOnSave(trim.isSelected());
            if (settings != null) settings.put("workspace.trim", trim.isSelected());
        });
        javax.swing.JCheckBoxMenuItem newline = new javax.swing.JCheckBoxMenuItem("Final newline on save");
        if (settings != null) newline.setSelected(settings.getBoolean("workspace.newline", false));
        ws.setFinalNewlineOnSave(newline.isSelected());
        newline.addActionListener(e -> {
            ws.setFinalNewlineOnSave(newline.isSelected());
            if (settings != null) settings.put("workspace.newline", newline.isSelected());
        });
        JMenuItem refresh = new JMenuItem("Refresh");
        refresh.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0));
        refresh.addActionListener(e -> ws.refresh());
        JMenuItem quit = new JMenuItem("Quit");
        quit.addActionListener(e -> frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING)));
        file.add(openFolder);
        file.add(refresh);
        file.addSeparator();
        file.add(ws.getSaveAction());
        file.add(ws.getSaveAllAction());
        file.add(ws.getCloseTabAction());
        file.addSeparator();
        file.add(trim);
        file.add(newline);
        file.addSeparator();
        file.add(ws.getQuickOpenAction());
        file.add(ws.getGoToSymbolAction());
        file.add(ws.getFindInFilesAction());
        file.addSeparator();
        file.add(quit);
        bar.add(file);
        JMenu help = new JMenu("Help");
        JMenuItem workspaceKeys = new JMenuItem("Workspace shortcuts...");
        workspaceKeys.addActionListener(e -> JOptionPane.showMessageDialog(frame, workspaceShortcutText(ws),
                "Workspace shortcuts", JOptionPane.INFORMATION_MESSAGE));
        help.add(workspaceKeys);
        help.add(editorKeys);
        bar.add(help);
        frame.setJMenuBar(bar);
        frame.setSize(1100, 750);
        frame.setLocationByPlatform(true);
        if (settings != null) DemoWindowState.install(frame, settings);
        if (session != null) session.restore();
        return frame;
    }

    static String workspaceShortcutText(Workspace ws) {
        return shortcut(ws.getSaveAction()) + "\n"
                + shortcut(ws.getSaveAllAction()) + "\n"
                + shortcut(ws.getCloseTabAction()) + "\n"
                + shortcut(ws.getQuickOpenAction()) + "\n"
                + shortcut(ws.getGoToSymbolAction()) + "\n"
                + "F12  Go to definition (across files), Shift+F12  Find usages, Alt+Left  Back\n"
                + shortcut(ws.getFindInFilesAction()) + "\n"
                + "F5  Refresh folder tree\n"
                + "Enter  Open selected file in the tree\n\n"
                + "For editor shortcuts, open a file and use Keys or Help > Editor shortcuts.";
    }

    private static String shortcut(Action action) {
        return ActionUtils.keyStrokeText((KeyStroke) action.getValue(Action.ACCELERATOR_KEY))
                + "  " + action.getValue(Action.NAME);
    }

    private static String updateKeysButton(JButton button, JEditorPane editor) {
        Action action = editor == null ? null : editor.getActionMap().get("show-keys");
        button.setEnabled(action != null);
        Object key = action == null ? null : action.getValue(Action.ACCELERATOR_KEY);
        String hot = key instanceof KeyStroke ks ? " (" + ActionUtils.keyStrokeText(ks) + ")" : "";
        button.setToolTipText("Editor keyboard shortcuts" + hot);
        return hot;
    }

    private static void showEditorKeys(Workspace ws) {
        JEditorPane editor = ws.getSelectedEditor();
        Action keys = editor == null ? null : editor.getActionMap().get("show-keys");
        if (keys != null) {
            keys.actionPerformed(new java.awt.event.ActionEvent(editor, 0, "show-keys"));
        }
    }

    private static final class EditorComponentToggle {
        private final String description;
        private final String actionName;
        private final String componentName;
        private final JToggleButton button;
        private Boolean defaultSelected;
        private final PropertyChangeListener selectedChanged = e -> {
            if (Action.SELECTED_KEY.equals(e.getPropertyName())) {
                updateSelection();
            }
        };
        private JEditorPane editor;
        private Action action;

        private EditorComponentToggle(Workspace workspace, String name, Icon icon, String description,
                String actionName, String componentName, DemoSettings settings) {
            this.description = description;
            this.actionName = actionName;
            this.componentName = componentName;
            if (settings != null && settings.get("component." + componentName) != null) {
                defaultSelected = settings.getBoolean("component." + componentName, false);
            }
            button = toggle(name, icon, description);
            button.setEnabled(false);
            button.addActionListener(e -> {
                if (action != null && editor == workspace.getSelectedEditor()) {
                    action.actionPerformed(new java.awt.event.ActionEvent(editor, 0, actionName));
                    updateSelection();
                    if (settings != null) {
                        defaultSelected = button.isSelected();
                        settings.put("component." + componentName, defaultSelected);
                    }
                }
            });
        }

        private void applyDefault(JEditorPane target) {
            if (defaultSelected != null && target.getEditorKit() instanceof DefaultSyntaxKit kit
                    && kit.isComponentInstalled(target, componentName) != defaultSelected) {
                kit.toggleComponent(target, componentName);
            }
        }

        private void bind(JEditorPane selected) {
            if (action != null) {
                action.removePropertyChangeListener(selectedChanged);
            }
            editor = selected;
            action = editor == null ? null : editor.getActionMap().get(actionName);
            if (!(editor != null && editor.getEditorKit() instanceof DefaultSyntaxKit)) {
                action = null;
            }
            button.setEnabled(action != null);
            Object key = action == null ? null : action.getValue(Action.ACCELERATOR_KEY);
            String hot = key instanceof KeyStroke ks ? " (" + ActionUtils.keyStrokeText(ks) + ")" : "";
            button.setToolTipText(description + hot);
            updateSelection();
            if (action != null) {
                action.putValue(Action.SELECTED_KEY, button.isSelected());
                action.addPropertyChangeListener(selectedChanged);
            }
        }

        private void updateSelection() {
            boolean installed = action != null && editor.getEditorKit() instanceof DefaultSyntaxKit kit
                    && kit.isComponentInstalled(editor, componentName);
            button.setSelected(installed);
        }
    }

    /** FlatLaf light or dark, if it is on the class path (otherwise the default look and feel stays). */
    private static void setLookAndFeel(boolean dark) {
        try {
            UIManager.setLookAndFeel(dark ? "com.formdev.flatlaf.FlatDarkLaf" : "com.formdev.flatlaf.FlatLightLaf");
        } catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException | LinkageError ex) {
            // the default look and feel
        }
    }

    private static void chooseFolder(Workspace ws, JFrame frame, WorkspaceSession session) {
        JFileChooser fc = new JFileChooser(ws.getRoot().toFile());
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (fc.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            Path folder = fc.getSelectedFile().toPath();
            if (session == null) {
                ws.setRoot(folder);
            } else if (!session.switchTo(folder)) {
                return;
            }
            frame.setTitle("Workspace: " + ws.getRoot());
        }
    }

    /** "Default" and the available themes; the tooltip says what choosing one does. */
    private static javax.swing.JComboBox<String> themeBox() {
        java.util.List<String> names = new java.util.ArrayList<>();
        names.add("Default");
        names.addAll(DefaultSyntaxKit.getThemes());
        javax.swing.JComboBox<String> box = new javax.swing.JComboBox<>(names.toArray(new String[0]));
        box.setToolTipText("Token colors; a dark theme switches to dark mode, a light one to light");
        box.setFocusable(false);
        box.setMaximumSize(box.getPreferredSize());
        return box;
    }

    private static JToggleButton toggle(String text, Icon icon, String tip) {
        JToggleButton b = new JToggleButton(icon);
        b.setName(text);
        b.getAccessibleContext().setAccessibleName(text);
        b.setToolTipText(tip);
        b.setFocusable(false);
        return b;
    }

    private static JButton button(String text, String tip, Action action, java.awt.event.ActionListener l) {
        JButton b = action != null ? new JButton(action) : new JButton(text);
        b.setText(text);
        b.setFocusable(false);
        if (l != null) {
            b.addActionListener(l);
        }
        Object key = action == null ? null : action.getValue(Action.ACCELERATOR_KEY);
        String hot = key instanceof KeyStroke ks ? " (" + jsyntaxpane.actions.ActionUtils.keyStrokeText(ks) + ")" : "";
        b.setToolTipText(tip != null ? tip : text + hot);
        return b;
    }

    private static void applyOptions(JEditorPane editor, boolean wrap, boolean rainbow, boolean tabs) {
        DefaultSyntaxKit.setWordWrap(editor, wrap);
        DefaultSyntaxKit.setRainbowBrackets(editor, rainbow);
        ActionUtils.setUseTabs(editor, tabs);
    }

    private static final class EditorOptions {
        private boolean wrap = DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class).getBoolean("WordWrap", false);
        private boolean rainbow = DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class).getBoolean("RainbowBrackets", false);
        private boolean tabs;
    }
}
