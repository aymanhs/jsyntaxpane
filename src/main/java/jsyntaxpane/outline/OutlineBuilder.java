/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.outline;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;

/**
 * Builds an {@link Outline} from the tokens of a document in one pass; see docs/OUTLINE.md for the rules of
 * each {@link OutlineStrategy}.
 */
public final class OutlineBuilder {
    /** The pair value of {@code {} (its closer is the negative): the same in every bundled grammar. */
    public static final byte BRACE_PAIR = 3;
    /** The pair value of {@code (}: names inside parentheses (arguments, parameters) are never entries. */
    public static final byte PAREN_PAIR = 1;
    private static final int TAB_STOP = 8;

    private OutlineBuilder() {}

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

    /**
     * Builds the outline of a document.
     *
     * @param strategy how to nest; {@link OutlineStrategy#NONE} gives {@link Outline#UNSUPPORTED}
     * @param tokens the document's tokens in order
     * @param text the document's text
     */
    public static Outline build(OutlineStrategy strategy, List<Token> tokens, CharSequence text) {
        if (strategy == OutlineStrategy.NONE) {
            return Outline.UNSUPPORTED;
        }
        List<Entry> roots = new ArrayList<>();
        if (tokens != null) {
            switch (strategy) {
                case BRACES -> braces(tokens, text, roots);
                case INDENT, LEVELS -> stacked(strategy == OutlineStrategy.LEVELS, tokens, text, roots);
                default -> {
                    for (int i = 0; i < tokens.size(); i++) {
                        OutlineKind kind = OutlineKind.of(tokens.get(i).symbolFlags());
                        Found found = kind == null ? null : find(tokens, i, kind, text);
                        if (found != null) {
                            roots.add(entry(found, 1, 0, text));
                            i = Math.max(i, found.last);
                        }
                    }
                }
            }
        }
        List<OutlineNode> frozen = new ArrayList<>(roots.size());
        for (Entry root : roots) {
            frozen.add(root.freeze());
        }
        return new Outline(true, frozen);
    }

    /** Where an anchor's declaration is: its kind, the name's range and the last token used. */
    private record Found(OutlineKind kind, int lineStart, int nameStart, int nameEnd, int last, boolean keyword) {}

    private static Entry entry(Found found, int level, int indent, CharSequence text) {
        return entry(found.kind, found, level, indent, text);
    }

    private static Entry entry(OutlineKind kind, Found found, int level, int indent, CharSequence text) {
        return new Entry(kind, text.subSequence(found.nameStart, found.nameEnd).toString(), found.lineStart,
                found.nameStart, found.nameEnd, level, indent);
    }

    /** A keyword anchor; a grammar may type a declaring word such as C's {@code struct} as a type. */
    private static boolean isKeyword(Token token) {
        TokenType type = token.type();
        return type == TokenType.KEYWORD || type == TokenType.KEYWORD2 || type == TokenType.TYPE;
    }

    private static boolean isName(Token token) {
        TokenType type = token.type();
        return type == TokenType.IDENTIFIER || type == TokenType.TYPE || type == TokenType.TYPE2
                || type == TokenType.TYPE3;
    }

    private static boolean isComment(Token token) {
        return token.type() == TokenType.COMMENT || token.type() == TokenType.COMMENT2;
    }

