package jsyntaxpane;

import java.util.ArrayList;
import java.util.List;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.JavaLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class IncrementalLexerPrototypeTest {
    @Test
    public void restartsBeforeEditsIncludingLineMerges() throws Exception {
        String text = "int first;\nint second;\n// comment\nint third;\nint fourth;\nint last;";
        IncrementalLexerPrototype lexer = new IncrementalLexerPrototype();
        lexer.setLimit(text.length() + 10);
        SyntaxDocument document = lexer.createDocument();
        document.insertString(0, text, null);

        int offset = text.indexOf("fourth");
        document.insertString(offset, "x", null);
        assertTrue(lexer.lastRestart() > 0);
        assertMatchesFullScan(document);
        document.remove(offset, 1);
        assertTrue(lexer.lastRestart() > 0);
        assertMatchesFullScan(document);

        int newline = document.getText(0, document.getLength()).indexOf("\nint third");
        document.remove(newline, 1);
        assertTrue(lexer.lastRestart() > 0);
        assertMatchesFullScan(document);
    }

    @Test
    public void fallsBackForUnclosedCommentsJavadocAndQuotes() throws Exception {
        String text = "int first;\n/* unclosed\nint second;\nint third;\n";
        IncrementalLexerPrototype lexer = new IncrementalLexerPrototype();
        lexer.setLimit(1000);
        SyntaxDocument document = lexer.createDocument();
        document.insertString(0, text, null);
        document.insertString(document.getLength(), "*/", null);
        assertEquals(0, lexer.lastRestart());
        assertMatchesFullScan(document);

        document.remove(0, document.getLength());
        document.insertString(0, "int first;\n/** @tag\n more */\nint x;\n", null);
        document.insertString(document.getLength() - 3, "a", null);
        assertEquals(0, lexer.lastRestart());
        assertMatchesFullScan(document);

        document.remove(0, document.getLength());
        document.insertString(0, "int first;\nString s = \"text\";\nint x;\n", null);
        document.insertString(document.getLength() - 3, "a", null);
        assertEquals(0, lexer.lastRestart());
        assertMatchesFullScan(document);
    }

    @Test
    public void rechecksSafetyWhenEditCreatesOrRemovesCommentOpener() throws Exception {
        String text = "int first;\n/ * unfinished\nint third;\nint last;";
        IncrementalLexerPrototype lexer = new IncrementalLexerPrototype();
        lexer.setLimit(1000);
        SyntaxDocument document = lexer.createDocument();
        document.insertString(0, text, null);
        int space = text.indexOf("/ *") + 1;
        document.remove(space, 1);
        assertEquals(0, lexer.lastRestart());
        assertMatchesFullScan(document);
        document.insertString(space, " ", null);
        assertEquals(0, lexer.lastRestart());
        assertMatchesFullScan(document);
    }

    @Test
    public void expandsViewportAfterIncrementalEdit() throws Exception {
        String text = "int first;\nint second;\nint third;\nint fourth;\nint fifth;\nint last;";
        IncrementalLexerPrototype lexer = new IncrementalLexerPrototype();
        int initialLimit = text.indexOf("fourth");
        lexer.setLimit(initialLimit);
        SyntaxDocument document = lexer.createDocument();
        document.insertString(0, text, null);
        int offset = text.indexOf("third");
        document.insertString(offset, "x", null);
        assertTrue(lexer.lastRestart() > 0);
        assertPrefixMatchesFullScan(document, initialLimit);
        lexer.cover(document, document.getLength());
        assertMatchesFullScan(document);
    }

    private static void assertMatchesFullScan(SyntaxDocument document) throws Exception {
        assertPrefixMatchesFullScan(document, document.getLength() + 1);
    }

    private static void assertPrefixMatchesFullScan(SyntaxDocument document, int limit) throws Exception {
        Segment text = new Segment();
        document.getText(0, document.getLength(), text);
        List<Token> full = new ArrayList<Token>();
        new JavaLexer().parse(text, 0, full);
        int expectedCount = 0;
        for (Token token : full) {
            expectedCount++;
            if (token.end() >= limit) break;
        }
        assertEquals(expectedCount, document.tokens.size());
        for (int i = 0; i < expectedCount; i++) {
            assertEquals(full.get(i), document.tokens.get(i));
            assertEquals(full.get(i).pairValue(), document.tokens.get(i).pairValue());
        }
    }
}
