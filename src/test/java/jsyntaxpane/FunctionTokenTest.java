package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import jsyntaxpane.util.Configuration;
import org.junit.jupiter.api.Test;

/** Function names, at declarations and calls, are FUNCTION tokens; themes without a style for them keep IDENTIFIER's. */
public class FunctionTokenTest {

    private static TokenType typeOf(String contentType, String text, String word) throws Exception {
        DefaultSyntaxKit.initKit();
        SyntaxDocument doc = new SyntaxDocument(DefaultSyntaxKit.createLexer(contentType));
        doc.insertString(0, text, null);
        return doc.getTokenAt(text.indexOf(word)).type();
    }

    @Test
    void callsAndDeclarationsAreFunctions() throws Exception {
        assertEquals(TokenType.FUNCTION, typeOf("text/java", "class A { void run() { go(1); x = y; } }", "run"));
        assertEquals(TokenType.FUNCTION, typeOf("text/java", "class A { void run() { go(1); x = y; } }", "go"));
        assertEquals(TokenType.IDENTIFIER, typeOf("text/java", "class A { void run() { go(1); x = y; } }", "y;"));
        assertEquals(TokenType.FUNCTION, typeOf("text/python", "def f():\n    g(1)\n", "g"));
        assertEquals(TokenType.IDENTIFIER, typeOf("text/python", "class Foo(Base):\n    pass\n", "Foo"));
        assertEquals(TokenType.FUNCTION, typeOf("text/go", "func main() {\n\tfmt.Println(1)\n}\n", "Println"));
    }

    @Test
    void styleFallsBackToIdentifier() {
        Configuration config = new Configuration(FunctionTokenTest.class);
        config.put("Style.IDENTIFIER", "0x112233, 0");
        assertEquals(SyntaxStyles.read(config, false).getStyle(TokenType.IDENTIFIER).getColor(),
                SyntaxStyles.read(config, false).getStyle(TokenType.FUNCTION).getColor());
        config.put("Style.FUNCTION", "0x445566, 0");
        assertEquals(new java.awt.Color(0x445566), SyntaxStyles.read(config, false).getStyle(TokenType.FUNCTION).getColor());
    }

    @Test
    void functionIsANameForNavigation() {
        for (TokenType t : Map.of(TokenType.FUNCTION, 1, TokenType.IDENTIFIER, 1, TokenType.TYPE3, 1).keySet()) {
            assertTrue(TokenType.isName(t));
        }
        assertFalse(TokenType.isName(TokenType.KEYWORD));
    }
}