    /**
     * Finds the declaration an anchor token starts, or null if there is none. A keyword anchor
     * ({@code class}, {@code func}, ...) takes the next identifier as its name; for functions it first skips one
     * parenthesized group (a Go receiver, which makes a method) and requires the name to be followed by
     * {@code (} or {@code [}, so function literals and types are not entries. A heading or section anchor is a
     * whole line, whose name is the text without the markers. Any other anchor is the name itself.
     */
    private static Found find(List<Token> tokens, int i, OutlineKind kind, CharSequence text) {
        Token anchor = tokens.get(i);
        int length = text.length();
        int start = Math.min(anchor.start(), length);
        int end = Math.min(anchor.end(), length);
        int lineStart = lineStart(text, start);
        if (kind == OutlineKind.HEADING || kind == OutlineKind.SECTION) {
            while (start < end && isMarker(text.charAt(start))) {
                start++;
            }
            while (end > start && isMarker(text.charAt(end - 1))) {
                end--;
            }
            return start < end ? new Found(kind, lineStart, start, end, i, false) : null;
        }
        if (kind == OutlineKind.KEY) {
            while (start < end && isKeyMarker(text.charAt(start))) {
                start++;
            }
            while (end > start && isKeyMarker(text.charAt(end - 1))) {
                end--;
            }
            return start < end ? new Found(kind, lineStart, start, end, i, false) : null;
        }
        if (!isKeyword(anchor)) {
            return new Found(kind, lineStart, start, end, i, false);
        }
        int j = angles(tokens, next(tokens, i), text);
        boolean function = kind.ordinal() >= OutlineKind.FUNCTION.ordinal()
                && kind.ordinal() <= OutlineKind.CONSTRUCTOR.ordinal();
        boolean receiver = false;
        if (function && j < tokens.size() && tokens.get(j).pairValue() == PAREN_PAIR) {
            int depth = 0;
            for (; j < tokens.size(); j++) {
                byte pair = tokens.get(j).pairValue();
                depth += pair == PAREN_PAIR ? 1 : pair == -PAREN_PAIR ? -1 : 0;
                if (depth == 0) {
                    break;
                }
            }
            j = next(tokens, j);
            kind = OutlineKind.METHOD;
            receiver = true;
        }
        if (j + 2 < tokens.size() && tokenText(tokens.get(j), text).equals("self")
                && tokenText(tokens.get(next(tokens, j)), text).equals(".")) {
            j = next(tokens, next(tokens, j)); // Ruby: def self.name
        }
        if (j >= tokens.size() || !isName(tokens.get(j))) {
            return null;
        }
        if (kind == OutlineKind.IMPL) {
            // 'impl Trait for Type' is named after the type
            int k = angles(tokens, next(tokens, j), text);
            if (k < tokens.size() && k + 1 < tokens.size() && text.subSequence(Math.min(tokens.get(k).start(), length),
                    Math.min(tokens.get(k).end(), length)).toString().equals("for") && isName(tokens.get(next(tokens, k)))) {
                j = next(tokens, k);
            }
        }
        Token name = tokens.get(j);
        if (receiver) {
            // After a parenthesized group, only a name followed by parameters is a method: this rejects a
            // function literal or type such as 'func(x int) int'.
            int k = next(tokens, j);
            if (k >= tokens.size() || tokens.get(k).pairValue() != PAREN_PAIR && tokens.get(k).pairValue() != 2
                    && !startsWith(tokens.get(k), '<', text)) {
                return null;
            }
        }
        // a qualified name (Lua a.b:c, SQL schema.table, Ruby A::B) is one name
        int last = j;
        while (true) {
            int dot = next(tokens, last);
            int part = dot < tokens.size() ? next(tokens, dot) : dot;
            if (part >= tokens.size() || !isName(tokens.get(part)) || tokens.get(dot).type() != TokenType.OPERATOR
                    || !qualifier(tokenText(tokens.get(dot), text), function && tokens.get(last).end() == tokens.get(dot).start()
                            && tokens.get(dot).end() == tokens.get(part).start())) {
                break;
            }
            last = part;
        }
        return new Found(kind, lineStart, Math.min(name.start(), length),
                Math.min(tokens.get(last).end(), length), last, true);
    }

    /** A single colon qualifies only a function name written without blanks (Lua {@code a:b}); in {@code class A : B} it is inheritance. */
    private static boolean qualifier(String text, boolean adjacentFunction) {
        return text.equals(".") || text.equals("::") || adjacentFunction && text.equals(":");
    }

    private static String tokenText(Token token, CharSequence text) {
        int end = Math.min(token.end(), text.length());
        return text.subSequence(Math.min(token.start(), end), end).toString();
    }

    private static boolean startsWith(Token token, char c, CharSequence text) {
        return token.start() < text.length() && text.charAt(token.start()) == c;
    }

    /** Skips a generic parameter list such as {@code <T, U>} at index {@code j}; returns the next index. */
    private static int angles(List<Token> tokens, int j, CharSequence text) {
        if (j >= tokens.size() || tokens.get(j).type() != TokenType.OPERATOR || !startsWith(tokens.get(j), '<', text)) {
            return j;
        }
        int depth = 0;
        for (int k = j; k < tokens.size() && k < j + 64; k++) {
            Token token = tokens.get(k);
            if (token.type() == TokenType.OPERATOR) {
                for (int c = token.start(); c < token.end() && c < text.length(); c++) {
                    depth += text.charAt(c) == '<' ? 1 : text.charAt(c) == '>' ? -1 : 0;
                }
                if (depth <= 0) {
                    return next(tokens, k);
                }
            }
        }
        return tokens.size();
    }

    private static boolean isKeyMarker(char c) {
        return c == '=' || c == ':' || Character.isWhitespace(c);
    }

    private static boolean isMarker(char c) {
        return c == '#' || c == '[' || c == ']' || Character.isWhitespace(c);
    }

