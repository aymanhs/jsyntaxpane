/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import java.util.BitSet;
import java.util.Collection;

/**
 * An immutable open-addressing set of words that can be probed without allocating.
 * A case-insensitive set folds characters one at a time with {@link Character#toLowerCase(char)}.
 */
final class WordSet {
    private final String[] table;
    private final int mask;
    private final boolean ignoreCase;
    private final BitSet firstChars = new BitSet(128);

    WordSet(Collection<String> words, boolean ignoreCase) {
        this.ignoreCase = ignoreCase;
        int size = Integer.highestOneBit(Math.max(4, words.size() * 2 - 1)) << 1;
        table = new String[size];
        mask = size - 1;
        for (String original : words) {
            String word = ignoreCase ? fold(original) : original;
            int slot = spread(word.hashCode()) & mask;
            while (table[slot] != null && !table[slot].equals(word)) {
                slot = (slot + 1) & mask;
            }
            table[slot] = word;
            char first = original.charAt(0);
            if (first < 128) {
                firstChars.set(first);
                if (ignoreCase) {
                    firstChars.set(Character.toLowerCase(first));
                    firstChars.set(Character.toUpperCase(first));
                }
            }
        }
    }

    boolean ignoreCase() {
        return ignoreCase;
    }

    /** ASCII characters that some word starts with. */
    BitSet firstChars() {
        return firstChars;
    }

    /**
     * Tests text[start, end); hash is the {@link String#hashCode()} formula over that range
     * (over the folded characters for a case-insensitive set).
     */
    boolean contains(CharSequence text, int start, int end, int hash) {
        int length = end - start;
        for (int slot = spread(hash) & mask; table[slot] != null; slot = (slot + 1) & mask) {
            String word = table[slot];
            if (word.length() == length && matches(word, text, start)) {
                return true;
            }
        }
        return false;
    }

    private boolean matches(String word, CharSequence text, int start) {
        for (int i = 0; i < word.length(); i++) {
            char ch = text.charAt(start + i);
            if (word.charAt(i) != (ignoreCase ? Character.toLowerCase(ch) : ch)) {
                return false;
            }
        }
        return true;
    }

    private static String fold(String word) {
        char[] folded = word.toCharArray();
        for (int i = 0; i < folded.length; i++) {
            folded[i] = Character.toLowerCase(folded[i]);
        }
        return new String(folded);
    }

    private static int spread(int hash) {
        return hash ^ (hash >>> 16);
    }
}
