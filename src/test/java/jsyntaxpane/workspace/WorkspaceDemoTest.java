package jsyntaxpane.workspace;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import jsyntaxpane.DefaultSyntaxKit;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.actions.ActionUtils;
import jsyntaxpane.components.BreadcrumbBar;
import jsyntaxpane.components.BreadcrumbComponent;
import jsyntaxpane.components.MinimapComponent;
import jsyntaxpane.components.OutlineComponent;
import jsyntaxpane.components.OutlinePanel;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceDemoTest {
    @TempDir
    Path dir;

    @Test
    void themeAndLanguageChangesPreserveUndoRedoAndSelection() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path file = Files.writeString(dir.resolve("One.java"), "class One {}\n");
        SwingUtilities.invokeAndWait(() -> {
            try {
                DefaultSyntaxKit.initKit();
                EditorTab tab = new EditorTab(file, "text/java", 1024, false);
                SyntaxDocument doc = (SyntaxDocument) tab.editor.getDocument();
                doc.insertString(doc.getLength(), "def hello():\n    pass\n", null);
                String beforeSecondEdit = tab.editor.getText();
                doc.insertString(doc.getLength(), "# comment\n", null);
                doc.doUndo();
                assertTrue(doc.canUndo());
                assertTrue(doc.canRedo());
                tab.editor.getCaret().setDot(8);
                tab.editor.getCaret().moveDot(2);
                tab.setDark(true);
                tab.setContentType("text/python");
                assertSame(doc, tab.editor.getDocument());
                assertEquals(2, tab.editor.getCaret().getDot());
                assertEquals(8, tab.editor.getCaret().getMark());
                assertTrue(tab.isModified());
                assertTrue(doc.canUndo());
                assertTrue(doc.canRedo());
                assertTrue(tab.editor.getActionMap().get("undo").isEnabled());
                assertTrue(tab.editor.getActionMap().get("redo").isEnabled());
                assertEquals(jsyntaxpane.TokenType.KEYWORD, doc.getTokenAt(beforeSecondEdit.indexOf("def")).type());
                doc.doRedo();
                assertEquals(beforeSecondEdit + "# comment\n", tab.editor.getText());
                doc.doUndo();
                doc.doUndo();
                assertEquals("class One {}\n", tab.editor.getText());
                doc.doRedo();
                assertEquals(beforeSecondEdit, tab.editor.getText());
            } catch (java.io.IOException | javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    void incompatibleKitDoesNotDiscardTheExistingDocument() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path file = Files.writeString(dir.resolve("One.java"), "class One {}\n");
        SwingUtilities.invokeAndWait(() -> {
            try {
                DefaultSyntaxKit.initKit();
                EditorTab tab = new EditorTab(file, "text/java", 1024, false);
                SyntaxDocument doc = (SyntaxDocument) tab.editor.getDocument();
                doc.insertString(doc.getLength(), "// edit\n", null);
                tab.editor.select(2, 7);
                assertThrows(UnsupportedOperationException.class, () -> tab.setContentType("text/html"));
                assertSame(doc, tab.editor.getDocument());
                assertEquals("text/java", tab.editor.getContentType());
                assertEquals(2, tab.editor.getSelectionStart());
                assertEquals(7, tab.editor.getSelectionEnd());
                assertTrue(doc.canUndo());
                doc.doUndo();
                assertEquals("class One {}\n", tab.editor.getText());
            } catch (java.io.IOException | javax.swing.text.BadLocationException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    void toolbarTracksPerTabWrapAndStatusBarIndentation() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path first = Files.writeString(dir.resolve("One.java"), "class One {}\n");
        Path second = Files.writeString(dir.resolve("Two.java"), "class Two {}\n");
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = WorkspaceDemo.createFrame(dir);
            try {
                Workspace ws = find(frame, Workspace.class, null);
                JToggleButton wrap = find(frame, JToggleButton.class, "Wrap");
                JToggleButton tabs = find(frame, JToggleButton.class, "Tabs");
                JEditorPane one = ws.openFile(first);
                JEditorPane two = ws.openFile(second);
                ws.openFile(first);
                Action toggleWrap = one.getActionMap().get("toggle-word-wrap");
                toggleWrap.actionPerformed(new java.awt.event.ActionEvent(one, 0, "toggle-word-wrap"));
                assertTrue(wrap.isSelected());
                assertTrue(DefaultSyntaxKit.isWordWrap(one));
                assertFalse(DefaultSyntaxKit.isWordWrap(two));
                TabStatusBar status = find((Container) ws.getTabs().getSelectedComponent(), TabStatusBar.class, null);
                JPopupMenu menu = status.indentMenu();
                ((JMenuItem) menu.getComponent(1)).doClick();
                assertTrue(tabs.isSelected());
                assertTrue(ActionUtils.usesTabs(one));
                assertFalse(ActionUtils.usesTabs(two));
                ws.openFile(second);
                assertFalse(wrap.isSelected());
                assertFalse(tabs.isSelected());
                ws.openFile(first);
                assertTrue(wrap.isSelected());
                assertTrue(tabs.isSelected());
                ws.setDark(true);
                assertTrue(wrap.isSelected());
                assertTrue(tabs.isSelected());
                assertTrue(ActionUtils.usesTabs(one));
                assertFalse(ActionUtils.usesTabs(two));
                javax.swing.AbstractButton python = findWhere(status.languageMenu(), javax.swing.AbstractButton.class,
                        b -> "Python".equals(b.getText()));
                assertNotNull(python);
                python.doClick();
                assertEquals("text/python", one.getContentType());
                assertTrue(DefaultSyntaxKit.isWordWrap(one));
                assertTrue(ActionUtils.usesTabs(one));
                assertFalse(ActionUtils.usesTabs(two));
                tabs.doClick();
                assertFalse(ActionUtils.usesTabs(one));
                assertFalse(ActionUtils.usesTabs(two));
                assertTrue(statusTexts(status).contains("Spaces: 4"));
                tabs.doClick();
                assertTrue(ActionUtils.usesTabs(one));
                assertTrue(ActionUtils.usesTabs(two));
                assertTrue(statusTexts(status).contains("Tabs"));
            } catch (java.io.IOException ex) {
                throw new AssertionError(ex);
            } finally {
                frame.dispose();
            }
        });
    }

    private static java.util.List<String> statusTexts(Container parent) {
        java.util.List<String> texts = new java.util.ArrayList<>();
        for (Component child : parent.getComponents()) {
            if (child instanceof javax.swing.JLabel label) {
                texts.add(label.getText());
            } else if (child instanceof Container container) {
                texts.addAll(statusTexts(container));
            }
        }
        return texts;
    }

    private static JMenuItem findMenuItem(Container parent, String text) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JMenuItem item && text.equals(item.getText())) {
                return item;
            }
            if (child instanceof Container container) {
                JMenuItem found = findMenuItem(container, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @Test
    void componentButtonsFollowEachTabAndKeyboardActions() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path first = Files.writeString(dir.resolve("One.java"), "class One {}\n");
        Path second = Files.writeString(dir.resolve("two.py"), "def two():\n    pass\n");
        Path third = Files.writeString(dir.resolve("three.json"), "{}\n");
        JFrame[] frame = new JFrame[1];
        Workspace[] workspace = new Workspace[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame[0] = WorkspaceDemo.createFrame(dir);
                workspace[0] = find(frame[0], Workspace.class, null);
                Workspace ws = workspace[0];
                JToggleButton outline = find(frame[0], JToggleButton.class, "Outline");
                JToggleButton breadcrumbs = find(frame[0], JToggleButton.class, "Breadcrumbs");
                JToggleButton minimap = find(frame[0], JToggleButton.class, "Minimap");
                assertFalse(outline.isEnabled());
                assertFalse(breadcrumbs.isEnabled());
                assertFalse(minimap.isEnabled());
                try {
                    JEditorPane editor = ws.openFile(first);
                    DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
                    assertTrue(outline.isEnabled());
                    assertTrue(breadcrumbs.isEnabled());
                    assertTrue(minimap.isEnabled());
                    assertTrue(outline.getToolTipText().contains(ActionUtils.keyStrokeText(
                            (KeyStroke) editor.getActionMap().get("toggle-outline").getValue(Action.ACCELERATOR_KEY))));
                    outline.doClick();
                    breadcrumbs.doClick();
                    minimap.doClick();
                    assertTrue(outline.isSelected());
                    assertTrue(breadcrumbs.isSelected());
                    assertTrue(minimap.isSelected());
                    assertTrue(kit.isComponentInstalled(editor, OutlineComponent.class.getName()));
                    assertTrue(kit.isComponentInstalled(editor, BreadcrumbComponent.class.getName()));
                    assertTrue(kit.isComponentInstalled(editor, MinimapComponent.class.getName()));
                    assertNotNull(find(ws, OutlinePanel.class, null));
                    assertNotNull(find(ws, BreadcrumbBar.class, null));
                    outline.doClick();
                    assertTrue(SwingUtilities.isDescendingFrom(editor, ws));
                    assertNotNull(find(ws, BreadcrumbBar.class, null));
                    assertTrue(kit.isComponentInstalled(editor, MinimapComponent.class.getName()));
                    outline.doClick();
                    assertNotNull(find(ws, OutlinePanel.class, null));

                    JEditorPane other = ws.openFile(second);
                    assertFalse(outline.isSelected());
                    assertFalse(breadcrumbs.isSelected());
                    assertFalse(minimap.isSelected());
                    Action action = other.getActionMap().get("toggle-minimap");
                    action.actionPerformed(new java.awt.event.ActionEvent(other, 0, "toggle-minimap"));
                    assertTrue(minimap.isSelected(), "Keyboard action updates the toolbar");
                    ws.openFile(first);
                    assertTrue(outline.isSelected());
                    assertTrue(breadcrumbs.isSelected());
                    assertTrue(minimap.isSelected());
                    ws.setDark(true);
                } catch (java.io.IOException ex) {
                    throw new AssertionError(ex);
                }
            });
            SwingUtilities.invokeAndWait(() -> {
                Workspace ws = workspace[0];
                JEditorPane editor = ws.getEditor(first);
                DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
                for (String component : new String[] {OutlineComponent.class.getName(),
                    BreadcrumbComponent.class.getName(), MinimapComponent.class.getName()}) {
                    assertTrue(kit.isComponentInstalled(editor, component), component + " survives theme changes");
                }
                assertTrue(SwingUtilities.isDescendingFrom(editor, ws));
                assertNotNull(find(ws, OutlinePanel.class, null));
                assertNotNull(find(ws, BreadcrumbBar.class, null));
                assertTrue(find(frame[0], JToggleButton.class, "Outline").isSelected());
                assertTrue(find(frame[0], JToggleButton.class, "Breadcrumbs").isSelected());
                assertTrue(find(frame[0], JToggleButton.class, "Minimap").isSelected());
                try {
                    ws.openFile(third);
                } catch (java.io.IOException ex) {
                    throw new AssertionError(ex);
                }
                assertFalse(find(frame[0], JToggleButton.class, "Outline").isEnabled());
                assertFalse(find(frame[0], JToggleButton.class, "Breadcrumbs").isEnabled());
                assertTrue(find(frame[0], JToggleButton.class, "Minimap").isEnabled());
                assertTrue(ws.closeFile(third));
                assertTrue(ws.closeFile(first));
                assertTrue(ws.closeFile(second));
                assertFalse(find(frame[0], JToggleButton.class, "Outline").isEnabled());
            });
        } finally {
            if (frame[0] != null) {
                SwingUtilities.invokeAndWait(frame[0]::dispose);
            }
        }
    }

    @Test
    void changingLanguagePreservesSupportedDockedComponents() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path file = Files.writeString(dir.resolve("One.java"), "class One {}\n");
        SwingUtilities.invokeAndWait(() -> {
            try {
                DefaultSyntaxKit.initKit();
                EditorTab tab = new EditorTab(file, "text/java", 1024, false);
                javax.swing.JPanel parent = new javax.swing.JPanel(new java.awt.BorderLayout());
                parent.add(tab.view);
                DefaultSyntaxKit kit = (DefaultSyntaxKit) tab.editor.getEditorKit();
                for (String component : new String[] {OutlineComponent.class.getName(),
                    BreadcrumbComponent.class.getName(), MinimapComponent.class.getName()}) {
                    kit.toggleComponent(tab.editor, component);
                }
                tab.setContentType("text/python");
                kit = (DefaultSyntaxKit) tab.editor.getEditorKit();
                assertTrue(kit.isComponentInstalled(tab.editor, OutlineComponent.class.getName()));
                assertTrue(kit.isComponentInstalled(tab.editor, BreadcrumbComponent.class.getName()));
                assertTrue(kit.isComponentInstalled(tab.editor, MinimapComponent.class.getName()));
                assertEquals("class One {}\n", tab.editor.getText());
                tab.setContentType("text/json");
                kit = (DefaultSyntaxKit) tab.editor.getEditorKit();
                assertFalse(kit.isComponentInstalled(tab.editor, OutlineComponent.class.getName()));
                assertFalse(kit.isComponentInstalled(tab.editor, BreadcrumbComponent.class.getName()));
                assertTrue(kit.isComponentInstalled(tab.editor, MinimapComponent.class.getName()));
            } catch (java.io.IOException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    @Test
    void shortcutsAndToolbarFollowTheSelectedEditor() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path first = Files.writeString(dir.resolve("One.java"), "class One {}\n");
        Path second = Files.writeString(dir.resolve("two.py"), "print(2)\n");
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = WorkspaceDemo.createFrame(dir);
            try {
                Workspace ws = find(frame, Workspace.class, null);
                JButton keys = find(frame, JButton.class, "editorKeys");
                JToggleButton wrap = find(frame, JToggleButton.class, "Wrap");
                JToggleButton tabs = find(frame, JToggleButton.class, "Tabs");
                JMenu help = frame.getJMenuBar().getMenu(1);
                JMenuItem editorKeys = help.getItem(1);
                assertNotNull(ws);
                assertNotNull(keys.getIcon());
                assertNotNull(wrap.getIcon());
                assertFalse(keys.isEnabled());
                assertFalse(editorKeys.isEnabled());

                String shortcuts = WorkspaceDemo.workspaceShortcutText(ws);
                for (Action action : new Action[] {ws.getSaveAction(), ws.getSaveAllAction(),
                    ws.getCloseTabAction(), ws.getQuickOpenAction(), ws.getFindInFilesAction()}) {
                    assertTrue(shortcuts.contains(ActionUtils.keyStrokeText((KeyStroke) action.getValue(Action.ACCELERATOR_KEY))));
                    assertTrue(shortcuts.contains(action.getValue(Action.NAME).toString()));
                }
                assertTrue(shortcuts.contains("F5"));
                assertTrue(shortcuts.contains("Enter"));

                wrap.doClick();
                tabs.doClick();
                JEditorPane editor = ws.openFile(first);
                assertTrue(keys.isEnabled());
                assertTrue(editorKeys.isEnabled());
                assertTrue(DefaultSyntaxKit.isWordWrap(editor));
                assertEquals(Boolean.TRUE, editor.getDocument().getProperty(SyntaxDocument.USE_TABS_PROPERTY));
                Action showKeys = editor.getActionMap().get("show-keys");
                assertNotNull(showKeys);
                assertTrue(keys.getToolTipText().contains(
                        ActionUtils.keyStrokeText((KeyStroke) showKeys.getValue(Action.ACCELERATOR_KEY))));
                assertTrue(editorKeys.getText().contains(
                        ActionUtils.keyStrokeText((KeyStroke) showKeys.getValue(Action.ACCELERATOR_KEY))));

                keys.doClick();
                JDialog dialog = null;
                for (Window window : frame.getOwnedWindows()) {
                    if (window instanceof JDialog d && d.isShowing() && "Key bindings".equals(d.getTitle())) {
                        dialog = d;
                    }
                }
                assertNotNull(dialog, "Keys opens the editor's shortcut list");
                dialog.dispose();

                editor.setContentType("text/python");
                assertTrue(keys.isEnabled());
                assertEquals(Boolean.TRUE, editor.getDocument().getProperty(SyntaxDocument.USE_TABS_PROPERTY));
                JEditorPane other = ws.openFile(second);
                assertTrue(DefaultSyntaxKit.isWordWrap(other));
                assertEquals(Boolean.TRUE, other.getDocument().getProperty(SyntaxDocument.USE_TABS_PROPERTY));
                assertTrue(ws.closeFile(second));
                assertTrue(keys.isEnabled());
                assertTrue(ws.closeFile(first));
                assertFalse(keys.isEnabled());
                assertFalse(editorKeys.isEnabled());
            } catch (java.io.IOException ex) {
                throw new AssertionError(ex);
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void themeChoiceAppliesAndSwitchesDarkMode() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Files.writeString(dir.resolve("One.java"), "class One {}\n");
        JFrame[] frame = new JFrame[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                frame[0] = WorkspaceDemo.createFrame(dir);
                @SuppressWarnings("unchecked")
                javax.swing.JComboBox<String> themes = find(frame[0], javax.swing.JComboBox.class, null);
                JToggleButton dark = find(frame[0], JToggleButton.class, "Dark");
                assertNotNull(themes, "the toolbar has a theme box");
                assertEquals("Default", themes.getItemAt(0));
                assertTrue(java.util.stream.IntStream.range(0, themes.getItemCount())
                        .anyMatch(i -> themes.getItemAt(i).equals("monokai")));
                assertFalse(dark.isSelected());
                themes.setSelectedItem("monokai");
                assertEquals("monokai", DefaultSyntaxKit.getTheme());
                assertTrue(dark.isSelected(), "a dark theme turns dark mode on");
                themes.setSelectedItem("solarized-light");
                assertFalse(dark.isSelected(), "a light theme turns it off");
                themes.setSelectedIndex(0);
                assertNull(DefaultSyntaxKit.getTheme());
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                DefaultSyntaxKit.setTheme(null);
                if (frame[0] != null) {
                    frame[0].dispose();
                }
            });
        }
    }

    private static <T extends Component> T find(Container parent, Class<T> type, String name) {
        for (Component child : parent.getComponents()) {
            if (type.isInstance(child) && (name == null || name.equals(child.getName()))) {
                return type.cast(child);
            }
            if (child instanceof Container container) {
                T result = find(container, type, name);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    @Test
    void languagePopupItemsClickThroughAndAreNotMenuItems() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Path file = Files.writeString(dir.resolve("One.java"), "class One {}\n");
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            EditorTab tab;
            try {
                tab = new EditorTab(file, "text/java", 1024, false);
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            }
            JPopupMenu menu = tab.status.languageMenu();
            // menu items inside a panel make the popup close when the mouse enters one
            assertNull(findWhere(menu, JMenuItem.class, x -> true));
            javax.swing.AbstractButton python = findWhere(menu, javax.swing.AbstractButton.class,
                    b -> "Python".equals(b.getText()));
            assertNotNull(python);
            python.doClick();
            assertEquals("text/python", tab.editor.getContentType());
        });
    }

    private static <T extends Component> T findWhere(Container c, Class<T> type, java.util.function.Predicate<T> test) {
        for (Component k : c.getComponents()) {
            if (type.isInstance(k) && test.test(type.cast(k))) {
                return type.cast(k);
            }
            if (k instanceof Container cc) {
                T r = findWhere(cc, type, test);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }
}
