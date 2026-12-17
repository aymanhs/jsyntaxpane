package jsyntaxpane.actions;

import java.awt.event.ActionEvent;
import javax.swing.JEditorPane;
import javax.swing.text.JTextComponent;
import jsyntaxpane.DefaultSyntaxKit;
import jsyntaxpane.SyntaxDocument;

/** Toggles word wrapping of the editor. */
public class ToggleWordWrapAction extends DefaultSyntaxAction {

    public ToggleWordWrapAction() {
        super("toggle-word-wrap");
    }

    @Override
    public void actionPerformed(JTextComponent target, SyntaxDocument sDoc,
            int dot, ActionEvent e) {
        if (target instanceof JEditorPane pane) {
            DefaultSyntaxKit.setWordWrap(pane, !DefaultSyntaxKit.isWordWrap(pane));
        }
    }
}
