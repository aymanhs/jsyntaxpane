/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import jsyntaxpane.lexers.RuleLexerParser.Cursor;

/**
 * The text after {@code followed by}: alternatives separated by {@code or}, each a sequence of
 * {@code "literal"}, {@code word "x"}, {@code words "x y"}, {@code name}, {@code generics}, {@code end} and
 * {@code /regex/}. Blanks are allowed between the parts of a sequence. It is shared by the rules of a state
 * and by the rules of the {@code outline} block, and compiles to a regex fragment.
 */
final class FollowedBy {
    /** An optional {@code <...>} or {@code [...]} group, such as the type parameters of a declaration. */
    private static final String GENERICS = "(?:<[^\\r\\n]*>[ \\t]*|\\[[^\\]\\r\\n]*\\][ \\t]*|)";
    private static final String END = "(?:[\\r\\n]|$)";

    private FollowedBy() {}

    /** True if the cursor is at something {@link #parse} reads. */
    static boolean ahead(Cursor c, boolean allowName) {
        return c.peek('"') || c.peek('/') || c.ahead("word") || c.ahead("words") || c.ahead("generics")
                || c.ahead("end") || allowName && c.ahead("name");
    }

    /** Reads the alternatives and returns them as a regex fragment (no surrounding lookahead). */
    static String parse(Cursor c, IdChars ids, UnaryOperator<String> regexes, boolean allowName) {
        List<String> alternatives = new ArrayList<>();
        do {
            StringBuilder sequence = new StringBuilder();
            boolean first = true;
            while (ahead(c, allowName)) {
                if (!first) {
                    sequence.append("[ \\t]*");
                }
                first = false;
                sequence.append(atom(c, ids, regexes));
            }
            if (first) {
                throw new IllegalArgumentException("followed by needs a literal, word, words, name, generics, end or regex");
            }
            alternatives.add(sequence.toString());
        } while (c.take("or"));
        return alternatives.size() == 1 ? alternatives.get(0) : "(?:" + String.join("|", alternatives) + ")";
    }

    private static String atom(Cursor c, IdChars ids, UnaryOperator<String> regexes) {
        String part = ids.partClass();
        if (c.take("name")) {
            return regexes.apply("{{name}}");
        } else if (c.take("generics")) {
            return GENERICS;
        } else if (c.take("end")) {
            return END;
        } else if (c.take("words")) {
            return wordAlternation(c.quoted(), ids, false) + "(?!" + part + ")";
        } else if (c.take("word")) {
            String word = c.quoted();
            checkWords(List.of(word), ids);
            return escape(word) + "(?!" + part + ")";
        } else if (c.peek('"')) {
            return escape(c.quoted());
        }
        return regexes.apply(c.regex());
    }

    /** {@code match} then a lookahead for what follows after optional blanks. */
    static String lookahead(String match, String next, boolean negate) {
        return match + (negate ? "(?![ \\t\\f]*(?:" : "(?=[ \\t\\f]*(?:") + next + "))";
    }

    /** What the {@code outline} block can use inside a regex: {@code {{name}}}. */
    static String outlineName(IdChars ids) {
        return "(?:" + ids.startClass() + ids.partClass() + "*)";
    }

    static String wordAlternation(String list, IdChars ids, boolean ignoreCase) {
        List<String> words = new ArrayList<>(List.of(list.trim().split("\\s+")));
        checkWords(words, ids);
        words.sort((a, b) -> b.length() - a.length());
        StringBuilder out = new StringBuilder(ignoreCase ? "(?i:" : "(?:");
        for (int i = 0; i < words.size(); i++) {
            out.append(i == 0 ? "" : "|").append(escape(words.get(i)));
        }
        return out.append(')').toString();
    }

    /** Space-separated literals as one alternation, the longest first so that {@code >>=} wins over {@code >}. */
    static String symbolAlternation(String list) {
        List<String> symbols = new ArrayList<>(List.of(list.trim().split("\\s+")));
        if (symbols.get(0).isEmpty()) {
            throw new IllegalArgumentException("symbols needs at least one symbol");
        }
        symbols.sort((a, b) -> b.length() - a.length());
        StringBuilder out = new StringBuilder("(?:");
        for (int i = 0; i < symbols.size(); i++) {
            out.append(i == 0 ? "" : "|").append(escape(symbols.get(i)));
        }
        return out.append(')').toString();
    }

    static void checkWords(List<String> words, IdChars ids) {
        for (String word : words) {
            if (!ids.isWord(word)) {
                throw new IllegalArgumentException("Invalid word: " + word);
            }
        }
    }

    static String escape(String text) {
        StringBuilder out = new StringBuilder();
        text.codePoints().forEach(cp -> {
            if (cp < 128 && !Character.isLetterOrDigit(cp)) {
                out.append('\\');
            }
            out.appendCodePoint(cp);
        });
        return out.toString();
    }
}
