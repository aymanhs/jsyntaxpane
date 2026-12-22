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

    /** One part of a sequence: its regex and whether it is the predefined {@code name}. */
    record Atom(String regex, boolean name) {}

    /** Reads the alternatives and returns them as a regex fragment (no surrounding lookahead). */
    static String parse(Cursor c, IdChars ids, UnaryOperator<String> regexes, boolean allowName) {
        return join(alternatives(c, ids, regexes, allowName));
    }

    /** The alternatives as sequences of atoms. */
    static List<List<Atom>> alternatives(Cursor c, IdChars ids, UnaryOperator<String> regexes, boolean allowName) {
        List<List<Atom>> alternatives = new ArrayList<>();
        do {
            List<Atom> sequence = new ArrayList<>();
            while (ahead(c, allowName)) {
                sequence.add(atom(c, ids, regexes));
            }
            if (sequence.isEmpty()) {
                throw new IllegalArgumentException("followed by needs a literal, word, words, name, generics, end or regex");
            }
            alternatives.add(sequence);
        } while (c.take("or"));
        return alternatives;
    }

    /** A sequence's atoms in order, blanks allowed between them. */
    static String sequence(List<Atom> atoms) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < atoms.size(); i++) {
            out.append(i == 0 ? "" : "[ \\t]*").append(atoms.get(i).regex());
        }
        return out.toString();
    }

    static String join(List<List<Atom>> alternatives) {
        List<String> parts = alternatives.stream().map(FollowedBy::sequence).toList();
        return parts.size() == 1 ? parts.get(0) : "(?:" + String.join("|", parts) + ")";
    }

    private static Atom atom(Cursor c, IdChars ids, UnaryOperator<String> regexes) {
        String part = ids.partClass();
        if (c.take("name")) {
            return new Atom(regexes.apply("{{name}}"), true);
        } else if (c.take("generics")) {
            return new Atom(GENERICS, false);
        } else if (c.take("end")) {
            return new Atom(END, false);
        } else if (c.take("words")) {
            return new Atom(wordAlternation(c.quoted(), ids, false) + "(?!" + part + ")", false);
        } else if (c.take("word")) {
            String word = c.quoted();
            checkWords(List.of(word), ids);
            return new Atom(escape(word) + "(?!" + part + ")", false);
        } else if (c.peek('"')) {
            return new Atom(escape(c.quoted()), false);
        }
        return new Atom("(?:" + regexes.apply(c.regex()) + ")", false);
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
