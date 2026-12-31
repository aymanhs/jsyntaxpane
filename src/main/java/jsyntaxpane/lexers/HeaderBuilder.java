/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import jsyntaxpane.TokenType;
import jsyntaxpane.lexers.RuleLexerParser.Cursor;

/**
 * Reads the header directives of a grammar file (everything that is not a lexer rule) into a {@link Header}.
 * One directive per line; {@code action}, {@code popup} and {@code config} open a block of indented lines.
 */
final class HeaderBuilder {
    private static final List<String> PAIRS = List.of("()", "[]", "''", "\"\"");

    private String language;
    private String extendsName;
    private final List<String> types = new ArrayList<>();
    private List<String> comment;
    private List<String> autoclose;
    private boolean dedent;
    private boolean semicolon;
    private final List<String> mark = new ArrayList<>();
    private Header.Completions completions;
    private final Map<String, Header.ActionSpec> actions = new LinkedHashMap<>();
    private List<Header.Item> popup;
    private jsyntaxpane.outline.OutlineSpec outline;
    private List<String> blocks;
    private jsyntaxpane.fold.FoldSpec fold;
    private boolean pendingOutline;
    private final Map<String, String> config = new LinkedHashMap<>();
    private final Map<String, String> abbreviations = new LinkedHashMap<>();
    private boolean hasAbbreviations;
    private final List<String> files = new ArrayList<>();
    private final List<String> completionItems = new ArrayList<>();
    private boolean hasCompletionItems;
    private String multilineName;
    private int multilineIndent;
    private final List<String> multilineLines = new ArrayList<>();

    /** The open block, or null. */
    private Block block;

    private interface Block {
        void line(int indent, Cursor c, String text);

        default void end() {}
    }

    boolean inBlock() {
        return block != null;
    }

    void blockLine(int indent, String text) {
        block.line(indent, new Cursor(text), text);
    }

    boolean inMultilineAbbreviation() {
        return multilineName != null;
    }

    void multilineLine(String line) {
        int indent = 0;
        while (indent < line.length() && Character.isWhitespace(line.charAt(indent))) {
            indent++;
        }
        if (indent == multilineIndent && line.substring(indent).equals("\"\"\"")) {
            int margin = multilineLines.stream().filter(s -> !s.isBlank())
                    .mapToInt(s -> {
                        int n = 0;
                        while (n < s.length() && Character.isWhitespace(s.charAt(n))) n++;
                        return n;
                    }).min().orElse(0);
            String template = multilineLines.stream()
                    .map(s -> s.isBlank() ? "" : s.substring(margin))
                    .collect(java.util.stream.Collectors.joining("\n"));
            abbreviations.put(multilineName, template);
            multilineName = null;
            multilineLines.clear();
        } else {
            if (!line.isBlank() && indent <= multilineIndent) {
                throw new IllegalArgumentException("Expected an indented abbreviation line or closing \"\"\"");
            }
            multilineLines.add(line);
        }
    }

    void endBlock() {
        block.end();
        block = null;
    }

