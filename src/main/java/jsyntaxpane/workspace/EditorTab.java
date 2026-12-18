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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JEditorPane;
import java.awt.BorderLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import jsyntaxpane.SyntaxDocument;

/** One open file: its editor, its line ending, and whether it has unsaved changes. */
final class EditorTab {

    final Path path;
    final JEditorPane editor = new JEditorPane();
    final JScrollPane scroll = new JScrollPane(editor);
    /** What goes in the tab: the editor over its status bar. */
    final JPanel view = new JPanel(new BorderLayout());
    TabStatusBar status;
    private final String eol;
    private final boolean bom;
    private boolean modified;
    private JLabel titleLabel;

    /** Reads the file into a new editor of the given content type. */
    EditorTab(Path path, String contentType, long maxSize) throws IOException {
        this.path = path;
        long size = Files.size(path);
        if (size > maxSize) {
            throw new IOException(path.getFileName() + " is too large to edit here (" + size / 1024 / 1024 + " MB)");
        }
        byte[] bytes = Files.readAllBytes(path);
        for (int i = 0; i < Math.min(bytes.length, 8000); i++) {
            if (bytes[i] == 0) {
                throw new IOException(path.getFileName() + " is a binary file");
            }
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException ex) {
            throw new IOException(path.getFileName() + " is not a UTF-8 text file");
        }
        bom = text.startsWith("\uFEFF");
        if (bom) {
            text = text.substring(1);
        }
        eol = text.contains("\r\n") ? "\r\n" : text.contains("\r") && !text.contains("\n") ? "\r" : "\n";
        text = text.replace("\r\n", "\n").replace('\r', '\n');

        // the scroll pane first, so the kit can add the line numbers to it
        editor.setContentType(contentType);
        editor.setText(text);
        editor.setCaretPosition(0);
        if (editor.getDocument() instanceof SyntaxDocument sdoc) {
            sdoc.clearUndos();      // Ctrl+Z must not undo the load
        }
        status = new TabStatusBar(this);
        view.add(scroll, BorderLayout.CENTER);
        view.add(status, BorderLayout.SOUTH);
        editor.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { changed(); }
            @Override public void removeUpdate(DocumentEvent e) { changed(); }
            @Override public void changedUpdate(DocumentEvent e) { }
        });
    }

    void save() throws IOException {
        String text = editor.getText().replace("\r\n", "\n").replace("\n", eol);
        Files.writeString(path, bom ? "\uFEFF" + text : text);
        setModified(false);
    }

    String lineEnding() {
        return eol;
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
        return modified ? name() + " *" : name();
    }

    void setTitleLabel(JLabel label) {
        titleLabel = label;
        label.setText(title());
    }

    private void changed() {
        setModified(true);
    }

    private void setModified(boolean value) {
        modified = value;
        if (titleLabel != null) {
            titleLabel.setText(title());
        }
    }
}
