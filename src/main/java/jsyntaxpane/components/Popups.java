/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/** Small undecorated windows over an editor that close on Escape or when they lose the focus. */
public final class Popups {
    private Popups() {}

    /**
     * Shows {@code content} in a popup near the top left of the editor.
     *
     * @param onClose run once when the popup is gone, to release what the content listens to
     * @return the popup, to close it with {@code dispose()}
     */
    public static JDialog open(JEditorPane editor, JComponent content, Dimension size, Runnable onClose) {
        Window owner = SwingUtilities.getWindowAncestor(editor);
        JDialog dialog = new JDialog(owner);
        dialog.setUndecorated(true);
        dialog.setModalityType(java.awt.Dialog.ModalityType.MODELESS);
        content.setBorder(BorderFactory.createLineBorder(Color.GRAY));
        dialog.setContentPane(content);
        dialog.getRootPane().registerKeyboardAction(ev -> dialog.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowDeactivated(WindowEvent ev) {
                dialog.dispose();
            }

            @Override
            public void windowClosed(WindowEvent ev) {
                if (onClose != null) {
                    onClose.run();
                }
            }
        });
        dialog.setSize(size);
        Point at = new Point(100, 100);
        if (editor.isShowing()) {
            at = editor.getVisibleRect().getLocation();
            SwingUtilities.convertPointToScreen(at, editor);
        }
        dialog.setLocation(at.x + 40, at.y + 20);
        dialog.setVisible(true);
        return dialog;
    }
}
