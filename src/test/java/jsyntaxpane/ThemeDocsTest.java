package jsyntaxpane;

import java.io.Reader;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import javax.swing.text.Segment;
import jsyntaxpane.util.Configuration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Keeps the bundled themes (jsyntaxpane/themes) working. */
public class ThemeDocsTest {
    private static SyntaxStyles apply(String file, boolean dark) throws Exception {
        Properties theme = new Properties();
        try (Reader in = new java.io.InputStreamReader(ThemeDocsTest.class.getResourceAsStream("/jsyntaxpane/themes/" + file), StandardCharsets.UTF_8)) {
            theme.load(in);
        }
        // a copy, so the shared configuration of other tests is untouched
        Configuration config = new Configuration(DefaultSyntaxKit.class, DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class));
        config.putAll(theme);
        return SyntaxStyles.read(config, dark);
    }

    @Test
    public void monokaiReplacesTheDarkPalette() throws Exception {
        SyntaxStyles styles = apply("monokai.properties", true);
        assertEquals("0xf92672", styles.getStyle(TokenType.KEYWORD).getColorString().toLowerCase());
        assertEquals("0xe6db74", styles.getStyle(TokenType.STRING).getColorString().toLowerCase());
        assertTrue(styles.getStyle(TokenType.COMMENT).isItalic());
    }

    @Test
    public void solarizedLightReplacesTheLightPalette() throws Exception {
        SyntaxStyles styles = apply("solarized-light.properties", false);
        assertEquals("0x859900", styles.getStyle(TokenType.KEYWORD).getColorString().toLowerCase());
        assertEquals("0x2aa198", styles.getStyle(TokenType.STRING).getColorString().toLowerCase());
    }

    @Test
    public void everyTokenTypeIsCoveredByTheExamples() throws Exception {
        for (String[] theme : new String[][] {{"monokai.properties", "DarkStyle."}, {"solarized-light.properties", "Style."}}) {
            Properties p = new Properties();
            try (Reader in = new java.io.InputStreamReader(ThemeDocsTest.class.getResourceAsStream("/jsyntaxpane/themes/" + theme[0]), StandardCharsets.UTF_8)) {
                p.load(in);
            }
            for (TokenType type : TokenType.values()) {
                assertTrue(p.containsKey(theme[1] + type.name()), theme[0] + " misses " + type);
            }
        }
    }

    @Test
    public void subtypeStylesRenderAndFallBackToTheirBaseType() {
        Configuration config = new Configuration(ThemeDocsTest.class);
        config.put("Style.COMMENT", "0x112233, 0");
        config.put("Style.COMMENT.3", "0x445566, 0");
        config.put("Style.COMMENT.-32768", "0x010203, 0");
        config.put("Style.COMMENT.32767", "0x040506, 0");
        config.put("DarkStyle.COMMENT", "0xaabbcc, 0");
        config.put("DarkStyle.COMMENT.3", "0xddeeff, 0");
        SyntaxStyles light = SyntaxStyles.read(config, false);
        SyntaxStyles dark = SyntaxStyles.read(config, true);

        assertEquals(new Color(0x445566), light.getStyle(TokenType.COMMENT, (short) 3).getColor());
        assertEquals(new Color(0x112233), light.getStyle(TokenType.COMMENT, (short) 4).getColor());
        assertEquals(new Color(0x010203), light.getStyle(TokenType.COMMENT, Short.MIN_VALUE).getColor());
        assertEquals(new Color(0x040506), light.getStyle(TokenType.COMMENT, Short.MAX_VALUE).getColor());
        assertSame(light.getStyle(TokenType.STRING), light.getStyle(TokenType.STRING, (short) 3));
        assertEquals(new Color(0xddeeff), dark.getStyle(TokenType.COMMENT, (short) 3).getColor());
        assertEquals(new Color(0xaabbcc), dark.getStyle(TokenType.COMMENT, (short) 4).getColor());
        assertThrows(IllegalArgumentException.class,
                () -> light.put(TokenType.COMMENT, (short) 0, new SyntaxStyle(Color.RED, 0)));

        Token token = new Token(TokenType.COMMENT, 0, 1, (byte) 0, (short) 3, (byte) 0);
        Segment text = new Segment(new char[] {'x'}, 0, 1);
        Graphics2D graphics = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB).createGraphics();
        try {
            light.drawText(text, 0, 20, graphics, null, token);
            assertEquals(new Color(0x445566), graphics.getColor());
            dark.drawText2D(text, 0, 20, graphics, null, token);
            assertEquals(new Color(0xddeeff), graphics.getColor());
        } finally {
            graphics.dispose();
        }
    }
}
