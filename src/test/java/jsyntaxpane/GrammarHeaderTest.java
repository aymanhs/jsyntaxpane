/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import javax.swing.JEditorPane;
import jsyntaxpane.lexers.Header;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

/** The kit-related directives of a .syntax header: language, extends, type, comment. */
public class GrammarHeaderTest {
    private static final String STATES = "state CODE:\n  otherwise -> skip\n";

    private static Header header(String text) throws IOException {
        return RuleLexer.read(new StringReader(text + STATES)).header();
    }

    @Test
    public void headerDirectivesAreRead() throws IOException {
        Header h = header("""
                language "Mine"
                extends java-like
                type text/mine text/x-mine
                type text/mine2   # repeated lines add up
                comment "//"
                """);
        assertEquals("Mine", h.language());
        assertEquals("java-like", h.extendsName());
        assertEquals(List.of("text/mine", "text/x-mine", "text/mine2"), h.types());
        assertEquals(List.of("//"), h.comment());
    }

    @Test
    public void noDirectivesGivesAnEmptyHeader() throws IOException {
        Header h = header("");
        assertNull(h.language());
        assertNull(h.extendsName());
        assertTrue(h.types().isEmpty());
        assertNull(h.comment());
        assertNull(h.popup());
        assertTrue(h.actions().isEmpty());
    }

    @Test
    public void badDirectivesNameTheLine() {
        assertError("Line 2: Duplicate comment", "comment \"#\"\ncomment \"//\"\n");
        assertError("Line 2: Duplicate extends", "extends a\nextends b\n");
        assertError("Line 1: Expected a content type", "type mine\n");
        assertError("Line 1: Empty comment delimiter", "comment \" \"\n");
        assertError("Line 4: 'comment' belongs in the header", STATES + "\ncomment \"#\"\n");
    }

