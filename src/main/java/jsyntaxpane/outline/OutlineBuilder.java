/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.outline;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;

/**
 * Builds an {@link Outline} from the tokens of a document in one pass, as an {@link OutlineSpec} says; see
 * docs/OUTLINE.md for the rules of each {@link OutlineStrategy}.
 */
public final class OutlineBuilder {
    /** The pair value of {@code {} (its closer is the negative): the same in every bundled grammar. */
    public static final byte BRACE_PAIR = 3;
    /** The pair value of {@code (}: names inside parentheses (arguments, parameters) are never entries. */
    public static final byte PAREN_PAIR = 1;
    private static final int TAB_STOP = 8;
    private static final int LOOKAHEAD = 300;
    private static final int BODY_SCAN = 400;

    private OutlineBuilder() {}

    /**
     * Builds the outline of a document.
     *
     * @param spec how to find and nest entries; null or {@link OutlineStrategy#NONE} gives {@link Outline#UNSUPPORTED}
     * @param tokens the document's tokens in order
     * @param text the document's text
     */
    public static Outline build(OutlineSpec spec, List<Token> tokens, CharSequence text) {
        if (spec == null || spec.strategy() == OutlineStrategy.NONE) {
            return Outline.UNSUPPORTED;
        }
        return new Run(spec, tokens == null ? List.of() : tokens, text).build();
    }

    /** An entry while it is being built. */
    private static final class Entry {
        final OutlineKind kind;
        final String name;
        final int start;
        final int nameStart;
        final int nameEnd;
        final int level;
        final int indent;
        int end;
        final List<Entry> children = new ArrayList<>();

        Entry(OutlineKind kind, String name, int start, int nameStart, int nameEnd, int level, int indent) {
            this.kind = kind;
            this.name = name;
            this.start = start;
            this.nameStart = nameStart;
            this.nameEnd = nameEnd;
            this.level = level;
            this.indent = indent;
            this.end = nameEnd;
        }

        OutlineNode freeze() {
            List<OutlineNode> frozen = new ArrayList<>(children.size());
            for (Entry child : children) {
                frozen.add(child.freeze());
            }
            return new OutlineNode(kind, name, start, nameStart, nameEnd, Math.max(end, nameEnd), frozen);
        }
    }

    /** Where a declaration is: its kind, the name's range, the last token used, and its level. */
    private record Found(OutlineKind kind, int lineStart, int nameStart, int nameEnd, int last, boolean keyword,
            int level) {}

    /** A frame of the brace stack: the body of an entry, or of something that is not one. */
    private static final class Frame {
        Entry entry;
        boolean container;
        boolean constants;
    }

    private static final class Run {
        private final OutlineSpec spec;
        private final List<Token> tokens;
        private final CharSequence text;
        private final int length;
        private final List<Entry> roots = new ArrayList<>();
        private final Map<Integer, Boolean> skippedLines = new HashMap<>();

        // brace walk state
        private final Deque<Frame> stack = new ArrayDeque<>();
        private Entry pending;
        private int consumed = -1;
        private int statement;
        private boolean decided;
        private int angle;

        Run(OutlineSpec spec, List<Token> tokens, CharSequence text) {
            this.spec = spec;
            this.tokens = tokens;
            this.text = text;
            this.length = text.length();
        }

        Outline build() {
            switch (spec.strategy()) {
                case BRACES -> braces();
                case INDENT, LEVELS -> stacked(spec.strategy() == OutlineStrategy.LEVELS);
                default -> flat();
            }
            List<OutlineNode> frozen = new ArrayList<>(roots.size());
            for (Entry root : roots) {
                frozen.add(root.freeze());
            }
            return new Outline(true, frozen);
        }

        // ---- matching ----

        private String textOf(Token token) {
            int end = Math.min(token.end(), length);
            return text.subSequence(Math.min(token.start(), end), end).toString();
        }

