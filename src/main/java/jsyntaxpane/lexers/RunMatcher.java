/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * A regex fast path for the most common rule shape: a sequence of single-character
 * atoms (classes, escapes like {@code \s}, {@code .} or literals) where only the last
 * may repeat with {@code *} or {@code +}. Such a rule is deterministic, so it is matched
 * without the regex engine and gives exactly the same result as {@code lookingAt}.
 * Anything else is rejected by {@link #of} and stays on the regex engine.
 */
final class RunMatcher {
    private final BitSet[] ascii;
    private final Pattern[] atoms;
    private final int min; // repetitions of the last atom: 1 for plain or '+', 0 for '*'
    private final boolean repeat;

    private RunMatcher(BitSet[] ascii, Pattern[] atoms, int min, boolean repeat) {
        this.ascii = ascii;
        this.atoms = atoms;
        this.min = min;
        this.repeat = repeat;
    }

    /** Returns a matcher equivalent to the regex, or null if it is not of the supported shape. */
    static RunMatcher of(String regex) {
        return of(regex, 0);
    }

    /** As {@link #of(String)} for a pattern compiled with the given {@link Pattern} flags. */
    static RunMatcher of(String regex, int flags) {
        try {
            List<Pattern> atoms = new ArrayList<>();
            int min = 1;
            boolean repeat = false;
            int p = 0;
            while (p < regex.length()) {
                if (repeat) {
                    return null; // nothing may follow a repeated atom
                }
                int end = atomEnd(regex, p);
                if (end < 0) {
                    return null;
                }
                atoms.add(Pattern.compile(regex.substring(p, end), flags));
                p = end;
                if (p < regex.length() && (regex.charAt(p) == '*' || regex.charAt(p) == '+')) {
                    min = regex.charAt(p) == '*' ? 0 : 1;
                    repeat = true;
                    p++;
                }
            }
            if (atoms.isEmpty()) {
                return null;
            }
            BitSet[] ascii = new BitSet[atoms.size()];
            for (int i = 0; i < ascii.length; i++) {
                ascii[i] = FirstSet.matching(atoms.get(i));
            }
            return new RunMatcher(ascii, atoms.toArray(Pattern[]::new), min, repeat);
        } catch (FirstSet.Unsupported | PatternSyntaxException | IndexOutOfBoundsException ex) {
            return null;
        }
    }

    /** End of the single-character atom at p, or -1 if it is anything else. */
    static int atomEnd(String s, int p) {
        char c = s.charAt(p);
        switch (c) {
            case '[':
                return FirstSet.classEnd(s, p);
            case '.':
                return p + 1;
            case '\\': {
                char next = s.charAt(p + 1);
                if ("dDsSwWhHvVtnrfae".indexOf(next) >= 0) {
                    return p + 2;
                }
                if (next == 'p' || next == 'P') {
                    if (s.charAt(p + 2) != '{') {
                        return p + 3;
                    }
                    int close = s.indexOf('}', p);
                    return close < 0 ? -1 : close + 1;
                }
                return Character.isLetterOrDigit(next) ? -1 : p + 2;
            }
            case '(', ')', '|', '*', '+', '?', '{', '}', '^', '$':
                return -1;
            default:
                return Character.isSurrogate(c) ? -1 : p + 1;
        }
    }

    boolean repeats() {
        return repeat;
    }

    /** ASCII characters the last atom matches. */
    BitSet lastSet() {
        return ascii[ascii.length - 1];
    }

    /** Returns the end of the match starting at pos, or -1. */
    int match(CharSequence text, int pos) {
        int length = text.length();
        int i = pos;
        int last = atoms.length - 1;
        for (int k = 0; k < last || (k == last && !repeat); k++) {
            int width = width(k, text, i, length);
            if (width == 0) {
                return -1;
            }
            i += width;
        }
        if (repeat) {
            int count = 0;
            while (i < length) {
                int width = width(last, text, i, length);
                if (width == 0) {
                    break;
                }
                i += width;
                count++;
            }
            if (count < min) {
                return -1;
            }
        }
        return i;
    }

    /** Width in chars of the code point at i if atom k matches it, else 0. */
    private int width(int k, CharSequence text, int i, int length) {
        if (i >= length) {
            return 0;
        }
        char ch = text.charAt(i);
        if (ch < 128) {
            return ascii[k].get(ch) ? 1 : 0;
        }
        int cp = Character.codePointAt(text, i);
        return atoms[k].matcher(new String(Character.toChars(cp))).matches() ? Character.charCount(cp) : 0;
    }
}
