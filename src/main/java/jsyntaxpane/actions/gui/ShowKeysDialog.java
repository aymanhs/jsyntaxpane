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
package jsyntaxpane.actions.gui;

import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.swing.Action;
import javax.swing.InputMap;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.table.DefaultTableModel;
import jsyntaxpane.actions.ActionUtils;
import jsyntaxpane.util.SwingUtils;

/**
 * Lists the key bindings the editor kit installed (the ones that are easy to miss): the keys, the action name
 * and its description. Sortable; Esc closes.
 */
public class ShowKeysDialog extends JDialog implements EscapeListener {

    public ShowKeysDialog(JEditorPane editor) {
        super(javax.swing.SwingUtilities.getWindowAncestor(editor), "Key bindings", ModalityType.MODELESS);
        DefaultTableModel model = new DefaultTableModel(new Object[] {"Keys", "Action", "Description"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        for (String[] row : bindings(editor)) {
            model.addRow(row);
        }
        JTable table = new JTable(model);
        table.setAutoCreateRowSorter(true);
        table.setFont(editor.getFont());
        table.setRowHeight(table.getFontMetrics(table.getFont()).getHeight() + 4);
        table.getColumnModel().getColumn(0).setPreferredWidth(220);
        table.getColumnModel().getColumn(1).setPreferredWidth(160);
        table.getColumnModel().getColumn(2).setPreferredWidth(260);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(700, 420));
        getContentPane().add(scroll);
        pack();
        setLocationRelativeTo(editor);
        SwingUtils.addEscapeListener(this);
    }

    /**
     * Rows of {keys, action name, description} for the bindings the kit put in the editor's input map, one row per
     * action (several keys are comma separated), sorted by action name.
     */
    public static List<String[]> bindings(JEditorPane editor) {
        InputMap imap = editor.getInputMap(JEditorPane.WHEN_FOCUSED);
        Map<String, List<String>> keysByAction = new TreeMap<>();
        KeyStroke[] keys = imap.keys();
        if (keys != null) {
            for (KeyStroke ks : keys) {
                Object name = imap.get(ks);
                if (name != null) {
                    keysByAction.computeIfAbsent(name.toString(), k -> new ArrayList<>()).add(ActionUtils.keyStrokeText(ks));
                }
            }
        }
        List<String[]> rows = new ArrayList<>();
        keysByAction.forEach((name, list) -> {
            list.sort(null);
            Action action = editor.getActionMap().get(name);
            Object desc = null;
            if (action != null) {
                desc = action.getValue(Action.SHORT_DESCRIPTION);
                if (desc == null) {
                    desc = action.getValue(Action.NAME);
                }
            }
            rows.add(new String[] {String.join(", ", list), name, desc == null ? "" : desc.toString()});
        });
        return rows;
    }

    @Override
    public void escapePressed() {
        dispose();
    }
}
