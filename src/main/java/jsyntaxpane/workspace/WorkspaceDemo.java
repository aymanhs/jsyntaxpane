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
            try {
                UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf");   // if it is on the class path
            } catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException | LinkageError ex) {
                // the default look and feel
            }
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
            JMenuBar bar = new JMenuBar();
            JMenu file = new JMenu("File");
            JMenuItem openFolder = new JMenuItem("Open Folder...");
            openFolder.addActionListener(e -> {
                JFileChooser fc = new JFileChooser(ws.getRoot().toFile());
                fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                if (fc.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                    ws.setRoot(fc.getSelectedFile().toPath());
                    frame.setTitle("Workspace: " + ws.getRoot());
                }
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
            file.add(quit);
            bar.add(file);
            frame.setJMenuBar(bar);
            frame.add(ws);
            frame.setSize(1100, 750);
            frame.setLocationByPlatform(true);
            frame.setVisible(true);
        });
    }
}