    /**
     * Handles a header directive if the line is one; returns false if the keyword is not a header
     * directive. {@code inStates} is true once the first state was seen: directives are errors then.
     */
    boolean directive(Cursor c, boolean inStates) {
        String keyword = null;
        for (String candidate : List.of("language", "extends", "type", "files", "comment", "autoclose", "dedent", "semicolon",
                "mark", "completions", "abbreviations", "outline", "blocks", "fold", "action", "popup", "config")) {
            if (c.take(candidate)) {
                keyword = candidate;
                break;
            }
        }
        if (keyword == null) {
            return false;
        }
        if (inStates) {
            throw new IllegalArgumentException("'" + keyword + "' belongs in the header, before the first state");
        }
        switch (keyword) {
            case "language" -> {
                once(language, keyword);
                language = c.quoted();
                c.end();
            }
            case "extends" -> {
                once(extendsName, keyword);
                extendsName = c.word();
                c.end();
            }
            case "type" -> {
                do {
                    String type = c.word();
                    if (type.indexOf('/') <= 0 || type.endsWith("/")) {
                        throw new IllegalArgumentException("Expected a content type like text/x, got: " + type);
                    }
                    if (!types.contains(type)) {
                        types.add(type);
                    }
                } while (!c.atEnd());
            }
            case "files" -> {
                do {
                    String file = c.word();
                    if (file.contains("/") || file.contains("\\")) {
                        throw new IllegalArgumentException("Expected an extension or a file name: " + file);
                    }
                    files.add(file);
                } while (!c.atEnd());
            }
            case "comment" -> {
                once(comment, keyword);
                List<String> delimiters = new ArrayList<>();
                do {
                    String delimiter = c.quoted();
                    if (delimiter.isBlank()) {
                        throw new IllegalArgumentException("Empty comment delimiter");
                    }
                    delimiters.add(delimiter);
                } while (!c.atEnd() && delimiters.size() < 2);
                c.end();
                comment = delimiters;
            }
            case "autoclose" -> {
                once(autoclose, keyword);
                List<String> pairs = new ArrayList<>();
                if (!c.take("none")) {
                    do {
                        String pair = c.quoted();
                        if (!PAIRS.contains(pair)) {
                            throw new IllegalArgumentException("Unknown pair \"" + pair + "\", expected one of "
                                    + String.join(" ", PAIRS));
                        }
                        pairs.add(pair);
                    } while (!c.atEnd());
                }
                c.end();
                autoclose = pairs;
            }
            case "dedent" -> {
                c.end();
                dedent = true;
            }
            case "semicolon" -> {
                c.end();
                semicolon = true;
            }
            case "mark" -> {
                do {
                    mark.add(c.identifier());
                } while (!c.atEnd());
            }
            case "completions" -> {
                if (hasCompletionItems) {
                    throw new IllegalArgumentException("Duplicate completions");
                }
                once(completions, keyword);
                if (c.take(":")) {
                    c.end();
                    hasCompletionItems = true;
                    block = (indent, entry, raw) -> {
                        do {
                            completionItems.add(entry.peek('"') ? entry.quoted() : entry.word());
                        } while (!entry.atEnd());
                    };
                } else {
                    String first = c.word();
                    if (first.equals("class")) {
                        completions = new Header.Completions(true, c.word());
                    } else {
                        completions = new Header.Completions(false, first);
                    }
                    c.end();
                }
            }
            case "abbreviations" -> {
                if (hasAbbreviations) {
                    throw new IllegalArgumentException("Duplicate abbreviations");
                }
                c.require(":");
                c.end();
                hasAbbreviations = true;
                block = (indent, entry, raw) -> {
                    String name = entry.word();
                    if (abbreviations.containsKey(name)) {
                        throw new IllegalArgumentException("Duplicate abbreviation: " + name);
                    }
                    if (entry.take("\"\"\"")) {
                        entry.end();
                        multilineName = name;
                        multilineIndent = indent;
                    } else {
                        String template = entry.quoted();
                        entry.end();
                        abbreviations.put(name, template);
                    }
                };
            }
            case "outline" -> {
                if (pendingOutline) {
                    throw new IllegalArgumentException("Duplicate outline");
                }
                String strategy = c.word();
                boolean ignoreCase = c.take("ignorecase");
                if (strategy.endsWith(":")) {
                    strategy = strategy.substring(0, strategy.length() - 1);
                } else {
                    c.require(":");
                }
                c.end();
                block = new OutlineBlock(jsyntaxpane.outline.OutlineStrategy.parse(strategy), ignoreCase);
                outline = null;
                pendingOutline = true;
            }
            case "fold" -> {
                once(fold, keyword);
                c.require(":");
                c.end();
                block = new FoldBlock();
            }
            case "blocks" -> {
                once(blocks, keyword);
                if (!c.take("indent")) {
                    throw new IllegalArgumentException("Expected 'blocks indent'");
                }
                List<String> openers = new ArrayList<>();
                while (!c.atEnd()) {
                    openers.add(c.quoted());
                }
                c.end();
                blocks = openers;
            }
            case "action" -> {
                String name = nameAndColon(c);
                if (actions.containsKey(name)) {
                    throw new IllegalArgumentException("Duplicate action: " + name);
                }
                block = new ActionBlock(name);
            }
            case "popup" -> {
                once(popup, keyword);
                c.require(":");
                c.end();
                popup = List.of();
                block = new PopupBlock();
            }
            case "config" -> {
                c.require(":");
                c.end();
                block = new ConfigBlock();
            }
            default -> throw new IllegalStateException(keyword);
        }
        return true;
    }

