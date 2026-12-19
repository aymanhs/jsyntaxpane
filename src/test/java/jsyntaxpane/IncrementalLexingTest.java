package jsyntaxpane;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.text.BadLocationException;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.DefaultJFlexLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Edits a document at random and checks that the tokens kept up to date by
 * incremental lexing always equal the tokens of a full lex of the same text.
 */
public class IncrementalLexingTest {
    private static final String[] FRAGMENTS = {
        "/*", "*/", "//", "\"", "'", "\\", "\n", "\r\n", "\n\n", "{", "}", "(", ")", "[", "]", "class ", "int ",
        "foo", " ", "\t", "=", "+", ";", "sealed ", "non-sealed ", "permits ", "interface ", "@", "<", ">", "0x1F",
        "1.5e3", "`", "\"\"\"", "\u00e9", "#", "$", "/**", " * ", "x = y;\n", "if (a) {\n", "}\n", "\"str\"", "'c'",
        "/*---", "/***/", "/**/", "${", "`${a}`", "\\`", "R\"x(", ")x\"", "#include <a>\n", "=>", "/ab+/g",
        "SELECT * FROM t;\n", "-- c\n", "val ", "def ", "%%\n", "%state ", "<<EOF>>", "~", "\"\"\"\n",
        "'''", "--[[", "]]", "--[==[", "]==]", "[[", "=begin\n", "=end\n", "<<EOF\n", "EOF\n", "$(", "`", "echo ", "rem ", "@echo off\n", "%x%", ";; c\n", "#_", "{\"a\": 1}", "\"k\" :", "match x:\n", "if ", "fi\n", "do ", "done\n", "end\n", "def f():\n", "r\"", ":sym", "!c!", "r#\"", "\"#", "fn ", "(:", ":)", "map ", "\"\"\"\n", "$x", "${a}", "/* /* ", "*/ */", "let ", "<a>", "</a>", "<b x=\"1\"", "/>", "<!--", "-->", "<![CDATA[", "]]>", "<?xml ", "?>", "<!doctype html>", "&amp;", "&#12;", "<div class=\"c\">", "</div>", "<p ", "key=value\n", "key : v \\\n", "# c\n", "! c\n", "  indent: 1\n", "- item\n", "a: |\n", "  text\n", "```\n", "~~~", "# h\n", "> q\n", "* li ", "**b**", "`c`", "[l](u)", "<!-- ", " --> ", "x / 2 / y", "/re/g", ") / 2", "`${", "}`", "type T = ", "[a.b]\n", "[[t]]\n", "k = ", "\"\"\"", "'''", "1979-05-27", "07:32:00", "0xFF", "inf", "{ a = 1 }", "a.b.c = 1\n",
    };

    @Test
    public void incrementalTokensEqualFullLexAfterRandomEdits() throws Exception {
        List<String> incremental = new ArrayList<>();
        for (String name : LexerGoldenTest.LEXERS) {
            if (newLexer(name) instanceof IncrementalLexer lexer && lexer.isIncremental()) {
                incremental.add(name);
            }
        }
        assertFalse(incremental.isEmpty(), "no lexer supports incremental lexing");
        for (String name : incremental) {
            for (long seed = 1; seed <= 6; seed++) {
                fuzz(name, () -> newLexer(name), seed, languageSeed(name) + seedText(seed));
            }
        }
    }

    /** A hand-written line lexer: "--" comments, "{-" ... "-}" block comments that span lines, words. */
    private static final class ToyLexer extends LineLexer {
        @Override
        protected Object lexLine(CharSequence text, int start, int end, Object state, Consumer<Token> out) {
            boolean inComment = Boolean.TRUE.equals(state);
            int i = start;
            while (i < end) {
                if (inComment) {
                    int close = indexOf(text, "-}", i, end);
                    int stop = close < 0 ? end : close + 2;
                    out.accept(new Token(TokenType.COMMENT, i, stop - i));
                    inComment = close < 0;
                    i = stop;
                } else if (startsWith(text, "{-", i, end)) {
                    inComment = true;
                } else if (startsWith(text, "--", i, end)) {
                    out.accept(new Token(TokenType.COMMENT2, i, end - i));
                    i = end;
                } else if (Character.isLetterOrDigit(text.charAt(i))) {
                    int j = i;
                    while (j < end && Character.isLetterOrDigit(text.charAt(j))) {
                        j++;
                    }
                    out.accept(new Token(TokenType.IDENTIFIER, i, j - i));
                    i = j;
                } else {
                    i++;
                }
            }
            return inComment;
        }

        private static boolean startsWith(CharSequence text, String what, int at, int end) {
            return at + what.length() <= end && text.subSequence(at, at + what.length()).toString().equals(what);
        }

        private static int indexOf(CharSequence text, String what, int from, int end) {
            for (int i = from; i + what.length() <= end; i++) {
                if (startsWith(text, what, i, end)) {
                    return i;
                }
            }
            return -1;
        }
    }

