package jsyntaxpane;

import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.actions.CompleteWordAction;
import jsyntaxpane.actions.CompletionAction;
import jsyntaxpane.completion.ExampleCompletions;
import jsyntaxpane.completion.JavaReflectionCompletionProvider;
import jsyntaxpane.completion.KeywordCompletionProvider;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class CompletionTest {

    private static JEditorPane editor(String text, int caret) {
        DefaultSyntaxKit.initKit();
        ExampleCompletions.registerAll();
        JEditorPane e = new JEditorPane();
        e.setContentType("text/java");
        e.setText(text);
        e.setCaretPosition(caret);
        return e;
    }

    private static List<String> labels(CompletionProvider p, JEditorPane e) {
        SyntaxDocument doc = (SyntaxDocument) e.getDocument();
        return p.complete(CompletionContext.at(doc, e.getCaretPosition())).stream().map(Completion::label).toList();
    }

    @Test
    public void contextFindsThePrefixBeforeTheCaret() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane e = editor("int fooBar = x.ge", 17);
            CompletionContext ctx = CompletionContext.at((SyntaxDocument) e.getDocument(), 17);
            assertEquals("ge", ctx.prefix());
            assertTrue(ctx.textBeforePrefix(10).endsWith("x."));
        });
    }

    @Test
    public void wordProviderUsesOtherWordsAndSkipsTheOneBeingTyped() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane e = editor("alphaBeta alphaGamma alp", 24);
            assertEquals(List.of("alphaBeta", "alphaGamma"), labels(new WordCompletionProvider(), e));
            e = editor("alphaBeta alphaGamma", 3);
            // caret inside the first word: "alp" is its prefix; the word itself is not offered
            assertEquals(List.of("alphaGamma"), labels(new WordCompletionProvider(), e));
        });
    }

    @Test
    public void singleMatchIsInsertedWithoutPopup() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane e = editor("uniqueIdentifier = 1;\nuni", 25);
            new CompleteWordAction().actionPerformed(e, (SyntaxDocument) e.getDocument(), 25, null);
            assertEquals("uniqueIdentifier = 1;\nuniqueIdentifier", e.getText());
        });
    }

    @Test
    public void providersAreMergedAndCamelCaseMatched() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane e = editor("gSB", 3);
            CompletionProvider p1 = new KeywordCompletionProvider(List.of("getStringBuilder", "other"));
            CompletionProvider p2 = c -> List.of(Completion.of("getStringBuilder")); // duplicate is merged
            CompletionProviders.register("text/java", p1);
            CompletionProviders.register("text/java", p2);
            try {
                new CompletionAction().actionPerformed(e, (SyntaxDocument) e.getDocument(), 3, null);
                assertEquals("getStringBuilder", e.getText());
            } finally {
                CompletionProviders.unregister("text/java", p1);
                CompletionProviders.unregister("text/java", p2);
            }
        });
    }

    @Test
    public void kitConfigRegistersProvidersForTheContentType() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane lua = new JEditorPane();
            lua.setContentType("text/lua");
            List<CompletionProvider> providers = CompletionProviders.forContentType("text/lua");
            assertEquals(1, providers.size());
            KeywordCompletionProvider kw = (KeywordCompletionProvider) providers.get(0);
            assertFalse(kw.complete(null).isEmpty(), "ItemsURL applied from Completion.Provider.* config");
            assertTrue(CompletionProviders.forContentType("text/yaml").isEmpty());
        });
    }

    @Test
    public void examplesCanBeReplacedPerContentType() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            editor("", 0);
            List<CompletionProvider> saved = CompletionProviders.forContentType("text/ruby");
            CompletionProviders.clear("text/ruby");
            assertTrue(CompletionProviders.forContentType("text/ruby").isEmpty());
            saved.forEach(p -> CompletionProviders.register("text/ruby", p));
        });
    }

    @Test
    public void exampleCompletionsCoverJavaAndGroovy() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            editor("", 0);
            for (String type : new String[] {"text/java", "text/groovy"}) {
                assertTrue(CompletionProviders.abbreviations(type).containsKey("psvm"), type);
                assertTrue(CompletionProviders.forContentType(type).size() >= 3, type);
            }
            for (String type : new String[] {"text/python", "text/javascript", "text/js", "text/typescript", "text/go",
                    "text/rust", "text/kotlin", "text/scala", "text/c", "text/cpp", "text/bash", "text/ruby",
                    "text/sql", "text/clojure", "text/dosbatch"}) {
                List<CompletionProvider> providers = CompletionProviders.forContentType(type);
                assertTrue(providers.stream().anyMatch(p -> p instanceof KeywordCompletionProvider), type + " keywords");
            }
            assertTrue(CompletionProviders.abbreviations("text/python").containsKey("main"));
            assertTrue(CompletionProviders.abbreviations("text/go").containsKey("iferr"));
        });
    }

    @Test
    public void abbreviationsComeFromTheSameRegisteredProvider() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JEditorPane e = editor("psvm", 4);
            assertTrue(CompletionProviders.abbreviations("text/java").containsKey("psvm"));
            // Tab expands it
            e.getActionMap().get("indent").actionPerformed(new java.awt.event.ActionEvent(e, 0, ""));
            assertTrue(e.getText().startsWith("public static void main(String[] args) {"), e.getText());

            // the popup path expands the template too (single match -> applied directly)
            AbbreviationCompletionProvider p = new AbbreviationCompletionProvider().add("zzq", "zzQuux();");
            CompletionProviders.register("text/java", p);
            try {
                JEditorPane e2 = editor("zzq", 3);
                new CompletionAction().actionPerformed(e2, (SyntaxDocument) e2.getDocument(), 3, null);
                assertEquals("zzQuux();", e2.getText());
                assertEquals("zzQuux();", CompletionProviders.abbreviations("text/java").get("zzq"));
            } finally {
                CompletionProviders.unregister("text/java", p);
            }
        });
    }

    @Test
    public void reflectionProviderOffersStaticMembersAndMembersOfDeclaredVariables() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JavaReflectionCompletionProvider p = new JavaReflectionCompletionProvider();
            JEditorPane e = editor("Math.ab", 7);
            assertTrue(labels(p, e).contains("abs(int)"));
            assertFalse(labels(p, e).contains("hashCode()"), "static only for a class name");

            e = editor("String s = \"\";\ns.len", 20);
            assertTrue(labels(p, e).contains("length()"));
            e = editor("nothing here", 12);
            assertTrue(labels(p, e).isEmpty());
        });
    }

    @Test
    public void providersRegisteredForAContentTypeServeEveryEditorOfThatType() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            CompletionProvider p = ctx -> List.of(Completion.of("zzRegisteredOnly"));
            CompletionProviders.register("text/java", p);
            try {
                JEditorPane e = editor("zzR", 3);
                CompletionAction action = (CompletionAction) e.getActionMap().get("complete");
                action.actionPerformed(e, (SyntaxDocument) e.getDocument(), 3, null);
                assertTrue(e.getText().startsWith("zzRegisteredOnly"));
                JEditorPane other = editor("zzR", 3);
                other.setContentType("text/yaml");
                assertTrue(CompletionProviders.forContentType("text/yaml").isEmpty());
            } finally {
                CompletionProviders.unregister("text/java", p);
            }
            assertFalse(CompletionProviders.forContentType("TEXT/java").contains(p));
        });
    }
}
