package jsyntaxpane;

import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.GoLexer;
import jsyntaxpane.lexers.KotlinLexer;
import jsyntaxpane.lexers.MarkdownLexer;
import jsyntaxpane.lexers.RustLexer;
import jsyntaxpane.lexers.YamlLexer;
import org.junit.Assume;
import org.junit.Test;

import static org.junit.Assert.*;

public class NewLanguagesTest {
    @Test
    public void goHighlightsModernLiteralsAndMultilineTokens() {
        String text = "package main\nfunc main() {\n"
                + "x := 0b1010_0101\ny := 0x1.fp2\nz := 42i\n"
                + "s := `raw\n// not a comment\n`\n/* multi\nline */\n}";
        List<Token> tokens = lex(new GoLexer(), text);
        assertToken(tokens, text, "package", TokenType.KEYWORD);
        assertToken(tokens, text, "func", TokenType.KEYWORD);
        assertToken(tokens, text, "0b1010_0101", TokenType.NUMBER);
        assertToken(tokens, text, "0x1.fp2", TokenType.NUMBER);
        assertToken(tokens, text, "42i", TokenType.NUMBER);
        assertToken(tokens, text, "`raw\n// not a comment\n`", TokenType.STRING);
        assertToken(tokens, text, "/* multi\nline */", TokenType.COMMENT);
        assertEquals(3, tokenAt(tokens, text.indexOf('{')).pairValue());
        assertEquals(-3, tokenAt(tokens, text.lastIndexOf('}')).pairValue());
    }

    @Test
    public void rustHighlightsLifetimesRawStringsAndNestedComments() {
        String text = "fn borrow<'a>(s: &'a str) {\n"
                + "let ch = 'x'; let n = 0xff_u8; let range = 0..=4;\n"
                + "let raw = r##\"first \"# still raw\"##;\n"
                + "/* outer /* nested */ still comment */\nlet done = true;\n}";
        List<Token> tokens = lex(new RustLexer(), text);
        assertToken(tokens, text, "fn", TokenType.KEYWORD);
        assertToken(tokens, text, "'a", TokenType.TYPE2);
        assertToken(tokens, text, "'x'", TokenType.STRING);
        assertToken(tokens, text, "0xff_u8", TokenType.NUMBER);
        assertToken(tokens, text, "..=", TokenType.OPERATOR);
        assertToken(tokens, text, "r##\"first \"# still raw\"##", TokenType.STRING);
        assertToken(tokens, text, "/* outer /* nested */ still comment */", TokenType.COMMENT);
        assertToken(tokens, text, "done", TokenType.IDENTIFIER);
        assertEquals(3, tokenAt(tokens, text.indexOf('{')).pairValue());
        assertEquals(-3, tokenAt(tokens, text.lastIndexOf('}')).pairValue());
    }

    @Test
    public void kotlinHighlightsRawStringsNestedCommentsAndOperators() {
        String text = "import kotlin.math.PI\n@Test\nfun example(name: String) {\n"
                + "val greeting = \"Hello $name\"\n"
                + "val message = \"Value: ${lookup(\"key\", item /* } */)} done\"\n"
                + "val count = 1_000uL\n"
                + "val block = \"\"\"first\n// not a comment\n\"\"\"\n"
                + "/* outer /* nested */ still comment */\n"
                + "val result = name?.length ?: 0\nval range = 0..<10\n}";
        List<Token> tokens = lex(new KotlinLexer(), text);
        assertToken(tokens, text, "import", TokenType.KEYWORD);
        assertToken(tokens, text, "@Test", TokenType.TYPE2);
        assertToken(tokens, text, "fun", TokenType.KEYWORD);
        assertToken(tokens, text, "String", TokenType.TYPE);
        assertToken(tokens, text, "\"Hello $name\"", TokenType.STRING);
        assertToken(tokens, text, "\"Value: ${lookup(\"key\", item /* } */)} done\"", TokenType.STRING);
        assertToken(tokens, text, "1_000uL", TokenType.NUMBER);
        assertToken(tokens, text, "\"\"\"first\n// not a comment\n\"\"\"", TokenType.STRING);
        assertToken(tokens, text, "/* outer /* nested */ still comment */", TokenType.COMMENT);
        assertToken(tokens, text, "?.", TokenType.OPERATOR);
        assertToken(tokens, text, "?:", TokenType.OPERATOR);
        assertToken(tokens, text, "..<", TokenType.OPERATOR);
        assertEquals(3, tokenAt(tokens, text.indexOf('{')).pairValue());
        assertEquals(-3, tokenAt(tokens, text.lastIndexOf('}')).pairValue());
    }

