package jsyntaxpane;

import java.util.ArrayList;
import java.util.List;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.JavaLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class ViewportLexerPrototypeTest {
    @Test
    public void preservesVisibleTokensAcrossBoundariesExpansionAndEdits() throws Exception {
        String text = "int one = 1;\n/* before\ninside\nend */\nint last = 2;\nint tail = 3;";
        ViewportLexerPrototype lexer = new ViewportLexerPrototype();
        int firstLimit = text.indexOf("inside") + 3;
        lexer.setLimit(firstLimit);
        SyntaxDocument document = new SyntaxDocument(lexer);
        document.insertString(0, text, null);

        assertPrefixMatchesFullScan(document, firstLimit);
        Token comment = document.getTokenAt(firstLimit - 1);
        assertEquals(TokenType.COMMENT, comment.type());
        assertTrue(comment.end() > firstLimit);

        int laterLimit = text.indexOf("last") + 4;
        lexer.cover(document, laterLimit);
        assertPrefixMatchesFullScan(document, laterLimit);
        assertEquals(TokenType.IDENTIFIER, document.getTokenAt(laterLimit - 1).type());

        document.insertString(0, "// added\n", null);
        assertPrefixMatchesFullScan(document, laterLimit);
    }

    private static void assertPrefixMatchesFullScan(SyntaxDocument document, int limit) throws Exception {
        Segment text = new Segment();
        document.getText(0, document.getLength(), text);
        List<Token> full = new ArrayList<Token>();
        new JavaLexer().parse(text, 0, full);
        assertFalse(document.tokens.isEmpty());
        assertTrue(document.tokens.get(document.tokens.size() - 1).end() >= limit);
        assertTrue(document.tokens.size() < full.size());
        for (int i = 0; i < document.tokens.size(); i++) {
            assertEquals(full.get(i), document.tokens.get(i));
            assertEquals(full.get(i).pairValue(), document.tokens.get(i).pairValue());
        }
    }
}
