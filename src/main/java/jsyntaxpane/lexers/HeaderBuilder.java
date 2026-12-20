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
    private jsyntaxpane.outline.OutlineStrategy outline;
    private List<String> blocks;
    private final Map<String, String> config = new LinkedHashMap<>();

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
        for (String candidate : List.of("language", "extends", "type", "comment", "autoclose", "dedent", "semicolon",
                "mark", "completions", "outline", "blocks", "action", "popup", "config")) {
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
                once(completions, keyword);
                String first = c.word();
                if (first.equals("class")) {
                    completions = new Header.Completions(true, c.word());
                } else {
                    completions = new Header.Completions(false, first);
                }
                c.end();
            }
            case "outline" -> {
                once(outline, keyword);
                outline = jsyntaxpane.outline.OutlineStrategy.parse(c.word());
                c.end();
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
                actions, popup,
                outline != null || blocks == null ? outline : jsyntaxpane.outline.OutlineStrategy.INDENT, blocks, config);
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
