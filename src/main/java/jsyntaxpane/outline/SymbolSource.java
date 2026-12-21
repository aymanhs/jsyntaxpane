package jsyntaxpane.outline;

import java.util.List;
import javax.swing.JEditorPane;

/**
 * Where an editor looks for names its own document does not declare, typically the other files of a project
 * (see {@code jsyntaxpane.workspace.Workspace}). F12 and Shift+F12 ask it when they have nothing, or more to
 * show, than the document's own outline.
 */
public interface SymbolSource {

    /**
     * A place a name is declared.
     *
     * @param label what to show, for example {@code src/Shape.java:12  class Shape}
     * @param kind  the outline kind for the badge, or null
     * @param open  goes there
     */
    record Place(String label, OutlineKind kind, Runnable open) {
    }

    /** The declarations of the name outside the editor's document, the likeliest first; empty if none. */
    List<Place> definitions(JEditorPane from, Symbols.Target at);

    /**
     * Shows where the name is used, in more files than the document. Returns false to leave it to the editor, which
     * then lists the usages in its own document.
     */
    boolean findUsages(JEditorPane from, Symbols.Target at);

    /**
     * Names declared elsewhere that complete the typed prefix, offered by the editor's completion next to its own
     * candidates. Called on the EDT, so answer from memory. The default offers none.
     */
    default List<jsyntaxpane.Completion> completions(JEditorPane from, String prefix) {
        return List.of();
    }

    String PROPERTY = "jsyntaxpane.symbolSource";

    /** The source installed on the editor, or null. */
    static SymbolSource of(JEditorPane editor) {
        return editor.getClientProperty(PROPERTY) instanceof SymbolSource s ? s : null;
    }

    /** Installs the source for the editor; null removes it. */
    static void install(JEditorPane editor, SymbolSource source) {
        editor.putClientProperty(PROPERTY, source);
    }
}
