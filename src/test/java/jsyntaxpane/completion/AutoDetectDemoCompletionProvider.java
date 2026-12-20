package jsyntaxpane.completion;

import java.util.List;
import jsyntaxpane.Completion;
import jsyntaxpane.CompletionContext;
import jsyntaxpane.CompletionProvider;

/** Found by name for the grammar "AutoDetectDemo" in GrammarHeaderTest. */
public class AutoDetectDemoCompletionProvider implements CompletionProvider {
    @Override
    public List<Completion> complete(CompletionContext ctx) {
        return List.of(Completion.of("demo"));
    }
}
