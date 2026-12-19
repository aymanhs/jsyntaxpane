package jsyntaxpane;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Tests of the rule-lexer language features: include, captured state, conditions, ignorecase, import. */
public class RuleLexerFeaturesTest {
    static RuleLexer.Definition read(String grammar) throws Exception {
        return RuleLexer.read(new StringReader(grammar));
    }

    /** Lexes text and returns "TYPE:text" for each token, in order. */
    static List<String> lex(RuleLexer.Definition definition, String text) throws Exception {
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, text, null);
        List<String> seen = new ArrayList<>();
        for (Token token : doc.tokens) {
            seen.add(token.type() + ":" + text.substring(token.start(), token.end()));
        }
        return seen;
    }

    @Test
    public void includeSharesRulesInPlace() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  /[ \\t]+/ -> skip
                  "(" -> OPERATOR, push INNER
                  include COMMON
                  otherwise -> skip
                state INNER:
                  ")" -> OPERATOR, pop
                  "x" -> KEYWORD
                  include COMMON
                  /[a-z]+/ -> TYPE
                  otherwise -> skip
                state COMMON:
                  /[0-9]+/ -> NUMBER
                  "x" -> IDENTIFIER
                """);
        // In INNER the own "x" rule wins; after include, /[a-z]+/ only sees what COMMON did not take.
        assertEquals(List.of("OPERATOR:(", "KEYWORD:x", "NUMBER:12", "TYPE:abc", "OPERATOR:)", "IDENTIFIER:x"),
                lex(definition, "(x 12 abc) x"));
    }

    @Test
    public void includeRejectsCyclesUnknownStatesAndUnreachableRules() {
        assertThrows(IllegalArgumentException.class, () -> read("""
                state A:
                  include B
                state B:
                  include A
                """));
        assertThrows(IllegalArgumentException.class, () -> read("state A:\n include NOPE\n"));
        // COMMON ends in otherwise, so a rule after the include can never match
        assertThrows(IllegalArgumentException.class, () -> read("""
                state A:
                  include B
                  "x" -> KEYWORD
                state B:
                  otherwise -> skip
                """));
    }
}