    @Test
    public void handWrittenLineLexerIsIncrementalToo() throws Exception {
        for (long seed = 1; seed <= 6; seed++) {
            fuzz("ToyLineLexer", ToyLexer::new, seed, "a b {- c\n d -} e -- f\r\ng {- h\n" + seedText(seed));
        }
    }

    @Test
    public void jflexCanStopAndResumeAtSafePoint() {
        IncrementalLexer lexer = (IncrementalLexer) newLexer("Java");
        String text = "int first;\nint second;";
        Segment input = new Segment(text.toCharArray(), 0, text.length());
        List<Token> tokens = new ArrayList<>();
        int[] checkpoint = {0};
        Object[] state = {null};
        lexer.lex(input, 0, lexer.initialState(), new IncrementalLexer.LexSink() {
            @Override public boolean token(Token token) { tokens.add(token); return true; }
            @Override public void safePoint(int offset, Object saved) {
                checkpoint[0] = offset;
                state[0] = saved;
            }
            @Override public boolean continueLexing() { return false; }
        });
        assertTrue(checkpoint[0] > 0 && checkpoint[0] < text.length());
        lexer.lex(input, checkpoint[0], state[0], new IncrementalLexer.LexSink() {
            @Override public boolean token(Token token) { tokens.add(token); return true; }
            @Override public void safePoint(int offset, Object saved) {}
        });
        List<Token> full = new ArrayList<>();
        lexer.parse(input, 0, full);
        assertEquals(full, tokens);
    }

    @Test
    public void tokenMetadataSurvivesOffsetAndIncrementalTailShift() throws Exception {
        LineLexer lexer = new LineLexer() {
            @Override
            protected Object lexLine(CharSequence text, int start, int end, Object state, Consumer<Token> out) {
                if (start < end) {
                    out.accept(new Token(TokenType.IDENTIFIER, start, end - start, (byte) 0,
                            (short) 23, (byte) (Token.SYMBOL_DEFINITION | Token.SYMBOL_FUNCTION)));
                }
                return null;
            }
        };
        List<Token> offsetTokens = new ArrayList<>();
        lexer.parse(new Segment("name".toCharArray(), 0, 4), 7, offsetTokens);
        assertEquals(7, offsetTokens.getFirst().start());
        assertEquals(23, offsetTokens.getFirst().kind());
        assertEquals(Token.SYMBOL_DEFINITION | Token.SYMBOL_FUNCTION, offsetTokens.getFirst().symbolFlags());

        SyntaxDocument doc = new SyntaxDocument(lexer);
        doc.insertString(0, "name\n".repeat(40), null);
        Token tail = doc.getTokenAt(150);
        doc.insertString(25, "x", null);
        assertTrue(doc.lastParseIncremental);
        Token shifted = doc.getTokenAt(151);
        assertNotSame(tail, shifted);
        assertEquals(tail.start() + 1, shifted.start());
        assertEquals(tail.kind(), shifted.kind());
        assertEquals(tail.symbolFlags(), shifted.symbolFlags());
    }

    @Test
    public void jflexTokenMetadataSurvivesOffsetParsing() {
        DefaultJFlexLexer lexer = new DefaultJFlexLexer() {
            private boolean emitted;
            @Override public void yyreset(Reader reader) { emitted = false; }
            @Override public Token yylex() {
                if (emitted) {
                    return null;
                }
                emitted = true;
                return token(TokenType.IDENTIFIER, 1, (short) 12, Token.SYMBOL_CLASS);
            }
            @Override public char yycharat(int pos) { return "name".charAt(pos); }
            @Override public int yylength() { return 4; }
            @Override public void yybegin(int state) {}
            @Override public int yystate() { return 0; }
            @Override public String yytext() { return "name"; }
            @Override public long yychar() { return 0; }
        };
        List<Token> tokens = new ArrayList<>();
        lexer.parse(new Segment("name".toCharArray(), 0, 4), 9, tokens);
        assertEquals(9, tokens.getFirst().start());
        assertEquals(1, tokens.getFirst().pairValue());
        assertEquals(12, tokens.getFirst().kind());
        assertEquals(Token.SYMBOL_CLASS, tokens.getFirst().symbolFlags());
    }

    @Test
    public void javaEditsAreIncrementalAndStayLocal() throws Exception {
        SyntaxDocument doc = new SyntaxDocument(newLexer("Java"));
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 2000; i++) {
            text.append("int value").append(i).append(" = ").append(i).append("; // line ").append(i).append('\n');
        }
        doc.insertString(0, text.toString(), null);
        assertFalse(doc.lastParseIncremental, "the initial load is a full lex");

        int middle = doc.getLineStartOffset(1000);
        doc.insertString(middle, "x", null);
        assertTrue(doc.lastParseIncremental, "a one-character edit must be incremental");
        assertTrue(doc.lastLexedFrom > middle - 200, "lexing must restart near the edit, was " + doc.lastLexedFrom);
        assertTokensEqualFullLex(() -> newLexer("Java"), doc);

