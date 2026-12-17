package jsyntaxpane;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import jsyntaxpane.util.Configuration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Keeps the example palettes in docs/themes (and the README recipe that uses them) working. */
public class ThemeDocsTest {
    private static SyntaxStyles apply(String file, boolean dark) throws Exception {
        Properties theme = new Properties();
        try (Reader in = Files.newBufferedReader(Path.of("docs/themes", file), StandardCharsets.UTF_8)) {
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
            try (Reader in = Files.newBufferedReader(Path.of("docs/themes", theme[0]), StandardCharsets.UTF_8)) {
                p.load(in);
            }
            for (TokenType type : TokenType.values()) {
                assertTrue(p.containsKey(theme[1] + type.name()), theme[0] + " misses " + type);
            }
        }
    }
}
