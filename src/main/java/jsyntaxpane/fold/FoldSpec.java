/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.fold;

import java.util.List;

/**
 * What a language can fold, from the {@code fold:} block of a grammar header.
 *
 * @param braces fold {@code { }} blocks that span lines
 * @param brackets fold {@code [ ]} blocks that span lines
 * @param comments fold block comments that span lines
 * @param outline fold the body of every outline entry (for languages whose blocks are not braces)
 * @param indent fold lines that are followed by more indented lines
 * @param imports words that start an import statement; consecutive import lines fold as one
 *        region, and so does an import whose {@code ( )} group spans lines
 * @param collapsed the kinds that start folded when a document is loaded (a line of the block ending in
 *        {@code collapsed}), like the imports of a Java file
 */
public record FoldSpec(boolean braces, boolean brackets, boolean comments, boolean outline, boolean indent,
        List<String> imports, java.util.Set<Fold.Kind> collapsed) {
    public FoldSpec {
        imports = List.copyOf(imports);
        collapsed = java.util.Set.copyOf(collapsed);
    }
}