    private static void once(Object current, String keyword) {
        if (current != null) {
            throw new IllegalArgumentException("Duplicate " + keyword);
        }
    }

    private static String nameAndColon(Cursor c) {
        String name = c.word();
        if (name.endsWith(":")) {
            name = name.substring(0, name.length() - 1);
        } else {
            c.require(":");
        }
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Expected a name");
        }
        c.end();
        return name;
    }

    Header build() {
        return new Header(language, extendsName, types, comment, autoclose, dedent, semicolon, mark, completions,
                actions, popup, outline, blocks, fold, config, abbreviations, files, completionItems);
    }

    /** The lines of a {@code fold} block: braces, brackets, comments, outline, indent, imports words... */
    private final class FoldBlock implements Block {
        private boolean braces;
        private boolean brackets;
        private boolean comments;
        private boolean outlineFolds;
        private boolean indentFolds;
        private final List<String> imports = new ArrayList<>();
        private final java.util.Set<jsyntaxpane.fold.Fold.Kind> collapsed = java.util.EnumSet.noneOf(jsyntaxpane.fold.Fold.Kind.class);

        @Override
        public void line(int indent, Cursor c, String raw) {
            jsyntaxpane.fold.Fold.Kind kind;
            if (c.take("braces")) {
                braces = true;
                kind = jsyntaxpane.fold.Fold.Kind.BRACES;
            } else if (c.take("brackets")) {
                brackets = true;
                kind = jsyntaxpane.fold.Fold.Kind.BRACKETS;
            } else if (c.take("comments")) {
                comments = true;
                kind = jsyntaxpane.fold.Fold.Kind.COMMENT;
            } else if (c.take("outline")) {
                outlineFolds = true;
                kind = jsyntaxpane.fold.Fold.Kind.OUTLINE;
            } else if (c.take("indent")) {
                indentFolds = true;
                kind = jsyntaxpane.fold.Fold.Kind.INDENT;
            } else if (c.take("imports")) {
                kind = jsyntaxpane.fold.Fold.Kind.IMPORTS;
                while (!c.atEnd() && ! c.ahead("collapsed")) {
                    imports.add(c.word());
                }
                if (imports.isEmpty()) {
                    throw new IllegalArgumentException("'imports' needs the words that start an import: " + raw);
                }
            } else {
                throw new IllegalArgumentException(
                    "Expected braces, brackets, comments, outline, indent or imports: " + raw);
            }
            if (c.take("collapsed")) {
                collapsed.add(kind);
            }
            c.end();
        }

        @Override
        public void end() {
            fold = new jsyntaxpane.fold.FoldSpec(braces, brackets, comments, outlineFolds, indentFolds, imports,
                collapsed);
        }
    }

    /**
     * The lines of an {@code outline} block: declaration rules ({@code <kind> keyword ...} or
     * {@code <kind> token ...}), {@code member}, {@code skip /re/}, {@code ignore name /re/} and
     * {@code ignore statement words...}.
     */
    private final class OutlineBlock implements Block {
        private final jsyntaxpane.outline.OutlineStrategy strategy;
        private final boolean ignoreCase;
        private final List<jsyntaxpane.outline.OutlineSpec.Rule> rules = new ArrayList<>();
        private jsyntaxpane.outline.OutlineSpec.Member member;
        private java.util.regex.Pattern skipLines;
        private java.util.regex.Pattern ignoreNames;
        private final List<String> ignoreStatements = new ArrayList<>();
        private final List<String> localAfter = new ArrayList<>();
        private final List<String> localBefore = new ArrayList<>();
        private boolean localTyped;
        private boolean hasLocals;

        OutlineBlock(jsyntaxpane.outline.OutlineStrategy strategy, boolean ignoreCase) {
            this.strategy = strategy;
            this.ignoreCase = ignoreCase;
        }

        private java.util.regex.Pattern pattern(Cursor c, int flags) {
            try {
                return java.util.regex.Pattern.compile(c.regex(), flags);
            } catch (java.util.regex.PatternSyntaxException ex) {
                throw new IllegalArgumentException("Invalid regex: " + ex.getDescription());
            }
        }

        /** The outline sees no identchars of the grammar: a name may contain {@code $}. */
        private static final IdChars OUTLINE_IDS = new IdChars("$");

        @Override
        public void line(int indent, Cursor c, String raw) {
            if (c.take("member")) {
                if (member != null) {
                    throw new IllegalArgumentException("Duplicate member");
                }
                boolean functions = false;
                boolean fields = false;
                boolean body = false;
                while (!c.atEnd()) {
                    if (c.take("function")) {
                        functions = true;
                    } else if (c.take("field")) {
                        fields = true;
                    } else if (c.take("body")) {
                        body = true;
                    } else {
                        throw new IllegalArgumentException("Expected function, field or body: " + raw);
                    }
                }
                if (!functions && !fields) {
                    functions = true;
                    fields = true;
                }
                member = new jsyntaxpane.outline.OutlineSpec.Member(functions, fields, body);
                return;
            }
            if (c.take("local")) {
                hasLocals = true;
                if (c.take("typed")) {
                    localTyped = true;
                } else if (c.take("after")) {
                    do {
                        localAfter.add(c.word());
                    } while (!c.atEnd());
                } else if (c.take("before")) {
                    do {
                        localBefore.add(c.word());
                    } while (!c.atEnd());
                } else {
                    throw new IllegalArgumentException("Expected 'local typed', 'local after words' or 'local before words': " + raw);
                }
                c.end();
                return;
            }
            if (c.take("skip")) {
                skipLines = pattern(c, 0);
                c.end();
                return;
            }
            if (c.take("ignore")) {
                if (c.take("name")) {
                    ignoreNames = pattern(c, 0);
                } else if (c.take("statement")) {
                    do {
                        ignoreStatements.add(c.word());
                    } while (!c.atEnd());
                } else {
                    throw new IllegalArgumentException("Expected 'ignore name /regex/' or 'ignore statement words'");
                }
                c.end();
                return;
            }
            jsyntaxpane.outline.OutlineKind kind = jsyntaxpane.outline.OutlineKind.parse(c.hyphenated());
            List<String> words = null;
            TokenType type = null;
            java.util.regex.Pattern pattern = null;
            if (c.take("keyword")) {
                words = new ArrayList<>();
                do {
                    words.add(c.word());
                } while (!c.atEnd() && !c.ahead("after") && !c.ahead("followed"));
            } else if (c.take("token")) {
                String typeName = c.word();
                try {
                    type = TokenType.valueOf(typeName);
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException("Unknown token type: " + typeName);
                }
                if (c.peek('/')) {
                    pattern = pattern(c, 0);
                }
            } else {
                throw new IllegalArgumentException("Expected 'keyword' or 'token' after " + kind.grammarName());
            }
            java.util.regex.Pattern when = null;
            String followedBy = null;
            List<String> after = new ArrayList<>();
            int level = 0;
            int name = -1;
            while (!c.atEnd()) {
                if (c.take("followed")) {
                    c.require("by");
                    followedBy = FollowedBy.parse(c, OUTLINE_IDS, regex -> regex, false);
                } else if (c.take("after")) {
                    do {
                        after.add(c.word());
                    } while (!c.atEnd() && !c.ahead("followed") && !c.ahead("level") && !c.ahead("name"));
                } else if (c.take("level")) {
                    level = Integer.parseInt(c.integer());
                } else if (c.take("name")) {
                    name = Integer.parseInt(c.integer());
                } else {
                    throw new IllegalArgumentException("Unexpected text in outline rule: " + raw);
                }
            }
            if (followedBy != null) {
                // a keyword is followed by the name, which is then followed by the text; a token is the name
                String gap = words != null ? "[ \\t]+" + FollowedBy.outlineName(OUTLINE_IDS) + "[ \\t]*" : "[ \\t]*";
                when = java.util.regex.Pattern.compile(gap + "(?:" + followedBy + ")", java.util.regex.Pattern.MULTILINE);
            }
            if (words != null && (level != 0 || name >= 0)) {
                throw new IllegalArgumentException("'level' and 'name' belong to token rules");
            }
            int groups = pattern == null ? 0 : pattern.matcher("").groupCount();
            if (name < 0) {
                name = groups >= 1 ? 1 : 0;
            }
            if (name > groups || level > groups) {
                throw new IllegalArgumentException("The regex has only " + groups + " groups");
            }
            if (strategy != jsyntaxpane.outline.OutlineStrategy.LEVELS && level != 0) {
                throw new IllegalArgumentException("'level' is only for 'outline levels'");
            }
            rules.add(new jsyntaxpane.outline.OutlineSpec.Rule(kind, words, type, pattern, when, List.copyOf(after),
                    level, name));
        }

        @Override
        public void end() {
            outline = new jsyntaxpane.outline.OutlineSpec(strategy, ignoreCase, rules, member, skipLines,
                    ignoreNames, ignoreStatements, !hasLocals ? null
                            : new jsyntaxpane.outline.OutlineSpec.Locals(localAfter, localBefore, localTyped));
        }
    }

    private final class ActionBlock implements Block {
        private final String name;
        private String clazz;
        private String key;
        private String text;
        private String tooltip;
        private String icon;
        private boolean off;
        private final Map<String, String> set = new LinkedHashMap<>();

        ActionBlock(String name) {
            this.name = name;
        }

        @Override
        public void line(int indent, Cursor c, String raw) {
            if (c.take("class")) {
                clazz = c.word();
            } else if (c.take("key")) {
                key = c.rest();
            } else if (c.take("text")) {
                text = c.quoted();
            } else if (c.take("tooltip")) {
                tooltip = c.quoted();
            } else if (c.take("icon")) {
                icon = c.word();
            } else if (c.take("off")) {
                off = true;
            } else if (c.take("set")) {
                String param = c.word();
                set.put(param, c.peek('"') ? c.quoted() : c.rest());
            } else {
                throw new IllegalArgumentException("Unknown action field: " + raw);
            }
            c.end();
        }

        @Override
        public void end() {
            if (clazz == null && key == null && text == null && tooltip == null && icon == null && !off
                    && set.isEmpty()) {
                throw new IllegalArgumentException("Action " + name + " has no fields");
            }
            actions.put(name, new Header.ActionSpec(name, clazz, key, text, tooltip, icon, off, set));
        }
    }

    private final class PopupBlock implements Block {
        private record Level(int childIndent, List<Header.Item> items, String id, String title) {}

        private final List<Header.Item> root = new ArrayList<>();
        private final Deque<Level> stack = new ArrayDeque<>();

        PopupBlock() {
            stack.push(new Level(-1, root, null, null));
        }

        @Override
        public void line(int indent, Cursor c, String raw) {
            Level top = stack.peek();
            while (stack.size() > 1 && top.childIndent() >= 0 && indent < top.childIndent()) {
                close();
                top = stack.peek();
            }
            if (top.childIndent() < 0) {
                stack.pop();
                top = new Level(indent, top.items(), top.id(), top.title());
                stack.push(top);
            }
            if (c.take("submenu")) {
                String id = c.peek('"') ? null : c.identifier();
                String title = c.quoted();
                c.require(":");
                c.end();
                stack.push(new Level(-1, new ArrayList<>(), id, title));
                return;
            }
            if (raw.equals("-")) {
                top.items().add(new Header.Separator());
            } else if (raw.startsWith("@")) {
                String name = raw.substring(1);
                if (!name.equals("default-edit") && !name.equals("edit-tools")) {
                    throw new IllegalArgumentException("Unknown menu reference: " + raw);
                }
                top.items().add(new Header.Reference(name));
            } else {
                String action = c.word();
                c.end();
                top.items().add(new Header.Entry(action));
            }
        }

        private void close() {
            Level done = stack.pop();
            stack.peek().items().add(new Header.Submenu(done.id(), done.title(), done.items()));
        }

        @Override
        public void end() {
            while (stack.size() > 1) {
                close();
            }
            popup = List.copyOf(root);
        }
    }

    private final class ConfigBlock implements Block {
        private final StringBuilder lines = new StringBuilder();

        @Override
        public void line(int indent, Cursor c, String raw) {
            lines.append(raw).append('\n');
        }

        @Override
        public void end() {
            Properties properties = new Properties();
            try {
                properties.load(new StringReader(lines.toString()));
            } catch (IOException ex) {
                throw new IllegalArgumentException("Invalid config block: " + ex.getMessage(), ex);
            }
            properties.stringPropertyNames().stream().sorted()
                    .forEach(key -> config.put(key, properties.getProperty(key)));
        }
    }
}
