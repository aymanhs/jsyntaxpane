package jsyntaxpane;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import javax.swing.JComboBox;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.syntaxkits.JavaSyntaxKit;
import jsyntaxpane.syntaxkits.SqlSyntaxKit;
import org.junit.Assume;
import org.junit.Test;

import static org.junit.Assert.*;

public class SyntaxTesterTest {

    @Test
    public void changingOneEditorDoesNotBreakAnotherUsingTheSameKit() throws Exception {
        Assume.assumeFalse("A display is required to initialize the editor kit", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JavaSyntaxKit kit = new JavaSyntaxKit();
            JEditorPane first = new JEditorPane();
            JEditorPane second = new JEditorPane();
            new JScrollPane(first);
            new JScrollPane(second);
            first.setEditorKit(kit);
            second.setEditorKit(kit);
            second.setText("public class Second {}");

            first.setContentType("text/plain");
            assertEquals(TokenType.KEYWORD, ((SyntaxDocument) second.getDocument()).getTokenAt(0).type);
            assertTrue(kit.isComponentInstalled(second, "jsyntaxpane.components.PairsMarker"));
            second.setContentType("text/plain");
            second.setEditorKit(kit);
            second.setText("class Again {}");
            assertEquals(TokenType.KEYWORD, ((SyntaxDocument) second.getDocument()).getTokenAt(0).type);
            second.setContentType("text/plain");
        });
    }

    @Test
    public void highlightsAndEditsJava() throws Exception {
        Assume.assumeFalse("A display is required to initialize the editor kit", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            new JScrollPane(editor);
            editor.setContentType("text/java");
            editor.setText("public class Example {}");

            SyntaxDocument document = (SyntaxDocument) editor.getDocument();
            assertEquals(TokenType.KEYWORD, document.getTokenAt(1).type);

            document.clearUndos();
            editor.setCaretPosition(editor.getDocument().getLength());
            editor.replaceSelection(" // comment");
            assertTrue(editor.getText().endsWith("// comment"));
            document.doUndo();
            assertEquals("public class Example {}", editor.getText());
            document.doRedo();
            assertTrue(editor.getText().endsWith("// comment"));
        });
    }

    @Test
    public void testerPreservesTextWhenChangingLanguage() throws Exception {
        Assume.assumeFalse("A display is required to create the tester", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            SyntaxTester tester = new SyntaxTester();
            try {
                tester.setVisible(true);
                JEditorPane editor = findComponent(tester, JEditorPane.class);
                JComboBox<?> languages = findComponent(tester, JComboBox.class);
                assertNotNull(editor);
                assertNotNull(languages);

                editor.setText("SELECT * FROM example");
                languages.setSelectedItem("text/sql");
                assertTrue(editor.getEditorKit() instanceof SqlSyntaxKit);
                assertEquals("SELECT * FROM example", editor.getText());
                SyntaxDocument document = (SyntaxDocument) editor.getDocument();
                assertEquals(TokenType.KEYWORD, document.getTokenAt(1).type);
            } finally {
                tester.dispose();
            }
        });
    }

    @Test
    public void darkToggleRecolorsEditorAndKeepsText() throws Exception {
        Assume.assumeFalse("A display is required to create the tester", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            SyntaxTester tester = new SyntaxTester();
            try {
                tester.setVisible(true);
                JEditorPane editor = findComponent(tester, JEditorPane.class);
                javax.swing.JToggleButton toggle = findComponent(tester, javax.swing.JToggleButton.class);
                assertNotNull("toolbar has a dark toggle", toggle);
                editor.setText("public class Example {}");

                toggle.doClick();
                assertTrue(SyntaxStyles.isDark(editor.getBackground()));
                assertEquals(editor.getForeground(), editor.getCaretColor());
                assertEquals("public class Example {}", editor.getText());
                assertEquals(TokenType.KEYWORD, ((SyntaxDocument) editor.getDocument()).getTokenAt(1).type);

                toggle.doClick();
                assertFalse(SyntaxStyles.isDark(editor.getBackground()));
                assertEquals("public class Example {}", editor.getText());
            } finally {
                tester.dispose();
            }
        });
    }

    private static <T extends Component> T findComponent(Container parent, Class<T> type) {
        for (Component component : parent.getComponents()) {
            if (type.isInstance(component)) {
                return type.cast(component);
            }
            if (component instanceof Container) {
                T found = findComponent((Container) component, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
