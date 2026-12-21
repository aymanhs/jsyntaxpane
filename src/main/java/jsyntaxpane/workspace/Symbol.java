package jsyntaxpane.workspace;

import java.nio.file.Path;
import jsyntaxpane.outline.OutlineKind;

/**
 * A declaration found in a file of the workspace by {@link WorkspaceIndex}.
 *
 * @param file      the file (absolute, normalized)
 * @param name      the declared name
 * @param kind      what it declares
 * @param container the names of the enclosing declarations joined with {@code .}, empty at top level
 * @param line      1-based line of the name
 * @param nameStart offset of the name in the file's text (line ends as {@code \n}, no BOM)
 * @param nameEnd   offset after the name
 */
public record Symbol(Path file, String name, OutlineKind kind, String container, int line, int nameStart,
        int nameEnd) {

    /** {@code container.name}, or just the name at top level. */
    public String qualifiedName() {
        return container.isEmpty() ? name : container + "." + name;
    }
}
