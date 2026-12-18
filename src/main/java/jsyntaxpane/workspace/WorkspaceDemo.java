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
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JEditorPane;
import jsyntaxpane.SyntaxDocument;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import jsyntaxpane.DefaultSyntaxKit;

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
            DefaultSyntaxKit.initKit();
            Path folder = Path.of(args.length > 0 ? args[0] : ".");
            if (!Files.isDirectory(folder)) {
                System.err.println("Not a folder: " + folder);
                System.exit(2);
            }
            Workspace ws = new Workspace(folder);
            ws.addTreeAction("Copy path", p -> Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(p.toString()), null));

            JFrame frame = new JFrame("Workspace: " + ws.getRoot());
            frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
            frame.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(WindowEvent e) {
                    if (ws.closeAll()) {
                        frame.dispose();
                    }
                }
            });
            JToggleButton dark = toggle("Dark", "Dark editors");
            JToggleButton wrap = toggle("Wrap", "Word wrap");
            JToggleButton rainbow = toggle("Rainbow", "Rainbow brackets");
            JToggleButton tabs = toggle("Tabs", "Indent with tabs instead of spaces");
            Runnable apply = () -> {
                for (Path f : ws.getOpenFiles()) {
                    applyOptions(ws.getEditor(f), wrap.isSelected(), rainbow.isSelected(), tabs.isSelected());
                }
            };
            ws.addWorkspaceListener(new WorkspaceListener() {
                @Override
                public void fileOpened(Workspace w, Path file, JEditorPane editor) {
                    applyOptions(editor, wrap.isSelected(), rainbow.isSelected(), tabs.isSelected());
                }

                @Override
                public void editorReplaced(Workspace w, Path file, JEditorPane editor) {
                    applyOptions(editor, wrap.isSelected(), rainbow.isSelected(), tabs.isSelected());
                }
            });
            dark.addActionListener(e -> {
                setLookAndFeel(dark.isSelected());          // the whole window first: the editors take their colors from it
                SwingUtilities.updateComponentTreeUI(frame);
                SwingUtilities.updateComponentTreeUI(ws.getTreeMenu());
                ws.setDark(dark.isSelected());
            });
            wrap.addActionListener(e -> apply.run());
            rainbow.addActionListener(e -> apply.run());
            tabs.addActionListener(e -> apply.run());
            JToolBar tools = new JToolBar();
            tools.setFloatable(false);
            tools.add(button("Open", "Open folder", null, e -> chooseFolder(ws, frame)));
            tools.add(button("Save", null, ws.getSaveAction(), null));
            tools.add(button("Save All", null, ws.getSaveAllAction(), null));
            tools.addSeparator();
            tools.add(button("Quick Open", null, ws.getQuickOpenAction(), null));
            tools.add(button("Find in Files", null, ws.getFindInFilesAction(), null));
            tools.addSeparator();
            tools.add(dark);
            tools.add(wrap);
            tools.add(rainbow);
            tools.add(tabs);
            tools.addSeparator();
            tools.add(button("Keys", "Keyboard shortcuts of the editor (F1)", null, e -> {
                JEditorPane ed = ws.getSelectedEditor();
                Action keys = ed == null ? null : ed.getActionMap().get("show-keys");
                if (keys != null) {
                    keys.actionPerformed(new java.awt.event.ActionEvent(ed, 0, "show-keys"));
                }
            }));
            frame.add(tools, java.awt.BorderLayout.NORTH);

            JMenuBar bar = new JMenuBar();
            JMenu file = new JMenu("File");
            JMenuItem openFolder = new JMenuItem("Open Folder...");
            openFolder.addActionListener(e -> chooseFolder(ws, frame));
            javax.swing.JCheckBoxMenuItem trim = new javax.swing.JCheckBoxMenuItem("Trim trailing whitespace on save");
            trim.addActionListener(e -> ws.setTrimOnSave(trim.isSelected()));
            javax.swing.JCheckBoxMenuItem newline = new javax.swing.JCheckBoxMenuItem("Final newline on save");
            newline.addActionListener(e -> ws.setFinalNewlineOnSave(newline.isSelected()));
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
            file.add(ws.getFindInFilesAction());
            file.addSeparator();
            file.add(quit);
            bar.add(file);
            frame.setJMenuBar(bar);
            frame.add(ws);
            frame.setSize(1100, 750);
            frame.setLocationByPlatform(true);
            frame.setVisible(true);
        });
    }

    /** FlatLaf light or dark, if it is on the class path (otherwise the default look and feel stays). */
    private static void setLookAndFeel(boolean dark) {
        try {
            UIManager.setLookAndFeel(dark ? "com.formdev.flatlaf.FlatDarkLaf" : "com.formdev.flatlaf.FlatLightLaf");
        } catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException | LinkageError ex) {
            // the default look and feel
        }
    }

    private static void chooseFolder(Workspace ws, JFrame frame) {
        JFileChooser fc = new JFileChooser(ws.getRoot().toFile());
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (fc.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            ws.setRoot(fc.getSelectedFile().toPath());
            frame.setTitle("Workspace: " + ws.getRoot());
        }
    }

    private static JToggleButton toggle(String text, String tip) {
        JToggleButton b = new JToggleButton(text);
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
        editor.getDocument().putProperty(SyntaxDocument.USE_TABS_PROPERTY, tabs);
    }
}
