/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.outline;

import java.util.List;

/**
 * One entry of an {@link Outline}.
 *
 * @param kind what it is
 * @param name the declared name
 * @param start offset of the start of the line the name is on (modifiers and the keyword before the name
 *            are usually there too); selection and "where is the caret" use [start, end)
 * @param nameStart offset of the name
 * @param nameEnd offset after the name
 * @param end offset after the entry's body, or after the declaration for entries without one; approximate
 *            for methods and fields
 * @param children the entries declared inside, in document order
 */
public record OutlineNode(OutlineKind kind, String name, int start, int nameStart, int nameEnd, int end,
        List<OutlineNode> children) {

    public OutlineNode {
        children = List.copyOf(children);
    }

    /** True if the offset is on the declaration's first line or within its body. */
    public boolean contains(int offset) {
        return offset >= start && offset < Math.max(end, nameEnd);
    }
}
