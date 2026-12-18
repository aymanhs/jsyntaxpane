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
import java.awt.FlowLayout;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;
import javax.swing.text.Element;
import jsyntaxpane.actions.ActionUtils;

/**
 * The status line under a {@link Workspace} tab: cursor position, selection, indentation, language, line ending
 * and encoding. Applications can add their own items with {@link #addLeading} and {@link #addTrailing}.
 */
public final class TabStatusBar extends JPanel {

    private final EditorTab tab;
    private final JLabel position = label("Cursor line and column");
    private final JLabel selection = label("Selection");
    private final JLabel indent = label("Indentation");
    private final JLabel language = label("Language");
    private final JLabel eol = label("Line endings");
    private final JLabel encoding = label("Encoding");
    private final JPanel left = strip(FlowLayout.LEFT);
    private final JPanel right = strip(FlowLayout.RIGHT);

    TabStatusBar(EditorTab tab) {
        super(new BorderLayout());
        this.tab = tab;
        left.add(position);
        left.add(selection);
        right.add(indent);
        right.add(language);
        right.add(eol);
        right.add(encoding);
        add(left, BorderLayout.WEST);
        add(right, BorderLayout.EAST);
        Color line = UIManager.getColor("Separator.foreground");
        setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, line != null ? line : Color.GRAY));
        tab.editor.addCaretListener(e -> update());
        update();
    }

    /** Adds a component after the position and selection. */
    public void addLeading(JComponent c) {
        left.add(c);
        revalidate();
    }

    /** Adds a component before the indentation, language, line ending and encoding. */
    public void addTrailing(JComponent c) {
        right.add(c, 0);
        revalidate();
    }

    private JLabel label(String tip) {
        JLabel l = new JLabel(" ");
        l.setFont(l.getFont().deriveFont(l.getFont().getSize2D() - 1f));
        l.setToolTipText(tip);
        return l;
    }

    private static JPanel strip(int align) {
        JPanel p = new JPanel(new FlowLayout(align, 14, 2));
        p.setOpaque(false);
        return p;
    }

    /** Refreshes the labels (they follow the caret by themselves; call after changing indentation settings). */
    public void update() {
        JEditorPane e = tab.editor;
        Element root = e.getDocument().getDefaultRootElement();
        int dot = e.getCaret().getDot();
        int ln = root.getElementIndex(dot);
        int col = dot - root.getElement(ln).getStartOffset();
        position.setText("Ln " + (ln + 1) + ", Col " + (col + 1));

        int start = e.getSelectionStart();
        int end = e.getSelectionEnd();
        if (start == end) {
            selection.setText("");
        } else {
            int lines = root.getElementIndex(end) - root.getElementIndex(start) + 1;
            selection.setText((end - start) + " selected" + (lines > 1 ? ", " + lines + " lines" : ""));
        }
        indent.setText(ActionUtils.usesTabs(e) ? "Tabs" : "Spaces: " + ActionUtils.getTabSize(e));
        language.setText(ContentTypes.displayName(e.getContentType()));
        language.setToolTipText(e.getContentType());
        eol.setText(switch (tab.lineEnding()) {
            case "\r\n" -> "CRLF";
            case "\r" -> "CR";
            default -> "LF";
        });
        encoding.setText(tab.encodingName());
    }
}