        private boolean skipped(int i) {
            if (spec.skipLines() == null) {
                return false;
            }
            int lineStart = lineStart(text, tokens.get(i).start());
            return skippedLines.computeIfAbsent(lineStart, start -> {
                int end = start;
                while (end < length && text.charAt(end) != '\n' && text.charAt(end) != '\r') {
                    end++;
                }
                return spec.skipLines().matcher(text.subSequence(start, end)).find();
            });
        }

        private boolean same(String a, String b) {
            return spec.ignoreCase() ? a.equalsIgnoreCase(b) : a.equals(b);
        }

        private boolean among(List<String> words, String word) {
            for (String candidate : words) {
                if (same(candidate, word)) {
                    return true;
                }
            }
            return false;
        }

        /** The index of the last token before {@code i} that is not a comment, or -1. */
        private int previous(int i) {
            int j = i - 1;
            while (j >= 0 && isComment(tokens.get(j))) {
                j--;
            }
            return j;
        }

        /** The index of the first token after {@code i} that is not a comment. */
        private int next(int i) {
            int j = i + 1;
            while (j < tokens.size() && isComment(tokens.get(j))) {
                j++;
            }
            return j;
        }

        /** The declaration the token at {@code i} starts by one of the rules, or null. */
        private Found match(int i) {
            Token token = tokens.get(i);
            String word = null;
            for (OutlineSpec.Rule rule : spec.rules()) {
                Matcher m = null;
                if (rule.words() != null) {
                    if (!isKeywordLike(token)) {
                        continue;
                    }
                    word = word == null ? textOf(token) : word;
                    if (!among(rule.words(), word)) {
                        continue;
                    }
                } else {
                    if (token.type() != rule.type()) {
                        continue;
                    }
                    word = word == null ? textOf(token) : word;
                    if (rule.pattern() != null) {
                        m = rule.pattern().matcher(word);
                        if (!m.lookingAt()) {
                            continue;
                        }
                    }
                }
                if (rule.when() != null) {
                    int from = Math.min(token.end(), length);
                    if (!rule.when().matcher(text.subSequence(from, Math.min(length, from + LOOKAHEAD))).lookingAt()) {
                        continue;
                    }
                }
                if (!rule.after().isEmpty()) {
                    int p = previous(i);
                    if (p < 0 || !among(rule.after(), textOf(tokens.get(p)))) {
                        continue;
                    }
                }
                Found found = rule.words() != null ? keyword(rule.kind(), i) : named(rule, token, m, i);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }

        private Found named(OutlineSpec.Rule rule, Token token, Matcher m, int i) {
            int start = token.start();
            int end = token.end();
            int level = 1;
            if (m != null) {
                if (m.start(rule.name()) < 0) {
                    return null;
                }
                start = token.start() + m.start(rule.name());
                end = token.start() + m.end(rule.name());
                if (rule.level() > 0 && m.start(rule.level()) >= 0) {
                    level = Math.max(1, m.end(rule.level()) - m.start(rule.level()));
                }
            }
            start = Math.min(start, length);
            end = Math.min(end, length);
            while (start < end && Character.isWhitespace(text.charAt(start))) {
                start++;
            }
            while (end > start && Character.isWhitespace(text.charAt(end - 1))) {
                end--;
            }
            return start < end ? new Found(rule.kind(), lineStart(text, token.start()), start, end, i, false, level)
                    : null;
        }

        /**
         * The declaration a keyword starts: its name is the next identifier. For functions one parenthesized
         * group may come first (a Go receiver, which makes it a method); then the name must be followed by
         * parameters, which rejects a function literal or type such as {@code func(x int) int}. A generic
         * parameter list and Ruby's {@code self.} are skipped, and a qualified name ({@code a.b},
         * {@code A::B}) is one name.
         */
        private Found keyword(OutlineKind kind, int i) {
            int j = angles(next(i));
            boolean receiver = false;
            if (kind.function() && j < tokens.size() && tokens.get(j).pairValue() == PAREN_PAIR) {
                int depth = 0;
                for (; j < tokens.size(); j++) {
                    byte pair = tokens.get(j).pairValue();
                    depth += pair == PAREN_PAIR ? 1 : pair == -PAREN_PAIR ? -1 : 0;
                    if (depth == 0) {
                        break;
                    }
                }
                j = next(j);
                kind = OutlineKind.METHOD;
                receiver = true;
            }
            if (j + 2 < tokens.size() && textOf(tokens.get(j)).equals("self")
                    && textOf(tokens.get(next(j))).equals(".")) {
                j = next(next(j));
            }
            if (j >= tokens.size() || !isName(tokens.get(j))) {
                return null;
            }
            if (kind == OutlineKind.IMPL) {
                // 'impl Trait for Type' is named after the type
                int k = angles(next(j));
                if (k + 1 < tokens.size() && textOf(tokens.get(k)).equals("for") && isName(tokens.get(next(k)))) {
                    j = next(k);
                }
            }
            Token name = tokens.get(j);
            if (receiver) {
                int k = next(j);
                if (k >= tokens.size() || tokens.get(k).pairValue() != PAREN_PAIR && tokens.get(k).pairValue() != 2
                        && !startsWith(tokens.get(k), '<')) {
                    return null;
                }
            }
            int last = j;
            while (true) {
                int dot = next(last);
                int part = dot < tokens.size() ? next(dot) : dot;
                if (part >= tokens.size() || !isName(tokens.get(part)) || tokens.get(dot).type() != TokenType.OPERATOR
                        || !qualifier(textOf(tokens.get(dot)), kind.function()
                                && tokens.get(last).end() == tokens.get(dot).start()
                                && tokens.get(dot).end() == tokens.get(part).start())) {
                    break;
                }
                last = part;
            }
            return new Found(kind, lineStart(text, tokens.get(i).start()), Math.min(name.start(), length),
                    Math.min(tokens.get(last).end(), length), last, true, 1);
        }

        /** A single colon qualifies only a function name written without blanks (Lua {@code a:b}). */
        private static boolean qualifier(String text, boolean adjacentFunction) {
            return text.equals(".") || text.equals("::") || adjacentFunction && text.equals(":");
        }

        private boolean startsWith(Token token, char c) {
            return token.start() < length && text.charAt(token.start()) == c;
        }

        /** Skips a generic parameter list such as {@code <T, U>} at index {@code j}; returns the next index. */
        private int angles(int j) {
            if (j >= tokens.size() || tokens.get(j).type() != TokenType.OPERATOR || !startsWith(tokens.get(j), '<')) {
                return j;
            }
            int depth = 0;
            for (int k = j; k < tokens.size() && k < j + 64; k++) {
                Token token = tokens.get(k);
                if (token.type() == TokenType.OPERATOR) {
                    for (int c = token.start(); c < token.end() && c < length; c++) {
                        depth += text.charAt(c) == '<' ? 1 : text.charAt(c) == '>' ? -1 : 0;
                    }
                    if (depth <= 0) {
                        return next(k);
                    }
                }
            }
            return tokens.size();
        }

        // ---- entries ----

        private Entry entry(OutlineKind kind, Found found, int indent) {
            return new Entry(kind, text.subSequence(found.nameStart, found.nameEnd).toString(), found.lineStart,
                    found.nameStart, found.nameEnd, found.level, indent);
        }

        /** A function directly in a container is a method; a method named like its container is a constructor. */
        private static OutlineKind adjust(OutlineKind kind, String name, Entry parent) {
            if (parent == null || !parent.kind.container()) {
                return kind;
            }
            if (kind == OutlineKind.FUNCTION && parent.kind != OutlineKind.MODULE) {
                kind = OutlineKind.METHOD;
            }
            return kind == OutlineKind.METHOD && (name.equals(parent.name) || name.equals("constructor"))
                    ? OutlineKind.CONSTRUCTOR : kind;
        }

        private Entry add(Found found, Entry parent, int indent) {
            String name = text.subSequence(found.nameStart, found.nameEnd).toString();
            Entry added = entry(adjust(found.kind, name, parent), found, indent);
            (parent == null ? roots : parent.children).add(added);
            consumed = Math.max(consumed, found.last);
            return added;
        }

        // ---- flat ----

        private void flat() {
            for (int i = 0; i < tokens.size(); i++) {
                Found found = i <= consumed || skipped(i) ? null : match(i);
                if (found != null) {
                    roots.add(entry(found.kind, found, 0));
                    consumed = Math.max(consumed, found.last);
                }
            }
        }

        // ---- indent and levels ----

        /** Indent- and level-based nesting: an entry ends before the next one that is not deeper. */
        private void stacked(boolean levels) {
            Deque<Entry> open = new ArrayDeque<>();
            int depth = 0;
            for (int i = 0; i < tokens.size(); i++) {
                Token token = tokens.get(i);
                byte pair = token.pairValue();
                depth = pair > 0 ? depth + 1 : pair < 0 ? Math.max(0, depth - 1) : depth;
                Found found = i <= consumed || depth > 0 || skipped(i) ? null : match(i);
                if (found == null) {
                    continue;
                }
                consumed = found.last;
                int level = levels ? found.level : 1;
                int indent = levels ? 0
                        : found.keyword ? column(found.lineStart) : columnAt(found.lineStart, found.nameStart);
                while (!open.isEmpty() && (levels ? open.peek().level >= level : open.peek().indent >= indent)) {
                    open.pop().end = trimmedEnd(found.lineStart);
                }
                Entry parent = open.peek();
                String name = text.subSequence(found.nameStart, found.nameEnd).toString();
                Entry added = new Entry(adjust(found.kind, name, parent), name, found.lineStart, found.nameStart,
                        found.nameEnd, level, indent);
                (parent == null ? roots : parent.children).add(added);
                open.push(added);
            }
            int end = trimmedEnd(length);
            while (!open.isEmpty()) {
                open.pop().end = end;
            }
        }

        // ---- braces ----

        private boolean isStatementEnd(Token token) {
            return (token.type() == TokenType.OPERATOR || token.type() == TokenType.DELIMITER) && token.length() == 1
                    && token.start() < length && text.charAt(token.start()) == ';';
        }

        /** True where a declaration may start: at top level, or directly in a container body. */
        private boolean accepting() {
            Frame top = stack.peek();
            return top == null || top.container && !top.constants;
        }

        private void resetStatement(int next) {
            statement = next;
            decided = false;
            angle = 0;
        }

        private void braces() {
            int parens = 0;
            for (int i = 0; i < tokens.size(); i++) {
                Token token = tokens.get(i);
                if (skipped(i)) {
                    resetStatement(i + 1);
                    continue;
                }
                byte pair = token.pairValue();
                if (pair == PAREN_PAIR) {
                    if (parens == 0) {
                        memberFunction(i);
                    }
                    parens++;
                } else if (pair == -PAREN_PAIR) {
                    parens = Math.max(0, parens - 1);
                } else if (pair == BRACE_PAIR) {
                    Frame frame = new Frame();
                    if (pending != null) {
                        frame.entry = pending;
                        frame.container = pending.kind.container();
                        frame.constants = pending.kind == OutlineKind.ENUM;
                        pending = null;
                    }
                    stack.push(frame);
                    resetStatement(i + 1);
                } else if (pair == -BRACE_PAIR) {
                    pending = null;
                    if (!stack.isEmpty()) {
                        Frame frame = stack.pop();
                        if (frame.entry != null) {
                            frame.entry.end = Math.min(token.end(), length);
                        }
                    }
                    resetStatement(i + 1);
                } else if (isStatementEnd(token)) {
                    if (parens == 0 && !decided) {
                        memberField(i, true);
                    }
                    if (pending != null) {
                        pending.end = token.end();
                        pending = null;
                    } else if (!stack.isEmpty()) {
                        stack.peek().constants = false;
                    }
                    resetStatement(i + 1);
                } else {
                    if (parens == 0) {
                        track(i);
                    }
                    Found found = parens > 0 || i <= consumed ? null : match(i);
                    if (found == null) {
                        continue;
                    }
                    OutlineKind kind = found.kind;
                    if (pending != null) {
                        // Without ';' (Go), a declaration with no body is never closed: a new type or function
                        // abandons it. A field or other name inside a declaration is just part of it.
                        boolean declaration = kind.container() || kind.function() || kind == OutlineKind.ALIAS;
                        if (!declaration || pending.kind == OutlineKind.FIELD) {
                            continue;
                        }
                        pending = null;
                    }
                    if (!accepting()) {
                        continue; // inside a body, or among enum constants
                    }
                    decided = true;
                    Frame top = stack.peek();
                    Entry added = add(found, top == null ? null : top.entry, 0);
                    pending = added.kind.hasBody() ? added : null;
                }
            }
            while (!stack.isEmpty()) {
                Frame frame = stack.pop();
                if (frame.entry != null) {
                    frame.entry.end = length;
                }
            }
        }

        /** Tracks generic brackets and the first {@code =} of the statement at parenthesis depth 0. */
        private void track(int i) {
            Token token = tokens.get(i);
            if (token.type() != TokenType.OPERATOR || spec.member() == null) {
                return;
            }
            String op = textOf(token);
            if (op.equals("=")) {
                if (!decided && angle == 0) {
                    memberField(i, false);
                    decided = true;
                }
            } else if (isAngle(op)) {
                for (int c = 0; c < op.length(); c++) {
                    angle = Math.max(0, angle + (op.charAt(c) == '<' ? 1 : -1));
                }
            }
        }

        private static boolean isAngle(String op) {
            for (int c = 0; c < op.length(); c++) {
                if (op.charAt(c) != '<' && op.charAt(c) != '>') {
                    return false;
                }
            }
            return !op.isEmpty();
        }

        private boolean memberPossible() {
            return spec.member() != null && !decided && pending == null && accepting();
        }

        /** True if the statement starts with a word the grammar says declares nothing ({@code package}). */
        private boolean ignoredStatement() {
            if (spec.ignoreStatements().isEmpty()) {
                return false;
            }
            int first = statement;
            while (first < tokens.size() && isComment(tokens.get(first))) {
                first++;
            }
            return first < tokens.size() && among(spec.ignoreStatements(), textOf(tokens.get(first)));
        }

        /** The name before the {@code (} at {@code i} is a function if the statement declares one. */
        private void memberFunction(int i) {
            if (!memberPossible()) {
                return;
            }
            int p = previous(i);
            if (p >= statement && tokens.get(p).type() == TokenType.ANNOTATION) {
                return; // the arguments of an annotation
            }
            decided = true;
            if (!spec.member().functions() || p < statement || p <= consumed || !isIdentifier(tokens.get(p))
                    || ignoredStatement()) {
                return;
            }
            String name = textOf(tokens.get(p));
            if (spec.ignoreNames() != null && spec.ignoreNames().matcher(name).matches()) {
                return;
            }
            if (spec.member().body() && !bodyFollows(i)) {
                return;
            }
            int first = p;
            while (first - 2 >= statement && isIdentifier(tokens.get(first - 2))
                    && textOf(tokens.get(first - 1)).equals("::")) {
                first -= 2; // C++ Foo::bar
            }
            Token nameToken = tokens.get(first);
            Found found = new Found(OutlineKind.FUNCTION, lineStart(text, nameToken.start()),
                    Math.min(nameToken.start(), length), Math.min(tokens.get(p).end(), length), p, false, 1);
            Frame top = stack.peek();
            Entry added = add(found, top == null ? null : top.entry, 0);
            pending = added.kind.hasBody() ? added : null;
        }

        /** The name before the {@code =} or {@code ;} at {@code i} is a field if the statement declares one. */
        private void memberField(int i, boolean atEnd) {
            if (!memberPossible() || !spec.member().fields()) {
                return;
            }
            int p = previous(i);
            if (p < statement || p <= consumed || atEnd && p - 1 < statement || !isIdentifier(tokens.get(p))
                    || ignoredStatement()) {
                return;
            }
            String name = textOf(tokens.get(p));
            if (spec.ignoreNames() != null && spec.ignoreNames().matcher(name).matches()) {
                return;
            }
            Token nameToken = tokens.get(p);
            Found found = new Found(OutlineKind.FIELD, lineStart(text, nameToken.start()),
                    Math.min(nameToken.start(), length), Math.min(nameToken.end(), length), p, false, 1);
            Frame top = stack.peek();
            Entry added = add(found, top == null ? null : top.entry, 0);
            pending = atEnd ? null : added;
        }

        /** True if a {@code {} follows the parameters that open at {@code open}, before a {@code ;}. */
        private boolean bodyFollows(int open) {
            int depth = 0;
            int j = open;
            for (; j < tokens.size(); j++) {
                byte pair = tokens.get(j).pairValue();
                depth += pair == PAREN_PAIR ? 1 : pair == -PAREN_PAIR ? -1 : 0;
                if (depth == 0) {
                    break;
                }
            }
            for (int k = j + 1; k < tokens.size() && k < j + BODY_SCAN; k++) {
                Token token = tokens.get(k);
                if (token.pairValue() == BRACE_PAIR) {
                    return true;
                }
                if (token.pairValue() == -BRACE_PAIR || isStatementEnd(token)) {
                    return false;
                }
            }
            return false;
        }

        // ---- text helpers ----

        private int lineStart(CharSequence text, int offset) {
            int i = Math.min(offset, text.length());
            while (i > 0 && text.charAt(i - 1) != '\n' && text.charAt(i - 1) != '\r') {
                i--;
            }
            return i;
        }

        /** The column of the first non-blank character of the line starting at {@code lineStart}. */
        private int column(int lineStart) {
            int column = 0;
            for (int i = lineStart; i < length; i++) {
                char c = text.charAt(i);
                if (c == ' ') {
                    column++;
                } else if (c == '\t') {
                    column = (column / TAB_STOP + 1) * TAB_STOP;
                } else {
                    break;
                }
            }
            return column;
        }

        /** The column of {@code offset} on the line starting at {@code lineStart}. */
        private int columnAt(int lineStart, int offset) {
            int column = 0;
            for (int i = lineStart; i < offset && i < length; i++) {
                column = text.charAt(i) == '\t' ? (column / TAB_STOP + 1) * TAB_STOP : column + 1;
            }
            return column;
        }

        /** The offset after the last non-blank character before {@code offset}. */
        private int trimmedEnd(int offset) {
            int i = Math.min(offset, length);
            while (i > 0 && Character.isWhitespace(text.charAt(i - 1))) {
                i--;
            }
            return i;
        }
    }

    private static boolean isComment(Token token) {
        return token.type() == TokenType.COMMENT || token.type() == TokenType.COMMENT2;
    }

    /** A token a keyword rule may match: grammars type declaring words as keywords, types or identifiers. */
    private static boolean isKeywordLike(Token token) {
        TokenType type = token.type();
        return type == TokenType.KEYWORD || type == TokenType.KEYWORD2 || type == TokenType.TYPE
                || type == TokenType.TYPE2 || type == TokenType.TYPE3 || type == TokenType.IDENTIFIER;
    }

    private static boolean isIdentifier(Token token) {
        return token.type() == TokenType.IDENTIFIER;
    }

    private static boolean isName(Token token) {
        TokenType type = token.type();
        return type == TokenType.IDENTIFIER || type == TokenType.TYPE || type == TokenType.TYPE2
                || type == TokenType.TYPE3;
    }
}
