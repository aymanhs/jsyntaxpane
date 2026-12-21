package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.components.StickyScrollComponent;
import jsyntaxpane.components.StickyScrollPanel;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** The class and method of the top line stay in view while scrolling inside them. */
public class StickyScrollTest {

    private static String source() {
        StringBuilder sb = new StringBuilder("package p;\npublic class Big {\n");
        sb.append("  int first() { return 1; }\n");
        sb.append("  void work() {\n");
        for (int i = 0; i < 60; i++) {
            sb.append("    int v").append(i).append(" = ").append(i).append(";\n");
        }
        sb.append("  }\n");
        for (int i = 0; i < 60; i++) {
            sb.append("  int field").append(i).append(";\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    @Test
    void showsTheEnclosingDeclarationsOfTheTopLine() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Object[] shown = new Object[3];
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            JScrollPane scroll = new JScrollPane(editor);
            JFrame frame = new JFrame();
            frame.add(scroll);
            frame.setSize(600, 300);
            frame.setVisible(true);
            editor.setContentType("text/java");
            editor.setText(source());
            DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
            // on by default for a language with an outline
            StickyScrollComponent component = kit.getComponent(editor, StickyScrollComponent.class);
            assertNotNull(component);
            StickyScrollPanel panel = component.getPanel();
            assertNotNull(panel);
            frame.validate();
            assertTrue(panel.getEntries().isEmpty(), "at the top there is nothing above");

            // into the middle of work(): the class and the method have scrolled away
            int lineHeight = editor.getFontMetrics(editor.getFont()).getHeight();
            scroll.getViewport().setViewPosition(new Point(0, lineHeight * 20));
            panel.update();
            shown[0] = panel.getEntries().stream().map(n -> n.name()).toList();

            // past the end of work(): only the class
            scroll.getViewport().setViewPosition(new Point(0, lineHeight * 80));
            panel.update();
            shown[1] = panel.getEntries().stream().map(n -> n.name()).toList();

            // removed, the panel is gone and the viewport scrolls as before
            assertFalse(kit.toggleComponent(editor, StickyScrollComponent.class.getName()));
            shown[2] = panel.getParent() == null && scroll.getViewport().getScrollMode() == javax.swing.JViewport.BLIT_SCROLL_MODE;
            frame.dispose();
        });
        assertEquals(java.util.List.of("Big", "work"), shown[0]);
        assertEquals(java.util.List.of("Big"), shown[1]);
        assertEquals(Boolean.TRUE, shown[2]);
    }
}
