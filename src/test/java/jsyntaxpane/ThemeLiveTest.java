package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** A theme applied while editors are open repaints them with the new colours. */
public class ThemeLiveTest {

    @AfterEach
    void clear() {
        DefaultSyntaxKit.setTheme(null);
    }

    private static int count(JEditorPane editor, Color color) {
        BufferedImage image = new BufferedImage(editor.getWidth(), editor.getHeight(), BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            editor.paint(g);
        } finally {
            g.dispose();
        }
        int n = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                Color c = new Color(image.getRGB(x, y));
                if (Math.abs(c.getRed() - color.getRed()) + Math.abs(c.getGreen() - color.getGreen())
                        + Math.abs(c.getBlue() - color.getBlue()) < 40) {
                    n++;
                }
            }
        }
        return n;
    }

    @Test
    public void openEditorsFollowTheTheme() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            new JScrollPane(editor);
            editor.setContentType("text/java");
            editor.setText("class A { void run() { return; } }\n");
            editor.setSize(400, 60);
            Color solarizedKeyword = new Color(0x859900);
            assertEquals(0, count(editor, solarizedKeyword), "default theme has no such colour");

            DefaultSyntaxKit.setTheme("solarized-light");
            assertTrue(count(editor, solarizedKeyword) > 0, "the open editor shows the theme");

            DefaultSyntaxKit.setTheme(null);
            assertEquals(0, count(editor, solarizedKeyword), "and loses it again");
        });
    }

    @Test
    public void themesSayWhichBackgroundTheyAreFor() {
        assertEquals(Boolean.TRUE, DefaultSyntaxKit.isDarkTheme("monokai"));
        assertEquals(Boolean.FALSE, DefaultSyntaxKit.isDarkTheme("solarized-light"));
        assertNull(DefaultSyntaxKit.isDarkTheme("nosuch"));
        assertNull(DefaultSyntaxKit.isDarkTheme(null));
    }

    @Test
    public void listenersHearThemeChanges() throws Exception {
        int[] calls = {0};
        Runnable l = () -> calls[0]++;
        SyntaxStyles.addChangeListener(l);
        int version = SyntaxStyles.version();
        try {
            SwingUtilities.invokeAndWait(() -> DefaultSyntaxKit.setTheme("monokai"));
            assertEquals(1, calls[0]);
            assertTrue(SyntaxStyles.version() > version);
        } finally {
            SyntaxStyles.removeChangeListener(l);
        }
    }
}
