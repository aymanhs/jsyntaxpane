package jsyntaxpane;

import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import jsyntaxpane.actions.ActionUtils;
import jsyntaxpane.actions.gui.ShowKeysDialog;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class KeyBindingsTest {

    @Test
    public void listsKitBindingsAndToolbarTooltipsShowTheKey() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            editor.setContentType("text/java");
            List<String[]> rows = ShowKeysDialog.bindings(editor);
            assertTrue(rows.stream().anyMatch(r -> r[1].equals("show-keys") && r[0].equals("F1")));
            assertTrue(rows.stream().anyMatch(r -> r[1].equals("complete-word") && r[0].contains("K")));

            JToolBar bar = new JToolBar();
            ((DefaultSyntaxKit) editor.getEditorKit()).addToolBarActions(editor, bar);
            boolean anyKeyHint = false;
            for (java.awt.Component c : bar.getComponents()) {
                if (c instanceof javax.swing.JButton b && b.getToolTipText() != null && b.getToolTipText().endsWith(")")) {
                    anyKeyHint = true;
                }
            }
            assertTrue(anyKeyHint, "toolbar tooltips carry the hotkey");
            assertEquals("Ctrl+Shift+Down", ActionUtils.keyStrokeText(
                    javax.swing.KeyStroke.getKeyStroke("shift control DOWN")));
        });
    }

    @Test
    public void everyBoundActionHasAReadableDescription() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            java.util.Set<String> bad = new java.util.TreeSet<>();
            for (String type : DefaultSyntaxKit.getContentTypes()) {
                JEditorPane editor = new JEditorPane();
                editor.setContentType(type);
                for (String[] row : ShowKeysDialog.bindings(editor)) {
                    String desc = row[2];
                    if (desc.isBlank() || desc.equals(row[1]) || desc.equals(desc.toUpperCase())) {
                        bad.add(row[1] + " = '" + desc + "'");
                    }
                }
            }
            assertTrue(bad.isEmpty(), "actions without a readable description: " + bad);
        });
    }
}
