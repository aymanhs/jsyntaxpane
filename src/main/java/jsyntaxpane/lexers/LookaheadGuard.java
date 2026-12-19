/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import java.util.BitSet;
import java.util.regex.Pattern;

/**
 * A cheap, conservative pre-check for rules shaped like {@code RUN(?=X*REST)}, such as
 * {@code identifier(?=\s*\(...)}: a simple run followed by a lookahead that skips
 * optional filler and then needs a particular character. It can only answer "no
 * match possible"; when it answers "maybe" the full regex still decides. Anything
 * of another shape, or where backtracking could matter, gets no guard.
 */
final class LookaheadGuard {
    private final RunMatcher prefix;
    private final BitSet skip; // the repeated filler atom X
    private final BitSet next; // possible first characters of REST (never overlaps skip)

    private LookaheadGuard(RunMatcher prefix, BitSet skip, BitSet next) {
        this.prefix = prefix;
        this.skip = skip;
        this.next = next;
    }

    static LookaheadGuard of(String regex, int flags) {
        try {
            int at = regex.indexOf("(?=");
            if (at <= 0 || !regex.endsWith(")")) {
                return null;
            }
            RunMatcher prefix = RunMatcher.of(regex.substring(0, at), flags);
            String inner = regex.substring(at + 3, regex.length() - 1);
            if (prefix == null || !balanced(inner)) {
                return null;
            }
            int end = RunMatcher.atomEnd(inner, 0);
            if (end < 0 || end >= inner.length() || inner.charAt(end) != '*'
                    || (end + 1 < inner.length() && "?+".indexOf(inner.charAt(end + 1)) >= 0)) {
                return null;
            }
            BitSet skip = FirstSet.matching(Pattern.compile(inner.substring(0, end), flags));
            BitSet next = FirstSet.of(inner.substring(end + 1), flags);
            if (next == null || skip.intersects(next)) {
                return null;
            }
            // A shorter run (backtracking) must not be able to satisfy the lookahead.
            if (prefix.repeats() && (prefix.lastSet().intersects(skip) || prefix.lastSet().intersects(next))) {
                return null;
            }
            return new LookaheadGuard(prefix, skip, next);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static boolean balanced(String s) {
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '[') {
                i = FirstSet.classEnd(s, i) - 1;
            } else if (c == '(') {
                depth++;
            } else if (c == ')' && --depth < 0) {
                return false;
            }
        }
        return depth == 0;
    }

    /** False only if the rule cannot match at pos. */
    boolean mayMatch(CharSequence line, int pos) {
        int end = prefix.match(line, pos);
        if (end < 0) {
            return false;
        }
        for (int i = pos; i < end; i++) {
            if (line.charAt(i) >= 128) {
                return true;
            }
        }
        for (int i = end; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c >= 128) {
                return true;
            }
            if (!skip.get(c)) {
                return next.get(c);
            }
        }
        return false;
    }
}
