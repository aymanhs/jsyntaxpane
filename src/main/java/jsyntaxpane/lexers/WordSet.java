/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import java.util.BitSet;
import java.util.Collection;

/** An immutable open-addressing set of words that can be probed without allocating. */
final class WordSet {
    private final String[] table;
    private final int mask;
    private final BitSet firstChars = new BitSet(128);

    WordSet(Collection<String> words) {
        int size = Integer.highestOneBit(Math.max(4, words.size() * 2 - 1)) << 1;
        table = new String[size];
        mask = size - 1;
        for (String word : words) {
            int slot = spread(word.hashCode()) & mask;
            while (table[slot] != null && !table[slot].equals(word)) {
                slot = (slot + 1) & mask;
            }
            table[slot] = word;
            if (word.charAt(0) < 128) {
                firstChars.set(word.charAt(0));
            }
        }
    }

    /** ASCII characters that some word starts with. */
    BitSet firstChars() {
        return firstChars;
    }

    /** Tests text[start, end); hash is the {@link String#hashCode()} formula over that range. */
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

    private static boolean matches(String word, CharSequence text, int start) {
        for (int i = 0; i < word.length(); i++) {
            if (word.charAt(i) != text.charAt(start + i)) {
                return false;
            }
        }
        return true;
    }

    private static int spread(int hash) {
        return hash ^ (hash >>> 16);
    }
}
