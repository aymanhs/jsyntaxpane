/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.actions;

import java.awt.Dimension;
import java.awt.event.ActionEvent;
import javax.swing.JDialog;
import javax.swing.text.JTextComponent;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.components.OutlinePanel;
import jsyntaxpane.components.Popups;

/**
 * Shows the outline of the document in a small popup: type to filter, Up/Down to choose, Enter (or a double
 * click) to go to the entry, Escape to close. Offered by every language that has an outline.
 */
public class ShowOutlineAction extends DefaultSyntaxAction {
    public ShowOutlineAction() {
        super("show-outline");
    }

    @Override
    public void actionPerformed(JTextComponent target, SyntaxDocument sdoc, int dot, ActionEvent e) {
        if (!(target instanceof javax.swing.JEditorPane editor)) {
            return;
        }
        OutlinePanel panel = new OutlinePanel(editor);
        panel.setNavigateOnSelect(false);
        JDialog[] popup = new JDialog[1];
        panel.setOnNavigate(() -> popup[0].dispose());
        popup[0] = Popups.open(editor, panel, new Dimension(380, 440), panel::dispose);
        panel.getFilterField().requestFocusInWindow();
    }
}