    private static void assertError(String message, String text) {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> RuleLexer.read(new StringReader(text.contains("state ") ? text : text + STATES)));
        assertTrue(ex.getMessage().startsWith(message), ex.getMessage());
    }

    @Test
    public void importedHeadersAreIgnored() throws IOException {
        Header h = RuleLexer.read(new StringReader("import \"inner\" as in\ncomment \"//\"\n"
                + "state CODE:\n  otherwise -> skip\n"),
                name -> new StringReader("type text/inner\ncomment \"#\"\nstate CODE:\n  otherwise -> skip\n")).header();
        assertEquals(List.of("//"), h.comment());
        assertTrue(h.types().isEmpty());
    }

    @Test
    public void directivesReachTheKitConfigAndLegacyFilesStillWin() throws IOException {
        DefaultSyntaxKit.registerSyntax("text/hdrtest", "hdrtest", RuleLexer.read(new StringReader(
                "type text/hdrtest-alias\ncomment \"%%\"\n" + STATES)));
        JEditorPane pane = new JEditorPane();
        DefaultSyntaxKit kit = (DefaultSyntaxKit) pane.getEditorKitForContentType("text/hdrtest");
        assertEquals("\"%%\"", kit.getProperty("Action.toggle-comments.LineComments"));
        // an unrelated default still comes through the parent
        assertEquals("Toggle Comments", kit.getProperty("Action.toggle-comments.MenuText"));
        // the type declared in the header is registered too
        assertEquals("hdrtest", ((DefaultSyntaxKit) pane.getEditorKitForContentType("text/hdrtest-alias"))
                .getSyntaxName());
    }

    @Test
    public void bundledGrammarsDeclareTheirComments() {
        assertEquals("\"#\"", DefaultSyntaxKit.getConfig("python").getString("Action.toggle-comments.LineComments"));
        assertEquals("\"rem\"", DefaultSyntaxKit.getConfig("dosbatch").getString("Action.toggle-comments.LineComments"));
    }

    @Test
    public void extendsInTheHeaderInheritsTheParentConfig() {
        // C++ declares "extends c": it gets C's semicolon action without a config file of its own
        assertEquals(DefaultSyntaxKit.getConfig("c").getString("Action.semicolon"),
                DefaultSyntaxKit.getConfig("cpp").getString("Action.semicolon"));
        assertTrue(DefaultSyntaxKit.getConfig("cpp").getString("Action.semicolon") != null);
    }

    @Test
    public void grammarsIndexListsEveryBundledGrammar() throws Exception {
        java.nio.file.Path dir = java.nio.file.Path.of(RuleLexer.class.getResource("/jsyntaxpane/java.syntax").toURI()).getParent();
        java.util.Set<String> files = new java.util.TreeSet<>();
        try (var stream = java.nio.file.Files.list(dir)) {
            stream.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".syntax"))
                    .forEach(n -> files.add(n.substring(0, n.length() - ".syntax".length())));
        }
        java.util.Set<String> indexed = new java.util.TreeSet<>();
        for (String line : jsyntaxpane.util.JarServiceProvider.readLines("jsyntaxpane/grammars")) {
            if (!line.isEmpty() && line.charAt(0) != '#') {
                indexed.add(line);
            }
        }
        files.remove("java-like"); // tester example, not a content type
        assertEquals(files, indexed);
        for (String name : indexed) {
            assertTrue(!RuleLexer.bundled(name).header().types().isEmpty(), name + " declares no type");
        }
    }

    @Test
    public void bundledTypesAreRegistered() {
        DefaultSyntaxKit.initKit();
        List<String> types = List.of(DefaultSyntaxKit.getContentTypes());
        for (String type : List.of("text/java", "text/js", "text/javascript", "text/cpp", "text/plain", "text/syntax")) {
            assertTrue(types.contains(type), type);
        }
    }

    private static final String FULL = """
            language "Mine"
            autoclose "()" "\\"\\""
            dedent
            semicolon
            mark IDENTIFIER TYPE
            completions res:jsyntaxpane/lua-completions.txt
            action hello:
              class jsyntaxpane.actions.TemplateAction
              key control H
              text "Say hello"
              tooltip "Hello"
              set Template "hi\\n#{selection}"
              set WholeLines true
            action jindent:
              off
            action toggle-comments:
              key control NUMBER_SIGN
            popup:
              @default-edit
              -
              hello
              submenu sub "Sub":
                toggle-lines
                submenu "Deeper":
                  find
              -
              @edit-tools
            config:
              Style.KEYWORD = 0x112233, 1
              PairMarker.Color = 0xffeeaa
            """;

    private static java.util.Map<String, String> compile(String header) throws IOException {
        Header h = header(header);
        return GrammarConfig.compile(h, DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class), "mine",
                java.util.Locale.ROOT);
    }

    @Test
    public void blocksAreParsed() throws IOException {
        Header h = header(FULL);
        assertEquals(List.of("()", "\"\""), h.autoclose());
        assertTrue(h.dedent() && h.semicolon());
        assertEquals(List.of("IDENTIFIER", "TYPE"), h.mark());
        assertEquals("hi\n#{selection}", h.actions().get("hello").set().get("Template"));
        assertTrue(h.actions().get("jindent").off());
        assertEquals("control NUMBER_SIGN", h.actions().get("toggle-comments").key());
        assertEquals(6, h.popup().size());
        Header.Submenu sub = (Header.Submenu) h.popup().get(3);
        assertEquals("sub", sub.id());
        assertEquals(2, sub.items().size());
        assertEquals("Deeper", ((Header.Submenu) sub.items().get(1)).title());
        assertEquals("0x112233, 1", h.config().get("Style.KEYWORD"));
    }

    @Test
    public void headerCompilesToKitProperties() throws IOException {
        java.util.Map<String, String> p = compile(FULL);
        assertEquals("", p.get("Action.quotes"));
        assertEquals("", p.get("Action.brackets"));
        assertEquals(null, p.get("Action.parenthesis"));
        assertTrue(p.get("Action.close-curly").startsWith("jsyntaxpane.actions.JUnindentAction"));
        assertTrue(p.get("Action.semicolon").startsWith("jsyntaxpane.actions.SemicolonAction"));
        assertTrue(p.get("Components").endsWith("jsyntaxpane.components.TokenMarker"));
        assertEquals("IDENTIFIER, TYPE", p.get("TokenMarker.TokenTypes"));
        assertEquals("jsyntaxpane.actions.TemplateAction, control H", p.get("Action.hello"));
        assertEquals("Say hello", p.get("Action.hello.MenuText"));
        assertEquals("hi\n#{selection}", p.get("Action.hello.Template"));
        assertEquals("", p.get("Action.jindent"));
        // a key alone adjusts an existing action and keeps its class
        assertEquals("jsyntaxpane.actions.ToggleCommentsAction, control NUMBER_SIGN", p.get("Action.toggle-comments"));
        assertEquals("${DEFAULT_EDIT_MENU}, -, hello, >${Submenu_sub}, toggle-lines, >Deeper, find, <, <, -, "
                + "${EDIT_TOOLS_MENU}", p.get("PopupMenu"));
        assertEquals("Sub", p.get("Submenu_sub"));
        assertEquals("jsyntaxpane.completion.KeywordCompletionProvider", p.get("Completion.Providers"));
        assertEquals("0xffeeaa", p.get("PairMarker.Color"));
    }

    @Test
    public void derivedPopupPutsLanguageActionsInASubmenuOnlyFromTwo() throws IOException {
        // semicolon alone: a plain entry
        assertEquals("semicolon, -", compile("language \"Mine\"\nsemicolon\n").get("LANGUAGE_MENU"));
        // semicolon and a menu-worthy action: a submenu named after the language
        String two = "language \"Mine\"\nsemicolon\naction x:\n  class a.B\n  text \"X\"\n";
        assertEquals(">Mine, semicolon, x, <, -", compile(two).get("LANGUAGE_MENU"));
        // an action without text (not for menus) and no directives: nothing
        assertNull(compile("action y:\n  class a.B\n  key F9\n").get("LANGUAGE_MENU"));
    }

    @Test
    public void actionWithKeyNeedsSomethingToAdjust() {
        assertThrows(IllegalArgumentException.class, () -> compile("action nonexistent:\n  key F9\n"));
    }

    @Test
    public void derivedMenuReachesTheEditor() {
        DefaultSyntaxKit kit = new DefaultSyntaxKit("c");
        assertEquals("semicolon, -", kit.getConfig().get("LANGUAGE_MENU"));
        assertTrue(java.util.Arrays.asList(kit.getConfig().getPropertyList("PopupMenu")).contains("semicolon"));
    }

    @Test
    public void actionAndPopupErrorsNameTheLine() {
        assertError("Line 2: Unknown action field", "action a:\n  bogus 1\n");
        assertError("Line 3: Unknown menu reference", "popup:\n  -\n  @nope\n");
        assertError("Line 1: Unknown pair", "autoclose \"{}\"\n");
    }

    @Test
    public void javaPopupResolvesItsSubmenuTitle() {
        String[] menu = new DefaultSyntaxKit("java").getConfig().getPropertyList("PopupMenu");
        assertTrue(java.util.Arrays.asList(menu).contains(">Surround with"), String.join("|", menu));
        assertTrue(java.util.Arrays.stream(menu).noneMatch(item -> item.contains("${")));
    }
}