        // opening a comment changes everything after it, and must still be right
        doc.insertString(middle, "/*", null);
        assertTokensEqualFullLex(() -> newLexer("Java"), doc);
        doc.insertString(doc.getLineStartOffset(1500), "*/", null);
        assertTokensEqualFullLex(() -> newLexer("Java"), doc);
    }

    /** Sample text for lexers whose syntax looks nothing like the Java seed. */
    private static String languageSeed(String name) {
        return switch (name) {
            case "Yaml" -> "a: 1\nlist:\n  - x: |\n      block\n      more\n    y: 'q'\n# c\nb: >-\n  folded\nc: [1, 2]\n";
            case "Markdown" -> "# Title\n\n> quote\n- item **bold** `code`\n\n```java\nint a;\n```\n<!-- c\n -->\n[l](u)\n";
            case "Toml" -> "# c\n[a.b]\nk = \"v\"\nm = \"\"\"\nx\n\"\"\"\n[[t]]\nd = 1979-05-27\narr = [[1], [2]]\n";
            case "Properties" -> "# c\nkey=value\nlong = a \\\n  b\n! x\nk2 : v\n";
            case "TypeScript" -> "const a = 1 / 2 / 3;\nlet r = /ab+/g;\nlet s = `x${a + `y${b}`}z`;\nfunction f(x) { return x / 2; }\n";
            default -> "";
        };
    }

    private static String seedText(long seed) throws Exception {
        List<Path> files = List.of(Path.of("src/main/java/jsyntaxpane/Token.java"),
                Path.of("src/main/java/jsyntaxpane/SafePoints.java"));
        String real = Files.readString(files.get((int) (seed % files.size())));
        return real + "\r\n" + "/* tail */\n";
    }

    private static void fuzz(String name, Supplier<Lexer> factory, long seed, String initial) throws Exception {
        Random random = new Random(seed);
        SyntaxDocument doc = new SyntaxDocument(factory.get());
        doc.insertString(0, initial, null);
        int incrementalEdits = 0;
        int edits = 250;
        for (int i = 0; i < edits; i++) {
            int length = doc.getLength();
            switch (random.nextInt(3)) {
                case 0 -> doc.insertString(random.nextInt(length + 1), randomText(random), null);
                case 1 -> {
                    if (length > 0) {
                        int start = random.nextInt(length);
                        doc.remove(start, Math.min(length - start, 1 + random.nextInt(random.nextInt(4) == 0 ? 120 : 6)));
                    }
                }
                default -> {
                    if (length > 0) {
                        int start = random.nextInt(length);
                        doc.replace(start, Math.min(length - start, 1 + random.nextInt(8)), randomText(random), null);
                    }
                }
            }
            if (doc.lastParseIncremental) {
                incrementalEdits++;
            }
            try {
                assertTokensEqualFullLex(factory, doc);
            } catch (AssertionError error) {
                throw new AssertionError(name + " seed " + seed + " edit " + i + ": " + error.getMessage(), error);
            }
        }
        assertTrue(incrementalEdits > edits / 3, name + " should lex most edits incrementally, did " + incrementalEdits);
    }

    private static String randomText(Random random) {
        StringBuilder sb = new StringBuilder();
        int parts = 1 + random.nextInt(3);
        for (int i = 0; i < parts; i++) {
            sb.append(FRAGMENTS[random.nextInt(FRAGMENTS.length)]);
        }
        return sb.toString();
    }

    private static void assertTokensEqualFullLex(Supplier<Lexer> factory, SyntaxDocument doc) throws BadLocationException {
        String text = doc.getText(0, doc.getLength());
        List<Token> expected = new ArrayList<>();
        factory.get().parse(new Segment(text.toCharArray(), 0, text.length()), 0, expected);
        List<Token> actual = doc.tokens;
        int common = Math.min(expected.size(), actual.size());
        for (int i = 0; i < common; i++) {
            Token e = expected.get(i);
            Token a = actual.get(i);
            if (!e.type().equals(a.type()) || e.start() != a.start() || e.length() != a.length()
                    || e.pairValue() != a.pairValue() || e.kind() != a.kind()
                    || e.symbolFlags() != a.symbolFlags()) {
                fail("token " + i + " differs: expected " + e + " but was " + a + " near "
                        + context(text, e.start()) + " (incremental from " + doc.lastLexedFrom + ")");
            }
        }
        assertEquals(expected.size(), actual.size(), "token count (incremental from " + doc.lastLexedFrom + ")");
    }

    private static String context(String text, int at) {
        int from = Math.max(0, at - 30);
        int to = Math.min(text.length(), at + 30);
        return "'" + text.substring(from, to).replace("\n", "\\n").replace("\r", "\\r") + "'";
    }

    private static Lexer newLexer(String name) {
        try {
            return (Lexer) Class.forName("jsyntaxpane.lexers." + name + "Lexer").getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
    }
}
