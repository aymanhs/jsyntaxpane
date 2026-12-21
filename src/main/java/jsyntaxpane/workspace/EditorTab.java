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

import java.awt.BorderLayout;
import java.awt.Color;
import java.beans.PropertyChangeEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.Document;
import jsyntaxpane.DefaultSyntaxKit;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.components.BreadcrumbComponent;
import jsyntaxpane.components.MinimapComponent;
import jsyntaxpane.components.OutlineComponent;

/** One open file: its editor, its line ending, and whether it has unsaved changes. */
final class EditorTab {

    private static final String[][] DOCKED_COMPONENTS = {
        {"toggle-outline", OutlineComponent.class.getName()},
        {"toggle-breadcrumbs", BreadcrumbComponent.class.getName()},
        {"toggle-sticky-scroll", jsyntaxpane.components.StickyScrollComponent.class.getName()},
        {"toggle-minimap", MinimapComponent.class.getName()}
    };

    final Path path;
    final JEditorPane editor = new JEditorPane();
    final JScrollPane scroll = new JScrollPane(editor);
    /** What goes in the tab: the editor over its status bar. */
    final JPanel view = new JPanel(new BorderLayout());
    TabStatusBar status;
    /** Called when the editor gets a new document (language or dark mode changed). */
    Runnable documentReplaced = () -> { };
    private String eol;
    private boolean bom;
    private long stamp;
    private long size;
    private boolean modified;
    private boolean changingKit;
    private JLabel titleLabel;
    private String displayName;
    private final DocumentListener changes = new DocumentListener() {
        @Override public void insertUpdate(DocumentEvent e) { setModified(true); }
        @Override public void removeUpdate(DocumentEvent e) { setModified(true); }
        @Override public void changedUpdate(DocumentEvent e) { }
    };

    /** Reads the file into a new editor of the given content type. */
    EditorTab(Path path, String contentType, long maxSize, boolean dark) throws IOException {
        this.path = path;
        String text = decode(TextFiles.read(path, maxSize));
        remember();

        applyColors(dark);
        // the scroll pane exists already, so the kit can add the line numbers to it
        editor.setContentType(contentType);
        editor.setText(text);
        editor.setCaretPosition(0);
        clearUndos();
        status = new TabStatusBar(this);
        view.add(scroll, BorderLayout.CENTER);
        view.add(status, BorderLayout.SOUTH);
        editor.getDocument().addDocumentListener(changes);
        editor.addPropertyChangeListener("document", this::documentSwapped);
    }

