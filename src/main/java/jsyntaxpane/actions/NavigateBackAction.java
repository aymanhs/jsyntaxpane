/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.actions;

import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import javax.swing.JEditorPane;
import javax.swing.text.JTextComponent;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.components.Navigation;

/** Returns to where the caret was before the last jump (go to definition, a usage or a definition chosen). */
public class NavigateBackAction extends DefaultSyntaxAction {
    public NavigateBackAction() {
        super("navigate-back");
    }

    @Override
    public void actionPerformed(JTextComponent target, SyntaxDocument sdoc, int dot, ActionEvent e) {
        if (target instanceof JEditorPane editor && !Navigation.back(editor)) {
            Toolkit.getDefaultToolkit().beep();
        }
    }
}
