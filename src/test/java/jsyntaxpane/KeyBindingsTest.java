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

    private static String semicolon(String type, String text, int caret) throws Exception {
        String[] result = new String[1];
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            editor.setContentType(type);
            editor.setText(text);
            editor.setCaretPosition(caret);
            editor.getActionMap().get("semicolon").actionPerformed(new java.awt.event.ActionEvent(editor, 0, ""));
            result[0] = editor.getText();
        });
        return result[0];
    }

    @Test
    public void ctrlSemicolonAddsTheMissingSemicolon() throws Exception {
        assertEquals("int x = 1;", semicolon("text/java", "int x = 1", 3));
        assertEquals("int x = 1;", semicolon("text/java", "int x = 1;", 3));
        assertEquals("foo(); // note", semicolon("text/java", "foo() // note", 2));
        assertEquals("a++;", semicolon("text/java", "a++", 0));
        assertEquals("return x;\n", semicolon("text/c", "return x\n", 4));
        // not needed
        assertEquals("if (x)", semicolon("text/java", "if (x)", 0));
        assertEquals("} else {", semicolon("text/java", "} else {", 0));
        assertEquals("foo(a,", semicolon("text/java", "foo(a,", 0));
        assertEquals("void f()\n{\n}", semicolon("text/java", "void f()\n{\n}", 0));
        assertEquals("// comment", semicolon("text/java", "// comment", 0));
        assertEquals("", semicolon("text/java", "", 0));
        assertEquals("} while (x);", semicolon("text/java", "} while (x)", 0));
        assertEquals("let a = 1;", semicolon("text/javascript", "let a = 1", 0));
        assertEquals("let a: number = 1;", semicolon("text/typescript", "let a: number = 1", 0));
        assertEquals("let x = 1;", semicolon("text/rust", "let x = 1", 0));
    }

    private static java.util.Set<String> pairs(String type) throws Exception {
        java.util.Set<String> found = new java.util.TreeSet<>();
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            editor.setContentType(type);
            for (String name : new String[] {"parenthesis", "brackets", "quotes", "double-quotes"}) {
                if (editor.getActionMap().get(name) != null) {
                    found.add(name);
                }
            }
        });
        return found;
    }

    @Test
    public void autoClosePairsAreGlobalAndKitsOptOut() throws Exception {
        java.util.Set<String> all = java.util.Set.of("brackets", "double-quotes", "parenthesis", "quotes");
        for (String type : new String[] {"text/java", "text/python", "text/go", "text/sql", "text/yaml", "text/xpath"}) {
            assertEquals(all, pairs(type), type);
        }
        assertEquals(java.util.Set.of("brackets", "double-quotes", "parenthesis"), pairs("text/rust"));
        assertEquals(java.util.Set.of("brackets", "double-quotes"), pairs("text/json"));
        for (String type : new String[] {"text/plain", "text/markdown", "text/xml", "text/properties"}) {
            assertTrue(pairs(type).isEmpty(), type);
        }
    }
}
