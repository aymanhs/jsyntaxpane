package jsyntaxpane;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.BashLexer;
import jsyntaxpane.lexers.CLexer;
import jsyntaxpane.lexers.ClojureLexer;
import jsyntaxpane.lexers.CppLexer;
import jsyntaxpane.lexers.DOSBatchLexer;
import jsyntaxpane.lexers.GroovyLexer;
import jsyntaxpane.lexers.JavaScriptLexer;
import jsyntaxpane.lexers.JFlexLexer;
import jsyntaxpane.lexers.LuaLexer;
import jsyntaxpane.lexers.PropertiesLexer;
import jsyntaxpane.lexers.PythonLexer;
import jsyntaxpane.lexers.RubyLexer;
import jsyntaxpane.lexers.ScalaLexer;
import jsyntaxpane.lexers.SqlLexer;
import jsyntaxpane.lexers.TALLexer;
import jsyntaxpane.lexers.XHTMLLexer;
import jsyntaxpane.lexers.XmlLexer;
import jsyntaxpane.lexers.XPathLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class LegacyLexersTest {
    @Test
    public void updatedLexersKeepTokensWithinOffsetSegments() {
        List<Map.Entry<Lexer, String>> samples = List.of(
                Map.entry(new BashLexer(), "echo \"$value\""),
                Map.entry(new CLexer(), "constexpr value;"),
                Map.entry(new ClojureLexer(), "'(test :key)"),
                Map.entry(new CppLexer(), "auto text = R\"(value)\";"),
                Map.entry(new DOSBatchLexer(), "echo %USER%"),
                Map.entry(new GroovyLexer(), "trait Named {}"),
                Map.entry(new JavaScriptLexer(), "const s = `value`;"),
                Map.entry(new JFlexLexer(), "%token_size_limit"),
                Map.entry(new LuaLexer(), "goto name"),
                Map.entry(new PropertiesLexer(), "key: value"),
                Map.entry(new PythonLexer(), "async def f(): pass"),
                Map.entry(new RubyLexer(), "value = 'text'"),
                Map.entry(new ScalaLexer(), "enum Color {}"),
                Map.entry(new SqlLexer(), "SELECT 1.5"),
                Map.entry(new TALLexer(), "begin \"\" end"),
                Map.entry(new XHTMLLexer(), "<article/>"),
                Map.entry(new XmlLexer(), "<tag/>"),
                Map.entry(new XPathLexer(), "map { 'key': 1 }"));
        for (Map.Entry<Lexer, String> sample : samples) {
            String text = sample.getValue();
            List<Token> tokens = new ArrayList<>();
            sample.getKey().parse(new Segment(("xx" + text + "yy").toCharArray(), 2, text.length()), 7, tokens);
            assertFalse(tokens.isEmpty(), sample.getKey().getClass().getName());
            int previousEnd = 7;
            for (Token token : tokens) {
                assertTrue(token.start() >= previousEnd, sample.getKey().getClass().getName());
                assertTrue(token.end() <= 7 + text.length(), sample.getKey().getClass().getName());
                previousEnd = token.end();
            }
        }
    }

    @Test
    public void talHighlightsEmptyAndIncompleteStrings() {
        String text = "begin value := \"\"; other := \"unfinished";
        List<Token> tokens = lex(new TALLexer(), text);
        assertToken(tokens, text, "\"\"", TokenType.STRING);
        assertToken(tokens, text, "\"unfinished", TokenType.STRING);
    }

    @Test
    public void propertiesHighlightEscapedKeysCommentsAndContinuations() {
        String text = "  ! comment\nescaped\\ key: value\\\n"
                + "continued=value\nunicode.\u0438\u043c\u044f = text\nnext value";
        List<Token> tokens = lex(new PropertiesLexer(), text);
        assertToken(tokens, text, "  ! comment\n", TokenType.COMMENT);
        assertToken(tokens, text, "escaped\\ key:", TokenType.KEYWORD);
        assertToken(tokens, text, "unicode.\u0438\u043c\u044f =", TokenType.KEYWORD);
        assertToken(tokens, text, "next", TokenType.KEYWORD);
        int continuation = text.indexOf("continued=value");
        assertFalse(tokens.stream().anyMatch(token -> token.start() == continuation));
    }

    @Test
    public void batchHighlightsVariablesInsideEchoText() {
        String text = "echo Hello %USER% !name! %~dp0 %1\nremember me";
        List<Token> tokens = lex(new DOSBatchLexer(), text);
        assertToken(tokens, text, "%USER%", TokenType.STRING2);
        assertToken(tokens, text, "!name!", TokenType.STRING2);
        assertToken(tokens, text, "%~dp0", TokenType.KEYWORD2);
        assertToken(tokens, text, "%1", TokenType.KEYWORD2);
        assertToken(tokens, text, "remember", TokenType.IDENTIFIER);
    }

    @Test
    public void jflexHighlightsModernDirectivesAndUnicodeProperties() {
        String text = "%token_size_limit 1000\n\\p{Script=Greek}";
        List<Token> tokens = lex(new JFlexLexer(), text);
        assertToken(tokens, text, "%token_size_limit", TokenType.KEYWORD2);
        assertToken(tokens, text, "\\p{Script=Greek}", TokenType.TYPE2);
    }

    @Test
    public void markupHighlightsModernHtmlAndUnicodeXml() {
        String html = "<article data-id = \"x\"><video controls=\"yes\"></video></article>";
        List<Token> htmlTokens = lex(new XHTMLLexer(), html);
        assertToken(htmlTokens, html, "<article", TokenType.KEYWORD2);
        assertToken(htmlTokens, html, "data-id =", TokenType.KEYWORD2);
        assertToken(htmlTokens, html, "<video", TokenType.KEYWORD2);
        assertToken(htmlTokens, html, "controls=", TokenType.KEYWORD2);

        String xml = "<\u0442\u0435\u0433 \u0438\u043c\u044f = \"x\"></\u0442\u0435\u0433><!-- unfinished";
        XmlLexer lexer = new XmlLexer();
        List<Token> tokens = lex(lexer, xml);
        assertToken(tokens, xml, "<\u0442\u0435\u0433", TokenType.TYPE);
        assertToken(tokens, xml, "\u0438\u043c\u044f =", TokenType.IDENTIFIER);
        assertToken(tokens, xml, "</\u0442\u0435\u0433>", TokenType.TYPE);
        assertToken(tokens, xml, " unfinished", TokenType.COMMENT);
        String next = "<tag/>";
        assertToken(lex(lexer, next), next, "<tag", TokenType.TYPE);
    }

    @Test
    public void bashHighlightsQuotedTextAndVariables() {
        String text = "echo 'single quoted' \"$USER\" ${HOME}\n"
                + "printf \"unfinished";
        List<Token> tokens = lex(new BashLexer(), text);
        assertToken(tokens, text, "'single quoted'", TokenType.STRING);
        assertToken(tokens, text, "\"$USER\"", TokenType.STRING);
        assertToken(tokens, text, "${HOME}", TokenType.STRING2);
        assertToken(tokens, text, "\"unfinished", TokenType.STRING);
    }

    @Test
    public void clojureHighlightsReaderFormsWithoutSwallowingQuotedCode() {
        String text = "'(foo-bar :app/name #\"a+\") #?(:clj true) \\newline";
        List<Token> tokens = lex(new ClojureLexer(), text);
        assertToken(tokens, text, "'", TokenType.OPERATOR);
        assertToken(tokens, text, "foo-bar", TokenType.IDENTIFIER);
        assertToken(tokens, text, ":app/name", TokenType.TYPE2);
        assertToken(tokens, text, "#\"a+\"", TokenType.REGEX);
        assertToken(tokens, text, "#?", TokenType.OPERATOR);
        assertToken(tokens, text, "\\newline", TokenType.STRING);
    }

    @Test
    public void xpathHighlightsModernOperatorsAndNestedComments() {
        String text = "map { 'key': 1.5e2 } => fn:serialize()"
                + " (: outer (: nested :) end :) 'it''s'";
        XPathLexer lexer = new XPathLexer();
        List<Token> tokens = lex(lexer, text);
        assertToken(tokens, text, "map", TokenType.KEYWORD);
        assertToken(tokens, text, "1.5e2", TokenType.NUMBER);
        assertToken(tokens, text, "=>", TokenType.OPERATOR);
        assertToken(tokens, text, "(: outer (: nested :) end :)", TokenType.COMMENT);
        assertToken(tokens, text, "'it''s'", TokenType.STRING);
        String unfinished = "(: open (: nested";
        assertToken(lex(lexer, unfinished), unfinished, unfinished, TokenType.COMMENT);
        String next = "map { }";
        assertToken(lex(lexer, next), next, "map", TokenType.KEYWORD);
    }

    @Test
    public void scalaHighlightsContextualKeywordsAndMultilineStrings() {
        String text = "enum Color { case Red }\nval count = 1_000\n"
                + "val message = s\"\"\"first\r\nsecond\"\"\"\n";
        ScalaLexer lexer = new ScalaLexer();
        List<Token> tokens = lex(lexer, text);
        assertToken(tokens, text, "enum", TokenType.KEYWORD);
        assertToken(tokens, text, "1_000", TokenType.NUMBER);
        assertToken(tokens, text, "s\"\"\"first\r\nsecond\"\"\"", TokenType.STRING);
        String incomplete = "\"\"\"unfinished\ntext";
        assertToken(lex(lexer, incomplete), incomplete, incomplete, TokenType.STRING);
        String next = "val x = 1";
        assertToken(lex(lexer, next), next, "val", TokenType.KEYWORD);
        String identifier = "val enum = 1";
        assertToken(lex(lexer, identifier), identifier, "enum", TokenType.IDENTIFIER);
    }

    @Test
    public void groovyHighlightsTraitsOperatorsAndSingleQuotedMultilineStrings() {
        String text = "trait Named { def text = '''first\nsecond''' }\n"
                + "def size = 1_000\nvalue ?= 1\n"
                + "def message = \"\"\"first ${name} last\"\"\"\ndef after = 2";
        List<Token> tokens = lex(new GroovyLexer(), text);
        assertToken(tokens, text, "trait", TokenType.KEYWORD);
        assertToken(tokens, text, "'''first\nsecond'''", TokenType.STRING);
        assertToken(tokens, text, "1_000", TokenType.NUMBER);
        assertToken(tokens, text, "?=", TokenType.OPERATOR);
        assertToken(tokens, text, "${name}", TokenType.STRING2);
        assertToken(tokens, text, "after", TokenType.IDENTIFIER);
    }

    @Test
    public void rubyHighlightsModernOperatorsAndSingleQuotedStrings() {
        String text = "value = object&.name\nrange = 1...3\ncount = 1_000\n"
                + "message = 'first\nsecond'";
        List<Token> tokens = lex(new RubyLexer(), text);
        assertToken(tokens, text, "&.", TokenType.OPERATOR);
        assertToken(tokens, text, "...", TokenType.OPERATOR);
        assertToken(tokens, text, "1_000", TokenType.NUMBER);
        assertToken(tokens, text, "'first\nsecond'", TokenType.STRING);
    }

    @Test
    public void sqlHighlightsModernExpressionsAndMultilineStrings() {
        String text = "WITH RECURSIVE items AS (SELECT 1.25e-2) "
                + "SELECT value || 'first\nsecond''s' FROM items "
                + "WINDOW w AS (PARTITION BY value) /* unfinished";
        SqlLexer lexer = new SqlLexer();
        List<Token> tokens = lex(lexer, text);
        assertToken(tokens, text, "RECURSIVE", TokenType.KEYWORD);
        assertToken(tokens, text, "1.25e-2", TokenType.NUMBER);
        assertToken(tokens, text, "||", TokenType.OPERATOR);
        assertToken(tokens, text, "'first\nsecond''s'", TokenType.STRING);
        assertToken(tokens, text, "WINDOW", TokenType.KEYWORD);
        assertToken(tokens, text, "PARTITION", TokenType.KEYWORD);
        assertToken(tokens, text, "/* unfinished", TokenType.COMMENT);
        String next = "select 3.14";
        assertToken(lex(lexer, next), next, "3.14", TokenType.NUMBER);
    }

    @Test
    public void luaHighlightsBitwiseOperatorsAndHexadecimalFloats() {
        String text = "goto label\nlocal x = 0x1.fp3 // 2\nlocal y = 1..2 & 3";
        List<Token> tokens = lex(new LuaLexer(), text);
        assertToken(tokens, text, "goto", TokenType.KEYWORD);
        assertToken(tokens, text, "0x1.fp3", TokenType.NUMBER);
        assertToken(tokens, text, "//", TokenType.OPERATOR);
        assertToken(tokens, text, "..", TokenType.OPERATOR);
        assertToken(tokens, text, "&", TokenType.OPERATOR);
    }

    @Test
    public void cAndCppHighlightModernNumbersAndKeywords() {
        String text = "constexpr auto x = 0b1010'0110; auto y = 0x1.fp3; /* unfinished";
        for (Lexer lexer : List.of(new CLexer(), new CppLexer())) {
            List<Token> tokens = lex(lexer, text);
            assertToken(tokens, text, "constexpr", TokenType.KEYWORD);
            assertToken(tokens, text, "auto", TokenType.TYPE);
            assertToken(tokens, text, "0b1010'0110", TokenType.NUMBER);
            assertToken(tokens, text, "0x1.fp3", TokenType.NUMBER);
            assertToken(tokens, text, "/* unfinished", TokenType.COMMENT);
            String next = "auto x = 42;";
            assertToken(lex(lexer, next), next, "auto", TokenType.TYPE);
        }
    }

    @Test
    public void cppRawStringsPreserveDelimitersAndRecoverFromEdits() throws Exception {
        String raw = "u8R\"tag(first )other\" /* text */\nsecond)tag\"";
        String text = "auto value = " + raw + ";\nconcept Ready = true;";
        CppLexer lexer = new CppLexer();
        List<Token> tokens = lex(lexer, text);
        assertToken(tokens, text, raw, TokenType.STRING);
        assertToken(tokens, text, "concept", TokenType.KEYWORD);
        SyntaxDocument document = new SyntaxDocument(lexer);
        document.insertString(0, text, null);
        int closing = text.indexOf(")tag\"");
        document.remove(closing, 5);
        assertEquals(TokenType.STRING, document.getTokenAt(text.indexOf("concept") - 5).type());
        document.insertString(closing, ")tag\"", null);
        assertEquals(TokenType.KEYWORD, document.getTokenAt(text.indexOf("concept")).type());
    }

    @Test
    public void javaScriptHighlightsModernSyntaxAndNestedTemplates() throws Exception {
        String template = "`outer ${lookup({ value: `inner ${name}` }, \"}\", /}/)} end`";
        String text = "export const value = 0xffn;\n"
                + "let result = value?.property ?? 1_000;\n"
                + "const message = " + template + ";\n"
                + "const async = 1;\n/* unfinished";
        JavaScriptLexer lexer = new JavaScriptLexer();
        List<Token> tokens = lex(lexer, text);
        assertToken(tokens, text, "export", TokenType.KEYWORD);
        assertToken(tokens, text, "const", TokenType.KEYWORD);
        assertToken(tokens, text, "0xffn", TokenType.NUMBER);
        assertToken(tokens, text, "?.", TokenType.OPERATOR);
        assertToken(tokens, text, "??", TokenType.OPERATOR);
        assertToken(tokens, text, "1_000", TokenType.NUMBER);
        assertToken(tokens, text, template, TokenType.STRING);
        assertToken(tokens, text, "async", TokenType.IDENTIFIER);
        assertToken(tokens, text, "/* unfinished", TokenType.COMMENT);
        String next = "let value = 1";
        assertToken(lex(lexer, next), next, "let", TokenType.KEYWORD);

        String edited = "const value = `text`;\nlet after = 1;";
        SyntaxDocument document = new SyntaxDocument(lexer);
        document.insertString(0, edited, null);
        int closing = edited.lastIndexOf('`');
        document.remove(closing, 1);
        assertEquals(TokenType.STRING, document.getTokenAt(edited.indexOf("after") - 1).type());
        document.insertString(closing, "`", null);
        assertEquals(TokenType.IDENTIFIER, document.getTokenAt(edited.indexOf("after")).type());
    }

    @Test
    public void pythonHighlightsModernLiteralsAndRecoversFromEdits() throws Exception {
        String text = "async def f():\r\n"
                + "    value := 0b1010_0101\n"
                + "    count = 1_000 + 2.5e-2j\n"
                + "    message = fr\"\"\"first\r\nsecond\"\"\"\n"
                + "    await f()\n"
                + "    match value:\n        case _:\n            pass\n";
        List<Token> tokens = lex(new PythonLexer(), text);
        assertToken(tokens, text, "async", TokenType.KEYWORD);
        assertToken(tokens, text, "await", TokenType.KEYWORD);
        assertToken(tokens, text, "match", TokenType.KEYWORD);
        assertToken(tokens, text, "case", TokenType.KEYWORD);
        assertToken(tokens, text, ":=", TokenType.OPERATOR);
        assertToken(tokens, text, "0b1010_0101", TokenType.NUMBER);
        assertToken(tokens, text, "1_000", TokenType.NUMBER);
        assertToken(tokens, text, "2.5e-2j", TokenType.NUMBER);
        assertToken(tokens, text, "fr\"\"\"first\r\nsecond\"\"\"", TokenType.STRING);

        PythonLexer lexer = new PythonLexer();
        String incomplete = "f\"unfinished";
        assertToken(lex(lexer, incomplete), incomplete, incomplete, TokenType.STRING);
        String next = "async def f(): pass";
        assertToken(lex(lexer, next), next, "async", TokenType.KEYWORD);
        String continued = "s = 'first\\\r\nsecond'";
        assertToken(lex(lexer, continued), continued, "'first\\\r\nsecond'", TokenType.STRING);
        String identifiers = "match = 1\ncase = 2";
        assertToken(lex(lexer, identifiers), identifiers, "match", TokenType.IDENTIFIER);
        assertToken(lex(lexer, identifiers), identifiers, "case", TokenType.IDENTIFIER);
        String edited = "s = \"\"\"value\"\"\"\nasync def f(): pass";
        SyntaxDocument document = new SyntaxDocument(lexer);
        document.insertString(0, edited, null);
        int closing = edited.lastIndexOf("\"\"\"");
        document.remove(closing, 3);
        assertEquals(TokenType.STRING, document.getTokenAt(edited.indexOf("async") - 3).type());
        document.insertString(closing, "\"\"\"", null);
        assertEquals(TokenType.KEYWORD, document.getTokenAt(edited.indexOf("async")).type());
    }

    private static List<Token> lex(Lexer lexer, String text) {
        List<Token> tokens = new ArrayList<>();
        lexer.parse(new Segment(text.toCharArray(), 0, text.length()), 0, tokens);
        return tokens;
    }

    private static void assertToken(List<Token> tokens, String text, String value, TokenType type) {
        int start = text.indexOf(value);
        assertTrue(start >= 0, "Missing text: " + value);
        Token expected = new Token(type, start, value.length());
        assertTrue(tokens.contains(expected), "Missing token: " + expected);
    }
}
