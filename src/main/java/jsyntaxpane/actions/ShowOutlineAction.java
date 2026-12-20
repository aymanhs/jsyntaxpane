/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.actions;

import java.awt.Dimension;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.text.JTextComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.components.OutlinePanel;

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
        Window owner = SwingUtilities.getWindowAncestor(editor);
        JDialog dialog = new JDialog(owner);
        dialog.setUndecorated(true);
        dialog.setModalityType(java.awt.Dialog.ModalityType.MODELESS);
        OutlinePanel panel = new OutlinePanel(editor);
        panel.setNavigateOnSelect(false);
        panel.setOnNavigate(dialog::dispose);
        panel.setBorder(javax.swing.BorderFactory.createLineBorder(java.awt.Color.GRAY));
        dialog.setContentPane(panel);
        JComponent root = dialog.getRootPane();
        root.registerKeyboardAction(ev -> dialog.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowDeactivated(WindowEvent ev) {
                dialog.dispose();
            }

            @Override
            public void windowClosed(WindowEvent ev) {
                panel.dispose();
            }
        });
        dialog.setSize(new Dimension(380, 440));
        Point at = editor.isShowing() ? editor.getLocationOnScreen() : new Point(100, 100);
        dialog.setLocation(at.x + 40, at.y + 20);
        dialog.setVisible(true);
        panel.getFilterField().requestFocusInWindow();
    }
}
