/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import java.util.BitSet;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Conservative first-character analysis of a regular expression. The result is
 * a superset of the ASCII characters a match can start with, so it may only be
 * used to skip rules, never to select them. Anything not understood yields
 * {@code null}, meaning "any character".
 */
final class FirstSet {
    static final class Unsupported extends RuntimeException {
        Unsupported() {
            super(null, null, false, false);
        }
    }

    private record Part(BitSet set, boolean nullable) {}

    private final String s;
    private final int flags;
    private int p;

    private FirstSet(String regex, int flags) {
        this.s = regex;
        this.flags = flags;
    }

    /** Returns the ASCII characters a match may start with, or null if unknown. */
    static BitSet of(String regex) {
        return of(regex, 0);
    }

    /** As {@link #of(String)} for a pattern compiled with the given {@link Pattern} flags. */
    static BitSet of(String regex, int flags) {
        try {
            FirstSet analysis = new FirstSet(regex, flags);
            Part part = analysis.alt();
            if (analysis.p != regex.length() || part.nullable()) {
                return null;
            }
            return part.set();
        } catch (Unsupported | PatternSyntaxException | IndexOutOfBoundsException ex) {
            return null;
        }
    }

    private Part alt() {
        BitSet set = new BitSet(128);
        boolean nullable = false;
        while (true) {
            Part part = seq();
            set.or(part.set());
            nullable |= part.nullable();
            if (p < s.length() && s.charAt(p) == '|') {
                p++;
            } else {
                return new Part(set, nullable);
            }
        }
    }

    private Part seq() {
        BitSet set = new BitSet(128);
        boolean nullable = true;
        while (p < s.length() && s.charAt(p) != '|' && s.charAt(p) != ')') {
            Part atom = atom();
            boolean optional = atom.nullable() | quantifier();
            if (nullable) {
                set.or(atom.set());
            }
            nullable &= optional;
        }
        return new Part(set, nullable);
    }

    /** Consumes a quantifier; returns true if it allows zero repetitions. */
    private boolean quantifier() {
        if (p >= s.length()) {
            return false;
        }
        boolean zero;
        switch (s.charAt(p)) {
            case '*', '?' -> {
                zero = true;
                p++;
            }
            case '+' -> {
                zero = false;
                p++;
            }
            case '{' -> {
                int close = s.indexOf('}', p);
                if (close < 0) {
                    throw new Unsupported();
                }
                zero = s.startsWith("{0", p);
                p = close + 1;
            }
            default -> {
                return false;
            }
        }
        if (p < s.length() && (s.charAt(p) == '?' || s.charAt(p) == '+')) {
            p++;
        }
        return zero;
    }

    private Part atom() {
        char c = s.charAt(p);
        switch (c) {
            case '(':
                return group();
            case '[': {
                int end = classEnd();
                String text = s.substring(p, end);
                p = end;
                return new Part(matching(Pattern.compile(text, flags)), false);
            }
            case '.':
                p++;
                return new Part(matching(Pattern.compile(".", flags)), false);
            case '^':
            case '$':
                p++;
                return new Part(new BitSet(), true);
            case '\\':
                return escape();
            default:
                p++;
                return literal(c);
        }
    }

    private Part group() {
        p++;
        boolean zeroWidth = false;
        if (s.startsWith("?", p)) {
            if (s.startsWith("?:", p) || s.startsWith("?>", p)) {
                p += 2;
            } else if (s.startsWith("?=", p) || s.startsWith("?!", p)) {
                p += 2;
                zeroWidth = true;
            } else if (s.startsWith("?<=", p) || s.startsWith("?<!", p)) {
                p += 3;
                zeroWidth = true;
            } else if (s.startsWith("?<", p)) {
                int close = s.indexOf('>', p);
                if (close < 0) {
                    throw new Unsupported();
                }
                p = close + 1;
            } else {
                throw new Unsupported(); // inline flags such as (?i)
            }
        }
        Part inner = alt();
        if (p >= s.length() || s.charAt(p) != ')') {
            throw new Unsupported();
        }
        p++;
        return zeroWidth ? new Part(new BitSet(), true) : inner;
    }

    private int classEnd() {
        return classEnd(s, p);
    }

    /** Returns the index after the character class starting at {@code from}. */
    static int classEnd(String s, int from) {
        int depth = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '[') {
                depth++;
            } else if (c == ']' && --depth == 0) {
                return i + 1;
            }
        }
        throw new Unsupported();
    }

    private Part escape() {
        char c = s.charAt(p + 1);
        int end;
        switch (c) {
            case 'b', 'B', 'A', 'Z', 'z', 'G' -> {
                p += 2;
                return new Part(new BitSet(), true);
            }
            case 'd', 'D', 's', 'S', 'w', 'W', 'h', 'H', 'v', 'V', 't', 'n', 'r', 'f', 'a', 'e' -> end = p + 2;
            case 'p', 'P' -> {
                if (s.charAt(p + 2) == '{') {
                    int close = s.indexOf('}', p);
                    if (close < 0) {
                        throw new Unsupported();
                    }
                    end = close + 1;
                } else {
                    end = p + 3;
                }
            }
            case 'Q' -> {
                int quoteEnd = s.indexOf("\\E", p + 2);
                int stop = quoteEnd < 0 ? s.length() : quoteEnd;
                if (stop == p + 2) {
                    throw new Unsupported();
                }
                char first = s.charAt(p + 2);
                p = quoteEnd < 0 ? s.length() : quoteEnd + 2;
                return literal(first);
            }
            default -> {
                if (Character.isLetterOrDigit(c)) {
                    throw new Unsupported();
                }
                p += 2;
                return literal(c);
            }
        }
        String text = s.substring(p, end);
        p = end;
        return new Part(matching(Pattern.compile(text, flags)), false);
    }

    private Part literal(char c) {
        BitSet set = new BitSet(128);
        if (c < 128) {
            set.set(c);
            if ((flags & Pattern.CASE_INSENSITIVE) != 0) {
                set.set(Character.toLowerCase(c));
                set.set(Character.toUpperCase(c));
            }
        }
        return new Part(set, false);
    }

    static BitSet matching(Pattern atom) {
        BitSet set = new BitSet(128);
        for (char c = 0; c < 128; c++) {
            if (atom.matcher(String.valueOf(c)).matches()) {
                set.set(c);
            }
        }
        return set;
    }
}
