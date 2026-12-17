/*
 * Copyright 2008 Ayman Al-Sairafi ayman.alsairafi@gmail.com
 * 
 * Licensed under the Apache License, Version 2.0 (the "License"); 
 * you may not use this file except in compliance with the License. 
 * You may obtain a copy of the License 
 *       at http://www.apache.org/licenses/LICENSE-2.0 
 * Unless required by applicable law or agreed to in writing, software 
 * distributed under the License is distributed on an "AS IS" BASIS, 
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. 
 * See the License for the specific language governing permissions and 
 * limitations under the License.  
 */
package jsyntaxpane;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The restart positions reported by an {@link IncrementalLexer}, sorted by
 * offset, with the lexer state at each.
 */
final class SafePoints {
    private int[] offsets = new int[64];
    private final List<Object> states = new ArrayList<>();

    int size() {
        return states.size();
    }

    int offset(int index) {
        return offsets[index];
    }

    Object state(int index) {
        return states.get(index);
    }

    void clear() {
        states.clear();
    }

    /** Appends a point; offsets must be added in increasing order. */
    void add(int offset, Object state) {
        if (states.size() == offsets.length) {
            offsets = Arrays.copyOf(offsets, offsets.length * 2);
        }
        offsets[states.size()] = offset;
        states.add(state);
    }

    /** The index of the first point whose offset is at least {@code offset}; size() if none. */
    int lowerBound(int offset) {
        int low = 0;
        int high = states.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (offsets[mid] < offset) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    /** The index of the point at exactly {@code offset}, or -1. */
    int indexOf(int offset) {
        int index = lowerBound(offset);
        return index < states.size() && offsets[index] == offset ? index : -1;
    }

    /** Replaces the points in [from, to) with the given new points. */
    void replace(int from, int to, SafePoints replacement) {
        int removed = to - from;
        int added = replacement.size();
        int size = states.size();
        int newSize = size - removed + added;
        if (newSize > offsets.length) {
            offsets = Arrays.copyOf(offsets, Math.max(newSize, offsets.length * 2));
        }
        System.arraycopy(offsets, to, offsets, from + added, size - to);
        System.arraycopy(replacement.offsets, 0, offsets, from, added);
        List<Object> middle = states.subList(from, to);
        middle.clear();
        states.addAll(from, replacement.states);
    }

    /** Adds {@code delta} to the offsets of the points from {@code from} on. */
    void shift(int from, int delta) {
        for (int i = from; i < states.size(); i++) {
            offsets[i] += delta;
        }
    }
}
