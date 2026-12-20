/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;

/** Parser for the resource form of {@link RuleLexer}. */
final class RuleLexerParser {
    private record Line(int number, String text) {}
    /** A parsed file: its lines after the header, kinds, initial state and imports (alias to grammar name). */
    private record Grammar(String initial, Map<String, Short> kinds, List<Line> lines, Map<String, String> imports,
            String identChars, Header header) {}

    static RuleLexer.Definition read(Reader reader, RuleLexer.Imports imports) throws IOException {
        Grammar main = parse(reader);
        RuleLexer.Builder builder = RuleLexer.builder(main.initial());
        builder.identChars(main.identChars());
        builder.header(main.header());
        emit(main, "", builder, imports, new ArrayList<>());
        return builder.build();
    }

    // the caller owns and closes the reader; the BufferedReader is only a view of it
    @SuppressWarnings("resource")
    private static Grammar parse(Reader reader) throws IOException {
        BufferedReader input = reader instanceof BufferedReader buffered ? buffered : new BufferedReader(reader);
        List<Line> lines = new ArrayList<>();
        Map<String, Short> kinds = new LinkedHashMap<>();
        Map<String, String> imports = new LinkedHashMap<>();
        String identChars = "";
        HeaderBuilder header = new HeaderBuilder();
        String initial = null;
        String firstState = null;
        String line;
        int number = 0;
        while ((line = input.readLine()) != null) {
            number++;
            String text = line.trim();
            if (header.inMultilineAbbreviation()) {
                try {
                    header.multilineLine(line);
                } catch (IllegalArgumentException ex) {
                    throw error(new Line(number, text), ex);
                }
                continue;
            }
            if (text.isEmpty() || text.startsWith("#")) {
                continue;
            }
            Line source = new Line(number, text);
            int indent = 0;
            while (Character.isWhitespace(line.charAt(indent))) {
                indent++;
            }
            try {
                if (header.inBlock()) {
                    if (indent > 0) {
                        header.blockLine(indent, text);
                        continue;
                    }
                    header.endBlock();
                }
                Cursor c = new Cursor(text);
                if (c.take("initial")) {
                    if (initial != null) {
                        throw new IllegalArgumentException("Duplicate initial state");
                    }
                    initial = c.identifier();
                    c.end();
                } else if (c.take("kind")) {
                    String name = c.quoted();
                    c.require("=");
                    short value = Short.parseShort(c.integer());
                    c.end();
                    if (name.isEmpty() || value == 0 || kinds.putIfAbsent(name, value) != null) {
                        throw new IllegalArgumentException("Invalid or duplicate kind: " + name);
                    }
                } else if (c.take("identchars")) {
                    identChars = c.quoted();
                    c.end();
                } else if (c.take("import")) {
                    String grammar = c.quoted();
                    c.require("as");
                    String alias = c.identifier();
                    c.end();
                    if (imports.putIfAbsent(alias, grammar) != null) {
                        throw new IllegalArgumentException("Duplicate import alias: " + alias);
                    }
                } else if (indent == 0 && header.directive(c, firstState != null)) {
                    // a header directive, handled by the builder
                } else {
                    if (c.take("state")) {
                        String state = c.identifier();
                        c.require(":");
                        c.end();
                        if (firstState == null) {
                            firstState = state;
                        }
                    }
                    lines.add(source);
                }
            } catch (IllegalArgumentException ex) {
                throw error(source, ex);
            }
        }
        if (header.inMultilineAbbreviation()) {
            throw new IllegalArgumentException("Line " + number + ": Unterminated multiline abbreviation");
        }
        if (header.inBlock()) {
            header.endBlock();
        }
        if (initial == null) {
            initial = firstState;
        }
        if (initial == null) {
            throw new IllegalArgumentException("Lexer definition has no initial state");
        }
        return new Grammar(initial, kinds, lines, imports, identChars, header.build());
    }

