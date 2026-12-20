/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.outline;

import java.util.ArrayList;
import java.util.List;

/**
 * The declarations of a document as a tree, as of the moment it was built (offsets do not follow edits).
 *
 * @param supported false if the document's language has no outline
 * @param roots the top-level entries in document order
 */
public record Outline(boolean supported, List<OutlineNode> roots) {
    /** What a document without an outline strategy returns. */
    public static final Outline UNSUPPORTED = new Outline(false, List.of());

    public Outline {
        roots = List.copyOf(roots);
    }

    /** The entries containing the offset, from the outermost to the innermost; empty if none does. */
    public List<OutlineNode> pathAt(int offset) {
        List<OutlineNode> path = new ArrayList<>();
        List<OutlineNode> level = roots;
        while (true) {
            OutlineNode found = null;
            for (OutlineNode node : level) {
                if (node.contains(offset)) {
                    found = node;
                    break;
                }
            }
            if (found == null) {
                return path;
            }
            path.add(found);
            level = found.children();
        }
    }
}