    @Test
    public void rustAndKotlinRecoverFromUnfinishedMultilineInput() throws Exception {
        for (Lexer lexer : List.of(new RustLexer(), new KotlinLexer())) {
            boolean rust = lexer instanceof RustLexer;
            String opening = rust ? "r##\"" : "\"\"\"";
            String closing = rust ? "\"##" : "\"\"\"";
            String keyword = rust ? "let" : "val";
            String text = opening + "text" + closing + "\n" + keyword + " after = 1";
            SyntaxDocument document = new SyntaxDocument(lexer);
            document.insertString(0, text, null);
            int position = text.indexOf(closing, opening.length());
            document.remove(position, closing.length());
            assertEquals(TokenType.STRING, document.getTokenAt(text.indexOf(keyword) - closing.length()).type());
            document.insertString(position, closing, null);
            assertEquals(TokenType.KEYWORD, document.getTokenAt(text.indexOf(keyword)).type());

            lex(lexer, "/* outer /* incomplete");
            String next = keyword + " value = 1";
            assertToken(lex(lexer, next), next, keyword, TokenType.KEYWORD);
        }
    }

    @Test
    public void rustRawStringsLeaveExtraClosingHashesOutsideTheToken() {
        String text = "let raw = r#\"text\"###; let done = true;";
        List<Token> tokens = lex(new RustLexer(), text);
        assertToken(tokens, text, "r#\"text\"#", TokenType.STRING);
        assertEquals(TokenType.OPERATOR, tokenAt(tokens, text.indexOf("###") + 1).type());
        assertToken(tokens, text, "done", TokenType.IDENTIFIER);
    }

    @Test
    public void rustAndKotlinSupportOffsetSegments() {
        for (Lexer lexer : List.of(new RustLexer(), new KotlinLexer())) {
            String text = lexer instanceof RustLexer ? "fn main() {}" : "fun main() {}";
            char[] chars = ("xx" + text + "yy").toCharArray();
            List<Token> tokens = new ArrayList<>();
            lexer.parse(new Segment(chars, 2, text.length()), 7, tokens);
            assertEquals(7, tokens.get(0).start());
            int previousEnd = 7;
            for (Token token : tokens) {
                assertTrue(token.start() >= previousEnd);
                assertTrue(token.end() <= 7 + text.length());
                previousEnd = token.end();
            }
        }
    }

    @Test
    public void markdownHighlightsFencesAndResumesAfterMatchingClose() {
        String text = "# Heading\n[link](https://example.org) and `code`\n"
                + "````go\nnot a # heading\n```\nstill code\n````\n## After\n";
        List<Token> tokens = lex(new MarkdownLexer(), text);
        assertToken(tokens, text, "# Heading", TokenType.KEYWORD);
        assertToken(tokens, text, "[link](https://example.org)", TokenType.STRING2);
        assertToken(tokens, text, "`code`", TokenType.STRING);
        assertToken(tokens, text, "````go\nnot a # heading\n```\nstill code\n````\n", TokenType.STRING);
        assertToken(tokens, text, "## After", TokenType.KEYWORD);
    }

    @Test
    public void yamlHighlightsBlockScalarsAndResumesAfterDedent() {
        String text = "name: \"a # value\"\nenabled: true\ncount: 42\n"
                + "url: https://example.org/a#part\n"
                + "message: |\n  hello # not comment\n  world\nnext: done # comment\n";
        List<Token> tokens = lex(new YamlLexer(), text);
        assertToken(tokens, text, "name", TokenType.TYPE);
        assertToken(tokens, text, "\"a # value\"", TokenType.STRING);
        assertToken(tokens, text, "true", TokenType.KEYWORD);
        assertToken(tokens, text, "42", TokenType.NUMBER);
        assertToken(tokens, text, "https://example.org/a#part", TokenType.IDENTIFIER);
        assertToken(tokens, text, "  hello # not comment\n", TokenType.STRING);
        assertToken(tokens, text, "  world\n", TokenType.STRING);
        assertToken(tokens, text, "next", TokenType.TYPE);
        assertToken(tokens, text, "# comment", TokenType.COMMENT);
    }

    @Test
    public void yamlResetsIndentationWhenReusingLexer() {
        YamlLexer lexer = new YamlLexer();
        lex(lexer, "    previous: value");
        String text = "message: |\n  text\nnext: true";
        List<Token> tokens = lex(lexer, text);
        assertToken(tokens, text, "  text\n", TokenType.STRING);
        assertToken(tokens, text, "next", TokenType.TYPE);
    }

