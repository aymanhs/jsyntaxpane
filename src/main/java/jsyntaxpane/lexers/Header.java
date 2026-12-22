/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import java.util.List;
import java.util.Map;

/**
 * What a grammar file declares about its language besides the lexer states (see docs/SYNTAX.md):
 * names, content types, comment syntax, typing helpers, actions, popup menu, completions and raw kit
 * properties. This is plain data; {@code jsyntaxpane.GrammarConfig} turns it into kit configuration.
 *
 * @param language display name, or null
 * @param extendsName grammar whose kit configuration this one builds on, or null
 * @param types content types served by the grammar
 * @param comment one delimiter (line comment) or two (block comment), or null
 * @param autoclose the pairs ({@code ()}, {@code []}, {@code ''}, {@code ""}) typed text closes, or null for all
 * @param dedent true if a typed {@code }} unindents its line
 * @param semicolon true if the grammar offers the add-semicolon action
 * @param mark token kinds the token marker highlights, empty for none
 * @param completions how completions are provided, or null
 * @param abbreviations abbreviation-to-template mappings
 * @param files extensions or whole file names associated with this grammar
 * @param completionItems inline completion suggestions
 * @param actions actions defined or adjusted by the header, by name
 * @param popup explicit popup menu, or null to derive it
 * @param outline how declarations are found and nested, or null if the language has no outline
 * @param blocks the openers (like {@code ":"}) of a language whose blocks are set by indentation, or null
 * @param fold what can be folded, or null if the language has no folding
 * @param config raw kit properties
 */
public record Header(String language, String extendsName, List<String> types, List<String> comment,
        List<String> autoclose, boolean dedent, boolean semicolon, List<String> mark, Completions completions,
        Map<String, ActionSpec> actions, List<Item> popup, jsyntaxpane.outline.OutlineSpec outline,
        List<String> blocks, jsyntaxpane.fold.FoldSpec fold, Map<String, String> config,
        Map<String, String> abbreviations, List<String> files, List<String> completionItems) {

    public static final Header EMPTY = new Header(null, null, List.of(), null, null, false, false, List.of(), null,
            Map.of(), null, null, null, null, Map.of(), Map.of(), List.of(), List.of());

    /** Creates a header without file associations or inline completion suggestions. */
    public Header(String language, String extendsName, List<String> types, List<String> comment,
            List<String> autoclose, boolean dedent, boolean semicolon, List<String> mark, Completions completions,
            Map<String, ActionSpec> actions, List<Item> popup, jsyntaxpane.outline.OutlineSpec outline,
            List<String> blocks, jsyntaxpane.fold.FoldSpec fold, Map<String, String> config,
            Map<String, String> abbreviations) {
        this(language, extendsName, types, comment, autoclose, dedent, semicolon, mark, completions,
                actions, popup, outline, blocks, fold, config, abbreviations, List.of(), List.of());
    }

    /** Creates a header without abbreviation definitions. */
    public Header(String language, String extendsName, List<String> types, List<String> comment,
            List<String> autoclose, boolean dedent, boolean semicolon, List<String> mark, Completions completions,
            Map<String, ActionSpec> actions, List<Item> popup, jsyntaxpane.outline.OutlineSpec outline,
            List<String> blocks, jsyntaxpane.fold.FoldSpec fold, Map<String, String> config) {
        this(language, extendsName, types, comment, autoclose, dedent, semicolon, mark, completions,
                actions, popup, outline, blocks, fold, config, Map.of());
    }

    /** The same header with another outline. */
    public Header withOutline(jsyntaxpane.outline.OutlineSpec other) {
        return new Header(language, extendsName, types, comment, autoclose, dedent, semicolon, mark, completions,
                actions, popup, other, blocks, fold, config, abbreviations, files, completionItems);
    }

    public Header {
        types = List.copyOf(types);
        mark = List.copyOf(mark);
        actions = Map.copyOf(actions);
        config = Map.copyOf(config);
        abbreviations = Map.copyOf(abbreviations);
        files = List.copyOf(files);
        completionItems = List.copyOf(completionItems);
    }

    /** {@code completions res:path}, {@code completions https://...} (an items file) or {@code completions class X}. */
    public record Completions(boolean provider, String value) {}

    /**
     * An {@code action} block. {@code clazz} is null when the block only adjusts an action that exists already;
     * {@code off} removes the action.
     */
    public record ActionSpec(String name, String clazz, String key, String text, String tooltip, String icon,
            boolean off, Map<String, String> set) {
        public ActionSpec {
            set = Map.copyOf(set);
        }
    }

    /** An entry of a {@code popup} block. */
    public sealed interface Item permits Entry, Separator, Reference, Submenu {}

    /** An action by name. */
    public record Entry(String action) implements Item {}

    /** A separator line. */
    public record Separator() implements Item {}

    /** {@code @default-edit} or {@code @edit-tools}. */
    public record Reference(String name) implements Item {}

    /** A submenu; {@code id} (may be null) is what a translation bundle refers to. */
    public record Submenu(String id, String title, List<Item> items) implements Item {
        public Submenu {
            items = List.copyOf(items);
        }
    }
}
