package jsyntaxpane.syntaxkits;

import jsyntaxpane.DefaultSyntaxKit;

/**
 * The one kit class behind every grammar-based content type. You do not use it directly:
 * {@code JEditorPane} creates kits from a class name and tells them nothing else, so
 * {@link DefaultSyntaxKit#registerSyntax(String, String)} registers this class once per content type
 * with a class loader that also defines which grammar that type uses.
 * To use a grammar without registering a type, call {@code new DefaultSyntaxKit("python")}.
 */
public final class GrammarKit extends DefaultSyntaxKit {

    public GrammarKit() {
        super();
    }
}
