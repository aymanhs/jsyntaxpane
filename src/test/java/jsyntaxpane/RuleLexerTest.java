package jsyntaxpane;

import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class RuleLexerTest {
    private static RuleLexer.Definition example() throws Exception {
        try (Reader reader = new InputStreamReader(
                RuleLexerTest.class.getResourceAsStream("/jsyntaxpane/rule-example.syntax"),
                StandardCharsets.UTF_8)) {
            return RuleLexer.read(reader);
        }
    }

    @Test
    public void resourceRulesHandleStatesSymbolsAndBalancedInterpolation() throws Exception {
        RuleLexer.Definition definition = example();
        String text = "function hello\n/* text @ref\n more */ if iffy\n\"a ${x { y } \"${z}\"} b\"";
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, text, null);

        assertEquals(TokenType.KEYWORD, doc.getTokenAt(0).type());
        Token name = doc.getTokenAt(text.indexOf("hello"));
        assertEquals(TokenType.IDENTIFIER, name.type());
        assertEquals(Token.SYMBOL_DEFINITION | Token.SYMBOL_FUNCTION, name.symbolFlags());
        Token tag = doc.getTokenAt(text.indexOf("@ref"));
        assertEquals(TokenType.COMMENT, tag.type());
        assertEquals(definition.kind("doc.tag"), tag.kind());
        assertEquals(TokenType.COMMENT, doc.getTokenAt(text.indexOf("more")).type());
        assertEquals(TokenType.KEYWORD, doc.getTokenAt(text.indexOf("if iffy")).type());
        assertEquals(TokenType.IDENTIFIER, doc.getTokenAt(text.indexOf("iffy")).type());
        assertEquals(TokenType.STRING2, doc.getTokenAt(text.indexOf("${x")).type());
        assertEquals(TokenType.IDENTIFIER, doc.getTokenAt(text.indexOf(" y ") + 1).type());
        assertEquals(TokenType.IDENTIFIER, doc.getTokenAt(text.indexOf("${z}") + 2).type());
        assertEquals(TokenType.STRING, doc.getTokenAt(text.lastIndexOf(" b") + 1).type());
        assertEquals(3, doc.getTokenAt(text.indexOf("{ y")).pairValue());
        assertEquals(-3, doc.getTokenAt(text.indexOf("} \"")).pairValue());
    }

    @Test
    public void unclosedStateAndIncrementalEditsMatchFullLex() throws Exception {
        RuleLexer.Definition definition = example();
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        String text = "a\n".repeat(12) + "/* open\n@ref\nstill comment\n" + "tail\n".repeat(20);
        doc.insertString(0, text, null);
        int tail = text.indexOf("still comment");
        assertEquals(TokenType.COMMENT, doc.getTokenAt(tail).type());

        doc.insertString(tail, "*/ ", null);
        assertTrue(doc.lastParseIncremental);
        assertFullLex(definition, doc);
        assertEquals(TokenType.IDENTIFIER, doc.getTokenAt(tail + 3).type());

        doc.remove(tail, 3);
        assertTrue(doc.lastParseIncremental);
        assertFullLex(definition, doc);
        assertEquals(TokenType.COMMENT, doc.getTokenAt(tail).type());
    }

    @Test
    public void javaBuilderUsesFirstMatchingRuleAndRejectsEmptyMatches() {
        RuleLexer.Builder builder = RuleLexer.builder("CODE");
        RuleLexer.StateBuilder code = builder.state("CODE");
        code.regex("a", TokenType.KEYWORD);
        code.regex("ab+", TokenType.IDENTIFIER);
        code.otherwise(TokenType.DEFAULT);
        List<Token> tokens = parse(builder.build(), "abbb", 5);
        assertEquals(TokenType.KEYWORD, tokens.getFirst().type());
        assertEquals(1, tokens.getFirst().length());
        assertEquals(5, tokens.getFirst().start());
        assertEquals(3, tokens.getLast().length());

        RuleLexer.Builder invalid = RuleLexer.builder("CODE");
        invalid.state("CODE").regex("a*", TokenType.DEFAULT);
        assertThrows(IllegalArgumentException.class, invalid::build);
        RuleLexer.Builder lookahead = RuleLexer.builder("CODE");
        lookahead.state("CODE").regex("(?=x)", TokenType.DEFAULT);
        RuleLexer.Definition definition = lookahead.build();
        assertThrows(IllegalArgumentException.class, () -> parse(definition, "x", 0));
    }

    @Test
    public void javaBuilderSupportsStatesAndSymbolHints() {
        RuleLexer.Builder builder = RuleLexer.builder("CODE");
        builder.kind("doc.tag", (short) 7);
        RuleLexer.StateBuilder code = builder.state("CODE");
        code.word("function", TokenType.KEYWORD).push("NAME");
        code.regex("[A-Za-z_]+", TokenType.IDENTIFIER);
        code.otherwise(TokenType.DEFAULT);
        RuleLexer.StateBuilder name = builder.state("NAME");
        name.regex("[ \\t]+", TokenType.DEFAULT);
        name.regex("[A-Za-z_]+", TokenType.IDENTIFIER)
                .symbolFlags((byte) (Token.SYMBOL_DEFINITION | Token.SYMBOL_FUNCTION)).pop();
        name.popRetry();
        RuleLexer.Definition definition = builder.build();
        List<Token> tokens = parse(definition, "function foo function + iffy", 0);
        Token functionName = tokens.get(2);
        assertEquals(TokenType.IDENTIFIER, functionName.type());
        assertEquals(Token.SYMBOL_DEFINITION | Token.SYMBOL_FUNCTION, functionName.symbolFlags());
        assertEquals(7, definition.kind("doc.tag"));
        assertEquals(TokenType.IDENTIFIER, tokens.getLast().type());
        assertEquals(0, tokens.getLast().symbolFlags());
    }

    @Test
    public void rulesUseLineBoundariesAndCompleteUnicodeWords() throws Exception {
        RuleLexer.Builder builder = RuleLexer.builder("CODE");
        RuleLexer.StateBuilder code = builder.state("CODE");
        code.word("if", TokenType.KEYWORD);
        code.regex("^x", TokenType.NUMBER);
        code.regex("\\p{javaJavaIdentifierPart}+", TokenType.IDENTIFIER);
        code.otherwise(TokenType.DEFAULT);
        List<Token> tokens = parse(builder.build(), "if if\u00e9\r\nx", 0);
        assertEquals(TokenType.KEYWORD, tokens.getFirst().type());
        assertEquals(TokenType.IDENTIFIER, tokens.get(2).type());
        assertEquals(3, tokens.get(2).length());
        assertEquals(TokenType.NUMBER, tokens.getLast().type());
    }

    @Test
    public void invalidDefinitionsFailWithUsefulErrors() {
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
                () -> RuleLexer.read(new StringReader("state CODE:\n \"x\" -> STRING, kind \"missing\"\n")));
        assertTrue(unknown.getMessage().contains("Line 2"));
        assertThrows(IllegalArgumentException.class,
                () -> RuleLexer.read(new StringReader("state CODE:\n \"x\" -> STRING, push MISSING\n")));
        assertThrows(IllegalArgumentException.class,
                () -> RuleLexer.read(new StringReader("state CODE:\n otherwise -> DEFAULT\n \"x\" -> STRING\n")));
        assertThrows(IllegalArgumentException.class,
                () -> RuleLexer.read(new StringReader("state CODE:\n \"\\q\" -> STRING\n")));
    }

    @Test
    public void documentedGrammarAndCustomFlagsWork() throws Exception {
        String readme = Files.readString(Path.of("README.md"));
        int section = readme.indexOf("### Rule-based lexers");
        int start = readme.indexOf("```text\n", section) + "```text\n".length();
        int end = readme.indexOf("\n```", start);
        RuleLexer.Definition documented = RuleLexer.read(new StringReader(readme.substring(start, end)));
        String text = "function f /* @ref */ \"${x}\"";
        assertEquals(parse(example(), text, 0), parse(documented, text, 0));
        assertEquals(Token.SYMBOL_DEFINITION | Token.SYMBOL_FUNCTION,
                parse(documented, text, 0).get(2).symbolFlags());

        RuleLexer.Definition custom = RuleLexer.read(new StringReader(
                "state CODE:\n \"x\" -> IDENTIFIER, symbol DEFINITION FUNCTION 128\n"));
        assertEquals(133, Byte.toUnsignedInt(parse(custom, "x", 0).getFirst().symbolFlags()));
        assertThrows(IllegalArgumentException.class, () -> RuleLexer.read(new StringReader(
                "state CODE:\n \"x\" -> IDENTIFIER, symbol 256\n")));
    }

    @Test
    public void lineCommentsDoNotChangeLiteralsOrRegexes() throws Exception {
        String grammar = """
                # Comments may appear before declarations.
                initial CODE # and after them
                state CODE: # or after a state
                  /#\\w+/ -> COMMENT # keep the hash inside the regex
                  "word#inside" -> STRING # and inside a literal
                  "#" -> OPERATOR
                  otherwise -> DEFAULT
                """;
        RuleLexer.Definition definition = RuleLexer.read(new StringReader(grammar));
        List<Token> tokens = parse(definition, "#tag word#inside #", 0);
        assertEquals(TokenType.COMMENT, tokens.get(0).type());
        assertEquals(4, tokens.get(0).length());
        assertEquals(TokenType.STRING, tokens.get(2).type());
        assertEquals(11, tokens.get(2).length());
        assertEquals(TokenType.OPERATOR, tokens.getLast().type());
    }

    private static List<Token> parse(RuleLexer.Definition definition, String text, int offset) {
        List<Token> tokens = new ArrayList<>();
        definition.newLexer().parse(new Segment(text.toCharArray(), 0, text.length()), offset, tokens);
        return tokens;
    }

    private static void assertFullLex(RuleLexer.Definition definition, SyntaxDocument doc) throws Exception {
        String text = doc.getText(0, doc.getLength());
        List<Token> expected = parse(definition, text, 0);
        assertEquals(expected.size(), doc.tokens.size());
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i), doc.tokens.get(i));
            assertEquals(expected.get(i).pairValue(), doc.tokens.get(i).pairValue());
            assertEquals(expected.get(i).symbolFlags(), doc.tokens.get(i).symbolFlags());
        }
    }
}