    @Test
    public void editsRelexMultilineTokens() throws Exception {
        for (Lexer lexer : List.of(new GoLexer(), new MarkdownLexer())) {
            boolean go = lexer instanceof GoLexer;
            String closing = go ? "`" : "```";
            String text = go ? "s := `text`\nvar after = 1" : "```\ntext\n```\n# After";
            String following = go ? "var" : "# After";
            SyntaxDocument document = new SyntaxDocument(lexer);
            document.insertString(0, text, null);
            int position = text.lastIndexOf(closing);
            document.remove(position, closing.length());
            assertEquals(TokenType.STRING, document.getTokenAt(text.indexOf(following) - closing.length()).type());
            document.insertString(position, closing, null);
            assertEquals(TokenType.KEYWORD, document.getTokenAt(text.indexOf(following)).type());
        }

        SyntaxDocument yaml = new SyntaxDocument(new YamlLexer());
        String text = "key: |\n  next: value";
        yaml.insertString(0, text, null);
        assertEquals(TokenType.STRING, yaml.getTokenAt(text.indexOf("next")).type());
        yaml.remove(text.indexOf("  next"), 2);
        assertEquals(TokenType.TYPE, yaml.getTokenAt(text.indexOf("next") - 2).type());
    }

    @Test
    public void lexersRecoverFromIncompleteInputOnNextParse() {
        for (Lexer lexer : List.of(new GoLexer(), new MarkdownLexer(), new YamlLexer())) {
            String incomplete = lexer instanceof GoLexer ? "`open\n" :
                    lexer instanceof MarkdownLexer ? "```\nopen\n" : "key: |\n  value";
            List<Token> first = lex(lexer, incomplete);
            assertEquals(TokenType.STRING, tokenAt(first, incomplete.indexOf("open") >= 0
                    ? incomplete.indexOf("open") : incomplete.indexOf("value")).type());
            String next = lexer instanceof GoLexer ? "package test" :
                    lexer instanceof MarkdownLexer ? "# Heading" : "key: true";
            List<Token> second = lex(lexer, next);
            assertEquals(lexer instanceof YamlLexer ? TokenType.TYPE : TokenType.KEYWORD,
                    tokenAt(second, 0).type());
        }
    }

    @Test
    public void lexerOffsetsAndTokenBoundsAreCorrect() {
        for (Lexer lexer : List.of(new GoLexer(), new MarkdownLexer(), new YamlLexer())) {
            String text = lexer instanceof GoLexer ? "func f() {}" :
                    lexer instanceof MarkdownLexer ? "# Heading\n" : "key: true\n";
            char[] chars = ("xx" + text + "yy").toCharArray();
            List<Token> tokens = new ArrayList<>();
            lexer.parse(new Segment(chars, 2, text.length()), 7, tokens);
            assertFalse(tokens.isEmpty());
            int previousEnd = 7;
            for (Token token : tokens) {
                assertTrue(token.start() >= previousEnd);
                assertTrue(token.end() <= 7 + text.length());
                previousEnd = token.end();
            }
            assertEquals(7, tokens.get(0).start());
        }
    }

    @Test
    public void editorKitsAreRegisteredAndCreateHighlightedDocuments() throws Exception {
        Assume.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            for (String type : List.of("text/go", "text/markdown", "text/yaml", "text/rust", "text/kotlin")) {
                JEditorPane editor = new JEditorPane();
                editor.setContentType(type);
                assertEquals(type, editor.getContentType());
                assertTrue(editor.getDocument() instanceof SyntaxDocument);
                editor.setText(switch (type) {
                    case "text/go" -> "package main";
                    case "text/markdown" -> "# Heading";
                    case "text/rust" -> "fn main() {}";
                    case "text/kotlin" -> "fun main() {}";
                    default -> "key: true";
                });
                assertNotNull(((SyntaxDocument) editor.getDocument()).getTokenAt(0));
            }
        });
    }

    private static List<Token> lex(Lexer lexer, String text) {
        List<Token> tokens = new ArrayList<>();
        lexer.parse(new Segment(text.toCharArray(), 0, text.length()), 0, tokens);
        return tokens;
    }

    private static void assertToken(List<Token> tokens, String text, String value, TokenType type) {
        int start = text.indexOf(value);
        assertTrue("Missing text: " + value, start >= 0);
        assertEquals(value, new Token(type, start, value.length()), tokenAt(tokens, start));
    }

    private static Token tokenAt(List<Token> tokens, int offset) {
        return tokens.stream().filter(token -> token.start() <= offset && offset < token.end())
                .findFirst().orElseThrow(() -> new AssertionError("Missing token at " + offset));
    }
}
