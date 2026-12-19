package jsyntaxpane;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.RuleLexer;

/**
 * Compares the style each character gets from the JFlex lexer of a language and from its
 * rule grammar ({@code jsyntaxpane/<lang>.syntax}). Token boundaries and gaps do not matter,
 * only the {@link TokenType} of every non-blank character (untokenized text is DEFAULT).
 */
final class LexerParity {
    /** JFlex lexer class names that do not follow the capitalized-name convention. */
    private static final Map<String, String> CLASS_NAMES = Map.ofEntries(
            Map.entry("c", "CLexer"), Map.entry("dosbatch", "DOSBatchLexer"), Map.entry("tal", "TALLexer"),
            Map.entry("xhtml", "XHTMLLexer"), Map.entry("jflex", "JFlexLexer"), Map.entry("xpath", "XPathLexer"),
            Map.entry("javascript", "JavaScriptLexer"), Map.entry("typescript", "TypeScriptLexer"));

    record Diff(int line, int column, String text, TokenType jflex, TokenType rules) {
        @Override
        public String toString() {
            return line + ":" + column + " `" + text + "` jflex=" + jflex + " rules=" + rules;
        }
    }

    /** Result of comparing one text; {@code chars} counts the non-blank characters compared. */
    record Result(int chars, int differing, List<Diff> diffs, int ignored) {
        Result(int chars, int differing, List<Diff> diffs) {
            this(chars, differing, diffs, 0);
        }

        Result plus(Result other) {
            List<Diff> all = new ArrayList<>(diffs);
            all.addAll(other.diffs);
            return new Result(chars + other.chars, differing + other.differing, all, ignored + other.ignored);
        }

        double fraction() {
            return chars == 0 ? 0 : (double) differing / chars;
        }
    }

    static Lexer jflex(String lang) throws Exception {
        String name = CLASS_NAMES.getOrDefault(lang, Character.toUpperCase(lang.charAt(0)) + lang.substring(1) + "Lexer");
        return (Lexer) Class.forName("jsyntaxpane.lexers." + name).getDeclaredConstructor().newInstance();
    }

    static Result compare(String lang, String text) throws Exception {
        return compare(lang, text, null);
    }

    /** As {@link #compare(String, String)}, not counting differences on lines where {@code ignore} finds a match. */
    static Result compare(String lang, String text, Pattern ignore) throws Exception {
        return compare(jflex(lang), RuleLexer.bundled(lang).newLexer(), text, ignore);
    }

    static Result compare(Lexer jflex, Lexer rules, String text, Pattern ignore) {
        TokenType[] expected = styles(jflex, text);
        TokenType[] actual = styles(rules, text);
        int chars = 0;
        int differing = 0;
        int ignored = 0;
        boolean lineIgnored = false;
        if (ignore != null) {
            int lineEnd = text.indexOf('\n');
            lineIgnored = ignore.matcher(text.substring(0, lineEnd < 0 ? text.length() : lineEnd)).find();
        }
        List<Diff> diffs = new ArrayList<>();
        int line = 1;
        int lineStart = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                line++;
                lineStart = i + 1;
                lineIgnored = false;
                if (ignore != null) {
                    int lineEnd = text.indexOf('\n', lineStart);
                    lineIgnored = ignore.matcher(text.substring(lineStart, lineEnd < 0 ? text.length() : lineEnd)).find();
                }
            }
            if (Character.isWhitespace(c)) {
                continue;
            }
            chars++;
            if (expected[i] == actual[i]) {
                continue;
            }
            if (lineIgnored) {
                ignored++;
                continue;
            }
            differing++;
            Diff last = diffs.isEmpty() ? null : diffs.get(diffs.size() - 1);
            if (last != null && last.line == line && last.jflex == expected[i] && last.rules == actual[i]
                    && last.column + last.text.length() >= i - lineStart) {
                diffs.set(diffs.size() - 1, new Diff(line, last.column,
                        text.substring(lineStart + last.column - 1, i + 1), last.jflex, last.rules));
            } else {
                diffs.add(new Diff(line, i - lineStart + 1, String.valueOf(c), expected[i], actual[i]));
            }
        }
        return new Result(chars, differing, diffs, ignored);
    }

    static TokenType[] styles(Lexer lexer, String text) {
        List<Token> tokens = new ArrayList<>();
        lexer.parse(new Segment(text.toCharArray(), 0, text.length()), 0, tokens);
        TokenType[] styles = new TokenType[text.length()];
        Arrays.fill(styles, TokenType.DEFAULT);
        for (Token token : tokens) {
            Arrays.fill(styles, token.start(), Math.min(token.end(), text.length()), token.type());
        }
        return styles;
    }

    private LexerParity() {}
}