    /**
     * Adds a grammar's states to the builder, naming them {@code prefix + name}. Imported grammars are
     * added first under {@code prefix + alias + "."}, and may be referred to as {@code alias.STATE}
     * (or just {@code alias} for their initial state).
     */
    private static void emit(Grammar grammar, String prefix, RuleLexer.Builder builder, RuleLexer.Imports imports,
            List<String> loading) throws IOException {
        Map<String, String> aliasInitial = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : grammar.imports().entrySet()) {
            String name = entry.getValue();
            if (loading.contains(name)) {
                throw new IllegalArgumentException("Circular import: " + String.join(" -> ", loading) + " -> " + name);
            }
            Grammar imported;
            try (Reader source = imports.open(name)) {
                if (source == null) {
                    throw new IllegalArgumentException("Unknown import: " + name);
                }
                imported = parse(source);
            }
            builder.identChars(imported.identChars());
            String importedPrefix = prefix + entry.getKey() + ".";
            loading.add(name);
            emit(imported, importedPrefix, builder, imports, loading);
            loading.remove(loading.size() - 1);
            aliasInitial.put(entry.getKey(), importedPrefix + imported.initial());
        }
        Map<String, Short> kinds = grammar.kinds();
        kinds.forEach((name, value) -> builder.kind(prefix + name, value));
        RuleLexer.StateBuilder state = null;
        for (Line source : grammar.lines()) {
            try {
                Cursor c = new Cursor(source.text());
                if (c.take("state")) {
                    state = builder.state(prefix + c.identifier());
                    c.require(":");
                    c.end();
                    continue;
                }
                if (state == null) {
                    throw new IllegalArgumentException("Rule before first state");
                }
                boolean eol = c.take("eol");
                if (!eol && c.take("include")) {
                    state.include(qualify(c.qualified(), prefix, aliasInitial));
                    c.end();
                    continue;
                }
                String form;
                String expression = null;
                boolean ignoreCase = false;
                if (eol) {
                    form = "eol";
                } else if (c.take("otherwise")) {
                    form = "otherwise";
                } else if (c.take("words")) {
                    form = "words";
                    ignoreCase = c.take("ignorecase");
                    expression = c.quoted();
                } else if (c.take("word")) {
                    form = "word";
                    expression = c.quoted();
                } else if (c.peek('"')) {
                    form = "literal";
                    expression = c.quoted();
                } else {
                    form = "regex";
                    expression = c.regex();
                    ignoreCase = c.regexIgnoreCase();
                }
                c.require("->");
                if (form.equals("otherwise") && c.take("pop")) {
                    c.require(",");
                    c.require("retry");
                    c.end();
                    state.popRetry();
                    continue;
                }
                boolean skip = !eol && c.take("skip");
                if (skip && form.startsWith("word")) {
                    throw new IllegalArgumentException("skip is not supported for word rules");
                }
                TokenType type = skip || eol ? null : TokenType.valueOf(c.identifier());
                RuleLexer.RuleBuilder rule = switch (form) {
                    case "eol" -> state.eol();
                    case "otherwise" -> skip ? state.otherwiseSkip() : state.otherwise(type);
                    case "words" -> state.words(List.of(expression.trim().split("\\s+")), type, ignoreCase);
                    case "word" -> state.word(expression, type);
                    case "literal" -> skip ? state.literalSkip(expression) : state.literal(expression, type);
                    default -> skip ? state.regexSkip(expression, ignoreCase) : state.regex(expression, type, ignoreCase);
                };
                boolean first = eol; // an eol rule starts with its transition, not a token type
                while (first || c.take(",")) {
                    first = false;
                    String action = c.identifier();
                    switch (action) {
                        case "kind" -> {
                            if (c.peek('"')) {
                                String kind = c.quoted();
                                Short id = kinds.get(kind);
                                if (id == null) {
                                    throw new IllegalArgumentException("Unknown kind: " + kind);
                                }
                                rule.kind(id);
                            } else {
                                rule.kind(Short.parseShort(c.integer()));
                            }
                        }
                        case "symbol" -> {
                            int flags = 0;
                            do {
                                if (c.numberAhead()) {
                                    int bits = Integer.parseInt(c.integer());
                                    if (bits < 0 || bits > 255) {
                                        throw new IllegalArgumentException("Symbol bits must be between 0 and 255");
                                    }
                                    flags |= bits;
                                } else {
                                    String flag = c.identifier();
                                    flags |= switch (flag) {
                                        case "DEFINITION" -> Token.SYMBOL_DEFINITION;
                                        case "REFERENCE" -> Token.SYMBOL_REFERENCE;
                                        case "FUNCTION" -> Token.SYMBOL_FUNCTION;
                                        case "CLASS" -> Token.SYMBOL_CLASS;
                                        default -> throw new IllegalArgumentException("Unknown symbol flag: " + flag);
                                    };
                                }
                            } while (!c.atEnd() && !c.peek(','));
                            rule.symbolFlags((byte) flags);
                        }
                        case "pair" -> rule.pair(Byte.parseByte(c.integer()));
                        case "push", "switch" -> {
                            String target = qualify(c.qualified(), prefix, aliasInitial);
                            int[] captures = new int[0];
                            if (c.take("(")) {
                                List<Integer> groups = new ArrayList<>();
                                do {
                                    groups.add(c.take("^") ? -Integer.parseInt(c.integer()) : Integer.parseInt(c.integer()));
                                } while (c.take(","));
                                c.require(")");
                                captures = groups.stream().mapToInt(Integer::intValue).toArray();
                            }
                            if (action.equals("switch")) {
                                rule.switchTo(target, captures);
                            } else if (c.take("balanced")) {
                                rule.pushBalanced(target, captures);
                            } else {
                                rule.push(target, captures);
                            }
                        }
                        case "after", "unless" -> {
                            boolean unless = action.equals("unless");
                            if (unless) {
                                c.require("after");
                            }
                            Set<TokenType> types = new LinkedHashSet<>();
                            Set<Short> kindIds = new LinkedHashSet<>();
                            do {
                                if (c.take("kind")) {
                                    String kind = c.quoted();
                                    Short id = kinds.get(kind);
                                    if (id == null) {
                                        throw new IllegalArgumentException("Unknown kind: " + kind);
                                    }
                                    kindIds.add(id);
                                } else {
                                    types.add(TokenType.valueOf(c.identifier()));
                                }
                            } while (!c.atEnd() && !c.peek(','));
                            if (unless) {
                                rule.unlessAfter(types, kindIds);
                            } else {
                                rule.after(types, kindIds);
                            }
                        }
                        case "pop" -> rule.pop();
                        case "balanceOpen" -> rule.balanceOpen();
                        case "balanceClose" -> rule.balanceClose();
                        default -> throw new IllegalArgumentException("Unknown rule action: " + action);
                    }
                }
                c.end();
            } catch (IllegalArgumentException | IllegalStateException ex) {
                throw error(source, ex);
            }
        }
    }

    private static String qualify(String reference, String prefix, Map<String, String> aliasInitial) {
        if (reference.indexOf('.') >= 0) {
            String alias = reference.substring(0, reference.indexOf('.'));
            if (!aliasInitial.containsKey(alias)) {
                throw new IllegalArgumentException("Unknown import alias: " + alias);
            }
            return prefix + reference;
        }
        String initial = aliasInitial.get(reference);
        return initial != null ? initial : prefix + reference;
    }

    private static IllegalArgumentException error(Line line, RuntimeException cause) {
        return new IllegalArgumentException("Line " + line.number() + ": " + cause.getMessage(), cause);
    }

    static final class Cursor {
        private final String text;
        private int at;

        Cursor(String text) {
            this.text = text;
        }

        private void space() {
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
                at++;
            }
        }

        boolean atEnd() {
            space();
            return at == text.length() || text.charAt(at) == '#';
        }

        boolean peek(char value) {
            space();
            return at < text.length() && text.charAt(at) == value;
        }

        boolean numberAhead() {
            space();
            return at < text.length() && (text.charAt(at) == '-' || Character.isDigit(text.charAt(at)));
        }

        boolean take(String value) {
            space();
            if (!text.startsWith(value, at)) {
                return false;
            }
            int end = at + value.length();
            if (Character.isLetter(value.charAt(value.length() - 1))
                    && end < text.length() && Character.isJavaIdentifierPart(text.charAt(end))) {
                return false;
            }
            at = end;
            return true;
        }

        /** True if the text ahead starts with the word, without reading it. */
        boolean ahead(String value) {
            int mark = at;
            boolean found = take(value);
            at = mark;
            return found;
        }

        void require(String value) {
            if (!take(value)) {
                throw new IllegalArgumentException("Expected " + value);
            }
        }

        /** The rest of the line, trimmed, comments not stripped. */
        String rest() {
            space();
            String value = text.substring(at).trim();
            at = text.length();
            if (value.isEmpty()) {
                throw new IllegalArgumentException("Expected a value");
            }
            return value;
        }

        /** A run of non-blank characters, such as a grammar name or a content type. */
        String word() {
            space();
            int start = at;
            while (at < text.length() && !Character.isWhitespace(text.charAt(at)) && text.charAt(at) != '#') {
                at++;
            }
            if (at == start) {
                throw new IllegalArgumentException("Expected a word");
            }
            return text.substring(start, at);
        }

        String identifier() {
            space();
            int start = at;
            if (at >= text.length() || !Character.isJavaIdentifierStart(text.charAt(at))) {
                throw new IllegalArgumentException("Expected identifier");
            }
            at++;
            while (at < text.length() && Character.isJavaIdentifierPart(text.charAt(at))) {
                at++;
            }
            return text.substring(start, at);
        }

        /** Identifiers joined by hyphens, such as {@code enum-constant}. */
        String hyphenated() {
            StringBuilder name = new StringBuilder(identifier());
            while (at + 1 < text.length() && text.charAt(at) == '-' && Character.isJavaIdentifierStart(text.charAt(at + 1))) {
                at++;
                name.append('-').append(identifier());
            }
            return name.toString();
        }

        /** An identifier optionally qualified with import aliases, such as {@code js.CODE}. */
        String qualified() {
            StringBuilder name = new StringBuilder(identifier());
            while (at < text.length() && text.charAt(at) == '.') {
                at++;
                name.append('.').append(identifier());
            }
            return name.toString();
        }

        String integer() {
            space();
            int start = at;
            if (at < text.length() && text.charAt(at) == '-') {
                at++;
            }
            int digits = at;
            while (at < text.length() && Character.isDigit(text.charAt(at))) {
                at++;
            }
            if (at == digits) {
                throw new IllegalArgumentException("Expected integer");
            }
            return text.substring(start, at);
        }

        String quoted() {
            space();
            if (at == text.length() || text.charAt(at++) != '"') {
                throw new IllegalArgumentException("Expected quoted string");
            }
            StringBuilder result = new StringBuilder();
            while (at < text.length()) {
                char ch = text.charAt(at++);
                if (ch == '"') {
                    return result.toString();
                }
                if (ch == '\\') {
                    if (at == text.length()) {
                        break;
                    }
                    ch = switch (text.charAt(at++)) {
                        case '"' -> '"';
                        case '\\' -> '\\';
                        case 'n' -> '\n';
                        case 'r' -> '\r';
                        case 't' -> '\t';
                        default -> throw new IllegalArgumentException("Invalid string escape");
                    };
                }
                result.append(ch);
            }
            throw new IllegalArgumentException("Unterminated quoted string");
        }

        private boolean regexFlagI;

        /** True if the regex just read was followed directly by the {@code i} flag. */
        boolean regexIgnoreCase() {
            return regexFlagI;
        }

        String regex() {
            regexFlagI = false;
            space();
            if (at == text.length() || text.charAt(at++) != '/') {
                throw new IllegalArgumentException("Expected literal, word, regex, or otherwise");
            }
            StringBuilder result = new StringBuilder();
            while (at < text.length()) {
                char ch = text.charAt(at++);
                if (ch == '/') {
                    if (at < text.length() && text.charAt(at) == 'i'
                            && (at + 1 == text.length() || !Character.isJavaIdentifierPart(text.charAt(at + 1)))) {
                        regexFlagI = true;
                        at++;
                    }
                    return result.toString();
                }
                if (ch == '\\' && at < text.length()) {
                    char next = text.charAt(at++);
                    if (next != '/') {
                        result.append('\\');
                    }
                    result.append(next);
                } else {
                    result.append(ch);
                }
            }
            throw new IllegalArgumentException("Unterminated regex");
        }

        void end() {
            if (!atEnd()) {
                throw new IllegalArgumentException("Unexpected text: " + text.substring(at));
            }
        }
    }

    private RuleLexerParser() {}
}
