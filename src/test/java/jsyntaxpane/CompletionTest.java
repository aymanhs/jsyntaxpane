package jsyntaxpane;

import java.io.StringReader;
import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.actions.CompleteWordAction;
import jsyntaxpane.actions.CompletionAction;
import jsyntaxpane.completion.ExampleCompletions;
import jsyntaxpane.completion.JavaReflectionCompletionProvider;
import jsyntaxpane.completion.KeywordCompletionProvider;
import jsyntaxpane.lexers.RuleLexer;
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
    public void grammarRegistersProvidersForTheContentType() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane lua = new JEditorPane();
            lua.setContentType("text/lua");
            List<CompletionProvider> providers = CompletionProviders.forContentType("text/lua");
            KeywordCompletionProvider kw = providers.stream().filter(KeywordCompletionProvider.class::isInstance)
                    .map(KeywordCompletionProvider.class::cast).findFirst().orElseThrow();
            assertFalse(kw.isEmpty(), "Grammar completion items are registered");
            assertTrue(CompletionProviders.abbreviations("text/lua").containsKey("fn"));
            assertTrue(CompletionProviders.forContentType("text/plain").isEmpty());
        });
    }

    @Test
    public void legacyCompletionResourceConfigurationStillWorks() throws Exception {
        RuleLexer.Definition grammar = RuleLexer.read(new StringReader(
                "completions res:jsyntaxpane/demo.syntax\nstate CODE:\n  otherwise -> skip\n"));
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.registerSyntax("text/legacy-completion-test", "legacy-completion-test", grammar);
            try {
                JEditorPane editor = new JEditorPane();
                editor.setContentType("text/legacy-completion-test");
                assertTrue(CompletionProviders.forContentType("text/legacy-completion-test").stream()
                        .anyMatch(p -> p instanceof KeywordCompletionProvider kw && !kw.isEmpty()));
            } finally {
                CompletionProviders.clear("text/legacy-completion-test");
            }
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
                assertFalse(CompletionProviders.forContentType("text/yaml").contains(p));
            } finally {
                CompletionProviders.unregister("text/java", p);
            }
            assertFalse(CompletionProviders.forContentType("TEXT/java").contains(p));
        });
    }

    @Test
    public void grammarAbbreviationsWorkForAliasesAndCanBeReplaced() throws Exception {
        RuleLexer.Definition first = RuleLexer.read(new StringReader("""
                language "Abbreviation Test"
                type text/abb-alias
                completions:
                  zzgrammarword
                abbreviations:
                  zq "hello #{p:name}\\nnext"
                state CODE:
                  otherwise -> skip
                """));
        RuleLexer.Definition second = RuleLexer.read(new StringReader("""
                abbreviations:
                  other "replacement"
                state CODE:
                  otherwise -> skip
                """));
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            DefaultSyntaxKit.registerSyntax("text/abb-test", "abb-test", first);
            try {
                assertEquals("hello #{p:name}\nnext", CompletionProviders.abbreviations("text/abb-alias").get("zq"));
                JEditorPane editor = new JEditorPane();
                editor.setContentType("text/abb-test");
                assertTrue(CompletionProviders.forContentType("text/abb-alias").stream()
                        .anyMatch(p -> p instanceof KeywordCompletionProvider));
                editor.setText("zq");
                editor.setCaretPosition(2);
                editor.getActionMap().get("indent").actionPerformed(new java.awt.event.ActionEvent(editor, 0, ""));
                assertEquals("hello name\nnext\n", editor.getText());
                editor.setText("zq");
                editor.setCaretPosition(2);
                new CompletionAction().actionPerformed(editor, (SyntaxDocument) editor.getDocument(), 2, null);
                assertEquals("hello name\nnext\n", editor.getText());

                AbbreviationCompletionProvider custom = new AbbreviationCompletionProvider().add("other", "override");
                CompletionProviders.register("text/abb-test", custom);
                try {
                    DefaultSyntaxKit.registerSyntax("text/abb-test", "abb-test", second);
                    assertFalse(CompletionProviders.abbreviations("text/abb-test").containsKey("zq"));
                    assertFalse(CompletionProviders.forContentType("text/abb-test").stream()
                            .anyMatch(p -> p instanceof KeywordCompletionProvider));
                    assertEquals("override", CompletionProviders.abbreviations("text/abb-test").get("other"));
                } finally {
                    CompletionProviders.unregister("text/abb-test", custom);
                }
                assertEquals("replacement", CompletionProviders.abbreviations("text/abb-test").get("other"));
                CompletionProviders.clear("text/abb-test");
                assertTrue(CompletionProviders.abbreviations("text/abb-test").isEmpty());
            } finally {
                CompletionProviders.clear("text/abb-test");
                CompletionProviders.clear("text/abb-alias");
            }
        });
    }

    @Test
    public void inMemoryGrammarUsesItsOwnAbbreviationsWithoutReplacingTheRegistry() throws Exception {
        RuleLexer.Definition definition = RuleLexer.read(new StringReader("""
                completions:
                  zzlocalword
                abbreviations:
                  zq "local"
                state CODE:
                  otherwise -> skip
                """));
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            DefaultSyntaxKit kit = new DefaultSyntaxKit("java", definition);
            assertFalse(kit.getAbbreviations().containsKey("psvm"));
            assertTrue(CompletionProviders.abbreviations("text/java").containsKey("psvm"));
            JEditorPane editor = new JEditorPane();
            editor.setEditorKit(kit);
            assertTrue(kit.getCompletionProviders().stream()
                    .filter(KeywordCompletionProvider.class::isInstance)
                    .map(p -> labels(p, editor)).anyMatch(items -> items.contains("zzlocalword")));
            editor.setText("zq");
            editor.setCaretPosition(2);
            new CompletionAction().actionPerformed(editor, (SyntaxDocument) editor.getDocument(), 2, null);
            assertEquals("local", editor.getText());
            assertFalse(CompletionProviders.abbreviations("text/java").containsKey("zq"));
        });
    }

    @Test
    public void newGrammarAbbreviationsAndAliasesAreAvailable() {
        DefaultSyntaxKit.initKit();
        for (String type : List.of("lua", "xml", "xhtml", "markdown", "yaml", "toml", "json", "properties",
                "xpath", "syntax")) {
            assertFalse(CompletionProviders.abbreviations("text/" + type).isEmpty(), type);
        }
        assertEquals(CompletionProviders.abbreviations("text/javascript"), CompletionProviders.abbreviations("text/js"));
        assertEquals("public ", CompletionProviders.abbreviations("text/java").get("pu"));
        assertEquals("if __name__ == \"__main__\":\n    #{p:main()}",
                CompletionProviders.abbreviations("text/python").get("main"));
        assertEquals("printf(\"#{p:%d}\\n\", #{p:});", CompletionProviders.abbreviations("text/c").get("pf"));
    }

}
