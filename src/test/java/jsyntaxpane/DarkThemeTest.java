package jsyntaxpane;

import java.awt.Color;
import java.awt.GraphicsEnvironment;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.util.Configuration;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class DarkThemeTest {

    private static final Color DARK_BG = new Color(0x1e1e1e);
    private static final Color LIGHT_FG = new Color(0xdddddd);

    @Test
    public void detectsDarkBackgrounds() {
        assertTrue(SyntaxStyles.isDark(Color.BLACK));
        assertTrue(SyntaxStyles.isDark(DARK_BG));
        assertFalse(SyntaxStyles.isDark(Color.WHITE));
        assertFalse(SyntaxStyles.isDark(new Color(0xeeeeee)));
        assertFalse(SyntaxStyles.isDark(null));
    }

    @Test
    public void blendsColors() {
        assertEquals(Color.BLACK, SyntaxStyles.blend(Color.BLACK, Color.WHITE, 0f));
        assertEquals(Color.WHITE, SyntaxStyles.blend(Color.BLACK, Color.WHITE, 1f));
        assertEquals(new Color(128, 128, 128), SyntaxStyles.blend(Color.BLACK, Color.WHITE, 0.5f));
    }

    @Test
    public void darkStylesAreLightOnDarkAndFallBackToNormalStyles() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            editor.setContentType("text/java");
            Configuration config = ((DefaultSyntaxKit) editor.getEditorKit()).getConfig();
            SyntaxStyles light = SyntaxStyles.read(config, false);
            SyntaxStyles dark = SyntaxStyles.read(config, true);
            for (TokenType t : TokenType.values()) {
                assertTrue(luma(dark.getStyle(t).getColor()) > 110, "dark " + t + " must be readable on a dark background");
            }
            assertEquals(Color.BLACK, light.getStyle(TokenType.DEFAULT).getColor());
            assertNotEquals(light.getStyle(TokenType.KEYWORD).getColor(),
                    dark.getStyle(TokenType.KEYWORD).getColor());
        });
    }

    @Test
    public void darkEditorGetsDerivedColorsAndLightEditorKeepsDefaults() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();

            JEditorPane dark = new JEditorPane();
            dark.setBackground(DARK_BG);
            dark.setForeground(LIGHT_FG);
            JScrollPane darkScroll = new JScrollPane(dark);
            dark.setContentType("text/java");
            assertEquals(LIGHT_FG, dark.getCaretColor());
            Color rulerBack = darkScroll.getRowHeader().getView().getBackground();
            assertTrue(SyntaxStyles.isDark(rulerBack), "ruler must be dark: " + rulerBack);
            assertTrue(SyntaxStyles.isDark(rulerBack));

            JEditorPane light = new JEditorPane();
            light.setBackground(Color.WHITE);
            JScrollPane lightScroll = new JScrollPane(light);
            light.setContentType("text/java");
            assertEquals(Color.BLACK, light.getCaretColor());
            assertEquals(new Color(0xeeeeff), lightScroll.getRowHeader().getView().getBackground());
        });
    }

    private static double luma(Color c) {
        return 0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue();
    }
}
