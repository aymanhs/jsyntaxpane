package jsyntaxpane;

import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.GoLexer;
import jsyntaxpane.lexers.MarkdownLexer;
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
            for (String type : List.of("text/go", "text/markdown", "text/yaml")) {
                JEditorPane editor = new JEditorPane();
                editor.setContentType(type);
                assertEquals(type, editor.getContentType());
                assertTrue(editor.getDocument() instanceof SyntaxDocument);
                editor.setText(type.equals("text/go") ? "package main" :
                        type.equals("text/markdown") ? "# Heading" : "key: true");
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
