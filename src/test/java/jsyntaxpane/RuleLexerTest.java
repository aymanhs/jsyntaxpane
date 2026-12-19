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
        return definition("rule-example.syntax");
    }

    static RuleLexer.Definition definition(String resource) throws Exception {
        try (Reader reader = new InputStreamReader(
                RuleLexerTest.class.getResourceAsStream("/jsyntaxpane/" + resource),
                StandardCharsets.UTF_8)) {
            return RuleLexer.read(reader);
        }
    }

    @Test
    public void wordsAndFirstCharacterDispatchMatchRegexSemantics() throws Exception {
        // Regexes whose first character is optional, alternated, looked-ahead or non-ASCII must still be tried.
        RuleLexer.Definition definition = RuleLexer.read(new StringReader("""
                state CODE:
                  words "if else int" -> KEYWORD
                  /-?[0-9]+/ -> NUMBER
                  /(?=x)[a-z]+|\\$[a-z]+/ -> TYPE
                  /\\u00e9+|\\.\\.\\./ -> OPERATOR
                  /[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*/ -> IDENTIFIER
                  otherwise -> DEFAULT
                """));
        String text = "if iff int_ else -12 xyz $ab \u00e9\u00e9 ... 1if";
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, text, null);
        assertEquals(TokenType.KEYWORD, doc.getTokenAt(text.indexOf("if ")).type());
        assertEquals(TokenType.IDENTIFIER, doc.getTokenAt(text.indexOf("iff")).type());
        assertEquals(TokenType.IDENTIFIER, doc.getTokenAt(text.indexOf("int_")).type());
        assertEquals(TokenType.KEYWORD, doc.getTokenAt(text.indexOf("else")).type());
        assertEquals(TokenType.NUMBER, doc.getTokenAt(text.indexOf("-12")).type());
        assertEquals(TokenType.TYPE, doc.getTokenAt(text.indexOf("xyz")).type());
        assertEquals(TokenType.TYPE, doc.getTokenAt(text.indexOf("$ab")).type());
        assertEquals(TokenType.OPERATOR, doc.getTokenAt(text.indexOf("\u00e9")).type());
        assertEquals(TokenType.OPERATOR, doc.getTokenAt(text.indexOf("...")).type());
        assertEquals(TokenType.NUMBER, doc.getTokenAt(text.indexOf("1if")).type());
        assertEquals(TokenType.IDENTIFIER, doc.getTokenAt(text.indexOf("1if") + 1).type());
    }

    @Test
    public void skipConsumesTextWithoutTokens() throws Exception {
        RuleLexer.Definition definition = RuleLexer.read(new StringReader("""
                state CODE:
                  /[ \\t]+/ -> skip
                  "/*" -> COMMENT, push BLOCK
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> skip
                state BLOCK:
                  "*/" -> COMMENT, pop
                  otherwise -> COMMENT
                """));
        String text = "ab  cd ? /* x\n y */ ef";
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, text, null);
        List<String> seen = new ArrayList<>();
        for (Token token : doc.tokens) {
            seen.add(token.type() + ":" + text.substring(token.start(), token.end()));
        }
        assertEquals(List.of("IDENTIFIER:ab", "IDENTIFIER:cd", "COMMENT:/*", "COMMENT: x", "COMMENT: y ",
                "COMMENT:*/", "IDENTIFIER:ef"), seen);
        assertThrows(IllegalArgumentException.class,
                () -> RuleLexer.read(new StringReader("state CODE:\n word \"x\" -> skip\n otherwise -> skip\n")));
    }

    @Test
    public void lookaheadGuardNeverChangesResults() throws Exception {
        // Definition-like rule: identifier followed by optional space and '(' ... ')' then '{'.
        RuleLexer.Definition definition = definition("java-like.syntax");
        String[] samples = {
            "void run() {", "void run ( int a ) throws X {", "run();", "run (1);", "x = run", "a(b) {", "a\u00e9(b) {",
            "\u00e9a (b) {", "a\t\t(b)\t{", "a (", "a", "foo( x ) { y(); } bar()  {", "if (x) {", "a1 (b) {"
        };
        for (String text : samples) {
            SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
            doc.insertString(0, text, null);
            for (Token token : doc.tokens) {
                String word = text.substring(token.start(), token.end());
                java.util.regex.Matcher oracle = java.util.regex.Pattern.compile(
                        "[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*"
                        + "(?=\\s*\\([^;{}]*\\)\\s*(?:\\{|throws\\b))").matcher(text);
                oracle.region(token.start(), text.length()).useTransparentBounds(true).useAnchoringBounds(false);
                boolean definitionExpected = token.type() == TokenType.IDENTIFIER && oracle.lookingAt()
                        && oracle.end() == token.end();
                assertEquals(definitionExpected, (token.symbolFlags() & Token.SYMBOL_FUNCTION) != 0,
                        text + " @ " + word);
            }
        }
    }

    @Test
    public void javaLikeGrammarHighlightsRepresentativeConstructs() throws Exception {
        RuleLexer.Definition definition = definition("java-like.syntax");
        String text = """
                /** Documentation
                 * @param value a value
                 */
                @Override public class Example {
                  /**/ int afterEmptyComment = 1;
                  String text = "hello \\"world\\""; // note
                  int number = 0x2a + 3.14e-2;
                  char quote = '\\n';
                  String block = \"""
                      text block
                      \""";
                  public int calculate(int value) { return value + 1; }
                }
                """;
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, text, null);
        assertEquals(TokenType.COMMENT, doc.getTokenAt(text.indexOf("Documentation")).type());
        Token tag = doc.getTokenAt(text.indexOf("@param"));
        assertEquals(TokenType.COMMENT, tag.type());
        assertEquals(definition.kind("javadoc.tag"), tag.kind());
        assertEquals(TokenType.ANNOTATION, doc.getTokenAt(text.indexOf("@Override")).type());
        Token className = doc.getTokenAt(text.indexOf("Example"));
        assertEquals(Token.SYMBOL_DEFINITION | Token.SYMBOL_CLASS, className.symbolFlags());
        assertEquals(TokenType.KEYWORD, doc.getTokenAt(text.indexOf("int afterEmptyComment")).type());
        Token method = doc.getTokenAt(text.indexOf("calculate"));
        assertEquals(Token.SYMBOL_DEFINITION | Token.SYMBOL_FUNCTION, method.symbolFlags());
        assertEquals(TokenType.STRING, doc.getTokenAt(text.indexOf("hello")).type());
        assertEquals(TokenType.STRING2, doc.getTokenAt(text.indexOf("\\\"world")).type());
        assertEquals(TokenType.COMMENT, doc.getTokenAt(text.indexOf("note")).type());
        assertEquals(TokenType.NUMBER, doc.getTokenAt(text.indexOf("0x2a")).type());
        Token decimal = doc.getTokenAt(text.indexOf("3.14e-2"));
        assertEquals(TokenType.NUMBER, decimal.type());
        assertEquals("3.14e-2".length(), decimal.length());
        assertEquals(TokenType.STRING2, doc.getTokenAt(text.indexOf("\\n'")).type());
        assertEquals(TokenType.STRING, doc.getTokenAt(text.indexOf("text block")).type());
        assertEquals(TokenType.KEYWORD, doc.getTokenAt(text.indexOf("return")).type());
        Token opening = doc.getTokenAt(text.indexOf("{"));
        assertEquals(3, opening.pairValue());
        assertEquals(doc.getTokenAt(text.lastIndexOf("}")), doc.getPairFor(opening));
    }

    @Test
    public void javaLikeIncrementalEditsFollowFullLexAcrossStates() throws Exception {
        RuleLexer.Definition definition = definition("java-like.syntax");
        String original = "class Example {\n" + "  int value = 42; // text\n".repeat(40) + "}\n";
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, original, null);
        int position = original.indexOf("int value", original.indexOf("int value") + 1);
        doc.insertString(position, "/* ", null);
        assertTrue(doc.lastParseIncremental);
        assertFullLex(definition, doc);
        assertEquals(TokenType.COMMENT, doc.getTokenAt(original.indexOf("int value", position + 10) + 3).type());
        doc.insertString(position + 3, "*/ ", null);
        assertTrue(doc.lastParseIncremental);
        assertFullLex(definition, doc);
        doc.remove(position, 6);
        assertTrue(doc.lastParseIncremental);
        assertFullLex(definition, doc);
        assertEquals(original, doc.getText(0, doc.getLength()));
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
    public void literalsRespectRulePrecedenceAndUnicodeBoundaries() {
        RuleLexer.Builder builder = RuleLexer.builder("CODE");
        RuleLexer.StateBuilder code = builder.state("CODE");
        code.regex("ab+", TokenType.NUMBER);
        code.literal("ab", TokenType.STRING);
        code.literal("*", TokenType.OPERATOR);
        code.word("if", TokenType.KEYWORD);
        code.literal("\uD83D", TokenType.ERROR);
        code.regex(".", TokenType.IDENTIFIER);
        List<Token> tokens = parse(builder.build(), "abb * if if\u00e9 \uD83D\uDE00", 0);
        assertEquals(TokenType.NUMBER, tokens.getFirst().type());
        assertEquals(3, tokens.getFirst().length());
        assertEquals(TokenType.OPERATOR, tokens.get(2).type());
        assertEquals(TokenType.KEYWORD, tokens.get(4).type());
        assertEquals(TokenType.IDENTIFIER, tokens.get(6).type());
        assertEquals(TokenType.IDENTIFIER, tokens.getLast().type());
        assertEquals(2, tokens.getLast().length());
    }

    @Test
    public void reusedMatchersKeepLineAnchorsLookbehindAndOffsets() {
        RuleLexer.Builder builder = RuleLexer.builder("CODE");
        RuleLexer.StateBuilder code = builder.state("CODE");
        code.regex("^b", TokenType.KEYWORD);
        code.regex("(?<=a)b", TokenType.TYPE);
        code.regex("\\Gx", TokenType.NUMBER);
        code.otherwise(TokenType.DEFAULT);
        RuleLexer lexer = builder.build().newLexer();

        for (String text : List.of("ab\nbax", "bax\nab")) {
            char[] chars = ("--" + text + "++").toCharArray();
            List<Token> tokens = new ArrayList<>();
            lexer.parse(new Segment(chars, 2, text.length()), 10, tokens);
            int firstB = text.indexOf('b');
            Token b = tokens.stream().filter(t -> t.start() == firstB + 10).findFirst().orElseThrow();
            assertEquals(firstB == 0 ? TokenType.KEYWORD : TokenType.TYPE, b.type());
            Token x = tokens.stream().filter(t -> t.start() == text.indexOf('x') + 10).findFirst().orElseThrow();
            assertEquals(TokenType.NUMBER, x.type());
        }
    }

    @Test
    public void canStopAndResumeAtSafePointInsideMultilineComment() throws Exception {
        RuleLexer lexer = definition("java-like.syntax").newLexer();
        String text = "/* open\n * comment\n */ int value;\n";
        Segment input = new Segment(text.toCharArray(), 0, text.length());
        List<Token> tokens = new ArrayList<>();
        int[] checkpoint = {0};
        Object[] savedState = {null};
        lexer.lex(input, 0, lexer.initialState(), new IncrementalLexer.LexSink() {
            @Override public boolean token(Token token) { tokens.add(token); return true; }
            @Override public void safePoint(int offset, Object state) {
                checkpoint[0] = offset;
                savedState[0] = state;
            }
            @Override public boolean continueLexing() { return false; }
        });
        assertEquals(text.indexOf('\n') + 1, checkpoint[0]);
        assertFalse(tokens.stream().anyMatch(t -> t.start() >= checkpoint[0]));
        lexer.lex(input, checkpoint[0], savedState[0], new IncrementalLexer.LexSink() {
            @Override public boolean token(Token token) { tokens.add(token); return true; }
            @Override public void safePoint(int offset, Object state) {}
        });
        List<Token> full = new ArrayList<>();
        lexer.parse(input, 0, full);
        assertEquals(full, tokens);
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