    /** Strips the BOM, notes the line ending, and returns the text with \n line ends. */
    private String decode(String text) {
        bom = text.startsWith("\uFEFF");
        if (bom) {
            text = text.substring(1);
        }
        eol = text.contains("\r\n") ? "\r\n" : text.contains("\r") && !text.contains("\n") ? "\r" : "\n";
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private void remember() {
        try {
            stamp = Files.getLastModifiedTime(path).toMillis();
            size = Files.size(path);
        } catch (IOException ex) {
            stamp = 0;
            size = -1;
        }
    }

    /** True if the file on disk is not what we last read or wrote (a deleted file does not count). */
    boolean changedOnDisk() {
        try {
            return Files.getLastModifiedTime(path).toMillis() != stamp || Files.size(path) != size;
        } catch (IOException ex) {
            return false;
        }
    }

    /** Replaces the text with what is on disk; the tab is unmodified afterwards. */
    void reload(long maxSize) throws IOException {
        String text = decode(TextFiles.read(path, maxSize));
        remember();
        int caret = editor.getCaretPosition();
        editor.setText(text);
        restore(caret, false);
    }

    /** Keeps our text but accepts the disk version as seen, so we ask no more until it changes again. */
    void ignoreDiskChange() {
        remember();
    }

    private void documentSwapped(PropertyChangeEvent e) {
        if (e.getOldValue() instanceof Document old) {
            old.removeDocumentListener(changes);
        }
        if (e.getNewValue() instanceof Document doc) {
            doc.addDocumentListener(changes);
        }
        if (!changingKit) {
            status.update();
            documentReplaced.run();
        }
    }

    private void applyColors(boolean dark) {
        if (dark) {
            editor.setBackground(new Color(0x1e1e1e));
            editor.setForeground(new Color(0xd4d4d4));
        } else {
            editor.setBackground(UIManager.getColor("EditorPane.background"));
            editor.setForeground(UIManager.getColor("EditorPane.foreground"));
        }
    }

    private void clearUndos() {
        if (editor.getDocument() instanceof SyntaxDocument sdoc) {
            sdoc.clearUndos();      // Ctrl+Z must not undo the load
        }
    }

    /** Dark or light editor colors; reinstall the kit so its components take the new colors. */
    void setDark(boolean dark) {
        applyColors(dark);
        replaceKit(() -> editor.setEditorKit(editor.getEditorKit()));
    }

    /** Highlights the file as another language, keeping its text. */
    void setContentType(String type) {
        if (type.equals(editor.getContentType())) {
            return;
        }
        if (!(editor.getDocument() instanceof SyntaxDocument doc)
                || !(editor.getEditorKitForContentType(type) instanceof DefaultSyntaxKit kit)
                || !kit.createDefaultDocument().getClass().isInstance(doc)) {
            throw new UnsupportedOperationException("Cannot preserve undo history when changing to this language.");
        }
        replaceKit(() -> {
            editor.setContentType(type);
            ((DefaultSyntaxKit) editor.getEditorKit()).applyLexer(doc);
        });
    }

    private void replaceKit(Runnable install) {
        Document doc = editor.getDocument();
        int dot = editor.getCaret().getDot();
        int mark = editor.getCaret().getMark();
        boolean wasModified = modified;
        List<String[]> docked = dockedComponents();
        changingKit = true;
        try {
            install.run();
        } finally {
            try {
                if (editor.getDocument() != doc) {
                    editor.setDocument(doc);
                }
            } finally {
                changingKit = false;
            }
        }
        editor.getCaret().setDot(mark);
        editor.getCaret().moveDot(dot);
        setModified(wasModified);
        status.update();
        restoreDockedComponents(docked);
        documentReplaced.run();
    }

    private List<String[]> dockedComponents() {
        List<String[]> docked = new ArrayList<>();
        if (editor.getEditorKit() instanceof DefaultSyntaxKit kit) {
            for (String[] component : DOCKED_COMPONENTS) {
                if (kit.isComponentInstalled(editor, component[1])) {
                    docked.add(component);
                }
            }
        }
        return docked;
    }

    private void restoreDockedComponents(List<String[]> docked) {
        if (editor.getEditorKit() instanceof DefaultSyntaxKit kit) {
            for (String[] component : docked) {
                if (editor.getActionMap().get(component[0]) != null
                        && !kit.isComponentInstalled(editor, component[1])) {
                    kit.installComponent(editor, component[1]);
                }
            }
        }
    }

    private void restore(int caret, boolean wasModified) {
        editor.setCaretPosition(Math.min(caret, editor.getDocument().getLength()));
        clearUndos();
        setModified(wasModified);
        status.update();
    }

    void save() throws IOException {
        String text = editor.getText().replace("\r\n", "\n").replace("\n", eol);
        Files.writeString(path, bom ? "\uFEFF" + text : text);
        remember();
        setModified(false);
    }

    String lineEnding() {
        return eol;
    }

    /** Line ending used when saving: "\n", "\r\n" or "\r"; counts as a change. */
    void setLineEnding(String value) {
        if (!value.equals(eol)) {
            eol = value;
            setModified(true);
            status.update();
        }
    }

    String encodingName() {
        return bom ? "UTF-8 BOM" : "UTF-8";
    }

    boolean isModified() {
        return modified;
    }

    String name() {
        Path fn = path.getFileName();
        return fn == null ? path.toString() : fn.toString();
    }

    String title() {
        String text = displayName == null ? name() : displayName;
        return modified ? text + " *" : text;
    }

    void setDisplayName(String text) {
        displayName = text;
        if (titleLabel != null) {
            titleLabel.setText(title());
        }
    }

    void setTitleLabel(JLabel label) {
        titleLabel = label;
        label.setText(title());
    }

    private void setModified(boolean value) {
        modified = value;
        if (titleLabel != null) {
            titleLabel.setText(title());
        }
    }
}
