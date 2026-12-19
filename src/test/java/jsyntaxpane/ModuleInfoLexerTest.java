package jsyntaxpane;

import jsyntaxpane.lexers.RuleLexer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class ModuleInfoLexerTest {

    private static List<String> keywords(String text) throws Exception {
        SyntaxDocument doc = new SyntaxDocument(RuleLexer.bundled("java").newLexer());
        doc.insertString(0, text, null);
        List<String> found = new ArrayList<>();
        for (Iterator<Token> it = doc.getTokens(0, doc.getLength()); it.hasNext();) {
            Token t = it.next();
            if (t.type() == TokenType.KEYWORD) {
                found.add(doc.getText(t.start(), t.length()));
            }
        }
        return found;
    }

    @Test
    public void moduleDirectivesAreKeywords() throws Exception {
        String module = """
                open module a.b {
                    requires transitive java.desktop;
                    requires static x.y;
                    exports a.b to c.d, e.f;
                    opens a.c to g.h;
                    uses a.B;
                    provides a.B with c.D;
                }
                """;
        assertEquals(List.of("open", "module", "requires", "transitive", "requires", "static", "exports", "to",
                "opens", "to", "uses", "provides", "with"), keywords(module));
    }

    @Test
    public void theSameWordsAreIdentifiersInOrdinaryCode() throws Exception {
        assertEquals(List.of("int", "boolean", "return"),
                keywords("int to = 1; String with = \"\"; boolean uses = to > 0; return uses;"));
    }
}