    /** The index of the first token after {@code i} that is not a comment. */
    private static int next(List<Token> tokens, int i) {
        int j = i + 1;
        while (j < tokens.size() && isComment(tokens.get(j))) {
            j++;
        }
        return j;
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

    private static boolean isStatementEnd(Token token, CharSequence text) {
        return (token.type() == TokenType.OPERATOR || token.type() == TokenType.DELIMITER) && token.length() == 1
                && token.start() < text.length() && text.charAt(token.start()) == ';';
    }

    /** A frame of the brace stack: the body of an entry, or of something that is not one. */
    private static final class Frame {
        Entry entry;
        boolean container;
        boolean constants;
    }

    private static void braces(List<Token> tokens, CharSequence text, List<Entry> roots) {
        Deque<Frame> stack = new ArrayDeque<>();
        Entry pending = null;
        int parens = 0;
        int consumed = -1;
        for (int i = 0; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            byte pair = token.pairValue();
            if (pair == PAREN_PAIR) {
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
            } else if (pair == -BRACE_PAIR) {
                pending = null;
                if (!stack.isEmpty()) {
                    Frame frame = stack.pop();
                    if (frame.entry != null) {
                        frame.entry.end = Math.min(token.end(), text.length());
                    }
                }
            } else if (isStatementEnd(token, text)) {
                if (pending != null) {
                    pending.end = token.end();
                    pending = null;
                } else if (!stack.isEmpty()) {
                    stack.peek().constants = false;
                }
            } else {
                OutlineKind kind = OutlineKind.of(token.symbolFlags());
                if (kind == null || parens > 0 || i <= consumed) {
                    continue;
                }
                Found found = find(tokens, i, kind, text);
                if (found == null) {
                    continue;
                }
                kind = found.kind;
                if (pending != null) {
                    // Without ';' (Go), a declaration with no body is never closed: a new type or function
                    // abandons it. A field or other name inside a declaration is just part of it.
                    boolean declaration = kind.container() || kind == OutlineKind.ALIAS || kind.ordinal() >= OutlineKind.FUNCTION.ordinal()
                            && kind.ordinal() <= OutlineKind.CONSTRUCTOR.ordinal();
                    if (!declaration || pending.kind == OutlineKind.FIELD) {
                        continue;
                    }
                    pending = null;
                }
                Frame top = stack.peek();
                if (top != null && (!top.container || top.constants)) {
                    continue; // inside a body, or among enum constants
                }
                Entry parent = top == null ? null : top.entry;
                String name = text.subSequence(found.nameStart, found.nameEnd).toString();
                Entry added = entry(adjust(kind, name, parent), found, 1, 0, text);
                consumed = found.last;
                (parent == null ? roots : parent.children).add(added);
                pending = added.kind.hasBody() ? added : null;
            }
        }
        while (!stack.isEmpty()) {
            Frame frame = stack.pop();
            if (frame.entry != null) {
                frame.entry.end = text.length();
            }
        }
    }

    /** Indent- and level-based nesting: an entry ends before the next one that is not deeper. */
    private static void stacked(boolean levels, List<Token> tokens, CharSequence text, List<Entry> roots) {
        Deque<Entry> stack = new ArrayDeque<>();
        int consumed = -1;
        int depth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            byte pair = token.pairValue();
            depth = pair > 0 ? depth + 1 : pair < 0 ? Math.max(0, depth - 1) : depth;
            OutlineKind kind = i <= consumed || depth > 0 ? null : OutlineKind.of(token.symbolFlags());
            Found found = kind == null ? null : find(tokens, i, kind, text);
            if (found == null) {
                continue;
            }
            consumed = found.last;
            kind = found.kind;
            int lineStart = found.lineStart;
            int level = levels ? Math.max(1, token.kind()) : 1;
            int indent = levels ? 0 : found.keyword ? column(text, lineStart) : columnAt(text, lineStart, found.nameStart);
            while (!stack.isEmpty() && (levels ? stack.peek().level >= level : stack.peek().indent >= indent)) {
                stack.pop().end = trimmedEnd(text, lineStart);
            }
            Entry parent = stack.peek();
            String name = text.subSequence(found.nameStart, found.nameEnd).toString();
            Entry added = entry(adjust(kind, name, parent), found, level, indent, text);
            (parent == null ? roots : parent.children).add(added);
            stack.push(added);
        }
        int end = trimmedEnd(text, text.length());
        while (!stack.isEmpty()) {
            stack.pop().end = end;
        }
    }

    private static int lineStart(CharSequence text, int offset) {
        int i = Math.min(offset, text.length());
        while (i > 0 && text.charAt(i - 1) != '\n' && text.charAt(i - 1) != '\r') {
            i--;
        }
        return i;
    }

    /** The column of the first non-blank character of the line starting at {@code lineStart}. */
    private static int column(CharSequence text, int lineStart) {
        int column = 0;
        for (int i = lineStart; i < text.length(); i++) {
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
    private static int columnAt(CharSequence text, int lineStart, int offset) {
        int column = 0;
        for (int i = lineStart; i < offset && i < text.length(); i++) {
            column = text.charAt(i) == '\t' ? (column / TAB_STOP + 1) * TAB_STOP : column + 1;
        }
        return column;
    }

    /** The offset after the last non-blank character before {@code offset}. */
    private static int trimmedEnd(CharSequence text, int offset) {
        int i = Math.min(offset, text.length());
        while (i > 0 && Character.isWhitespace(text.charAt(i - 1))) {
            i--;
        }
        return i;
    }
}
