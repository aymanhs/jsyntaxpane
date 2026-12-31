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
import java.util.regex.Pattern;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;
import jsyntaxpane.outline.OutlineKind;
import jsyntaxpane.outline.OutlineSpec;

/** Parser for the resource form of {@link RuleLexer}. */
final class RuleLexerParser {
    private record Line(int number, String text, int indent) {}
    private record PatternDefinition(Line source, String regex, boolean ignoreCase) {}
    /** A parsed file: its lines after the header, kinds, initial state and imports (alias to grammar name). */
    private record Grammar(String initial, Line initialSource, Map<String, Short> kinds, List<Line> lines, Map<String, String> imports,
            Map<String, PatternDefinition> patterns, String identChars, Header header) {}

    static RuleLexer.Definition read(Reader reader, RuleLexer.Imports imports) throws IOException {
        Grammar main = parse(reader);
        boolean library = main.initial() == null;
        RuleLexer.Builder builder = RuleLexer.builder(library ? "PATTERN_LIBRARY" : main.initial());
        if (main.initialSource() != null) {
            builder.initialSource(main.initialSource().number(), main.initialSource().text());
        }
        if (library) {
            builder.state("PATTERN_LIBRARY");
            builder.patternLibrary();
        }
        builder.identChars(main.identChars());
        builder.header(main.header());
        List<OutlineSpec.Rule> outlineRules = new ArrayList<>();
        emit(main, "", builder, imports, new ArrayList<>(), outlineRules);
        if (!outlineRules.isEmpty() || main.header().outline() != null) {
            builder.header(withOutlineRules(main.header(), outlineRules));
        }
        return builder.build();
    }

    // the caller owns and closes the reader; the BufferedReader is only a view of it
    @SuppressWarnings("resource")
    private static Grammar parse(Reader reader) throws IOException {
        BufferedReader input = reader instanceof BufferedReader buffered ? buffered : new BufferedReader(reader);
        List<Line> lines = new ArrayList<>();
        Map<String, Short> kinds = new LinkedHashMap<>();
        Map<String, String> imports = new LinkedHashMap<>();
        Map<String, PatternDefinition> patterns = new LinkedHashMap<>();
        String identChars = "";
        HeaderBuilder header = new HeaderBuilder();
        String initial = null;
        Line initialSource = null;
        String firstState = null;
        Line patternsHeader = null;
        boolean inPatterns = false;
        String line;
        int number = 0;
        while ((line = input.readLine()) != null) {
            number++;
            String text = line.trim();
            if (header.inMultilineAbbreviation()) {
                try {
                    header.multilineLine(line);
                } catch (IllegalArgumentException ex) {
                    throw error(new Line(number, text, 0), ex);
                }
                continue;
            }
            if (text.isEmpty() || text.startsWith("#")) {
                continue;
            }
            int indent = 0;
            while (Character.isWhitespace(line.charAt(indent))) {
                indent++;
            }
            Line source = new Line(number, text, indent);
            if (inPatterns && indent <= patternsHeader.indent() && patterns.isEmpty()) {
                throw error(patternsHeader, new IllegalArgumentException("A patterns section needs at least one pattern"));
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
                if (inPatterns && indent > patternsHeader.indent()) {
                    String name = c.identifier();
                    String regex = c.regex();
                    boolean ignoreCase = c.regexIgnoreCase();
                    c.end();
                    if (patterns.putIfAbsent(name, new PatternDefinition(source, regex, ignoreCase)) != null) {
                        throw new IllegalArgumentException("Duplicate pattern: " + name);
                    }
                    continue;
                }
                inPatterns = false;
                if (c.take("initial")) {
                    if (initial != null) {
                        throw new IllegalArgumentException("Duplicate initial state");
                    }
                    initial = c.identifier();
                    c.end();
                    initialSource = source;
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
                } else if (indent == 0 && c.take("patterns")) {
                    if (firstState != null || patternsHeader != null) {
                        throw new IllegalArgumentException("Duplicate patterns section or patterns after a state");
                    }
                    c.require(":");
                    c.end();
                    patternsHeader = source;
                    inPatterns = true;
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
        if (inPatterns && patterns.isEmpty()) {
            throw error(patternsHeader, new IllegalArgumentException("A patterns section needs at least one pattern"));
        }
        if (initial == null) {
            initial = firstState;
        }
        if (initial == null && patterns.isEmpty()) {
            throw new IllegalArgumentException("Lexer definition has no initial state");
        }
        Header parsedHeader = header.build();
        if (initial == null && !parsedHeader.types().isEmpty()) {
            throw new IllegalArgumentException("A pattern library cannot declare a content type without a state");
        }
        return new Grammar(initial, initialSource, kinds, lines, imports, patterns, identChars, parsedHeader);
    }

    /**
     * Adds a grammar's states to the builder, naming them {@code prefix + name}. Imported grammars are
     * added first under {@code prefix + alias + "."}, and may be referred to as {@code alias.STATE}
     * (or just {@code alias} for their initial state).
     */
    private static Map<String, String> emit(Grammar grammar, String prefix, RuleLexer.Builder builder, RuleLexer.Imports imports,
            List<String> loading, List<OutlineSpec.Rule> outlineRules) throws IOException {
        Map<String, String> aliasInitial = new LinkedHashMap<>();
        Map<String, String> importedPatterns = new LinkedHashMap<>();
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
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Import " + name + ": " + ex.getMessage(), ex);
            }
            builder.identChars(imported.identChars());
            String importedPrefix = prefix + entry.getKey() + ".";
            loading.add(name);
            Map<String, String> exports;
            try {
                exports = emit(imported, importedPrefix, builder, imports, loading, outlineRules);
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Import " + name + ": " + ex.getMessage(), ex);
            }
            loading.remove(loading.size() - 1);
            aliasInitial.put(entry.getKey(), imported.initial() == null ? null : importedPrefix + imported.initial());
            exports.forEach((pattern, value) -> importedPatterns.put(entry.getKey() + "." + pattern, value));
        }
        Map<String, Short> kinds = grammar.kinds();
        kinds.forEach((name, value) -> builder.kind(prefix + name, value));
        IdChars ids = new IdChars(grammar.identChars());
        PatternExpander patterns = new PatternExpander(grammar.patterns(), importedPatterns, ids);
        patterns.validate();
        RuleLexer.StateBuilder state = null;
        TokenType pairType = null;
        int pairIndent = -1;
        Line pairHeader = null;
        boolean pairEntries = false;
        Line exitHeader = null;
        boolean inExits = false;
        boolean exitEntries = false;
        boolean exitDeclared = false;
        boolean stateHasRules = false;
        Line retryExit = null;
        for (Line source : grammar.lines()) {
            if (pairType != null && source.indent() <= pairIndent && !pairEntries) {
                throw error(pairHeader, new IllegalArgumentException("A pairs section needs at least one pair"));
            }
            if (inExits && source.indent() <= exitHeader.indent()) {
                if (!exitEntries) {
                    throw error(exitHeader, new IllegalArgumentException("An exits section needs at least one exit"));
                }
                inExits = false;
            }
            try {
                Cursor c = new Cursor(source.text());
                if (pairType != null && source.indent() > pairIndent) {
                    String open = c.quoted();
                    String close = c.quoted();
                    c.end();
                    state.pair(open, close, pairType);
                    state.sourceLast(2, prefix, source.number(), source.text());
                    pairEntries = true;
                    continue;
                }
                pairType = null;
                if (c.take("state")) {
                    if (inExits) {
                        throw new IllegalArgumentException("A state cannot be declared inside an exits section");
                    }
                    if (retryExit != null) {
                        state.popRetry();
                        state.sourceLast(1, prefix, retryExit.number(), retryExit.text());
                        retryExit = null;
                    }
                    state = builder.state(prefix + c.identifier());
                    c.require(":");
                    c.end();
                    stateHasRules = false;
                    exitDeclared = false;
                    continue;
                }
                if (state == null) {
                    throw new IllegalArgumentException("Rule before first state");
                }
                boolean exitRule = inExits;
                if (!exitRule && c.take("exits")) {
                    if (exitDeclared || stateHasRules) {
                        throw new IllegalArgumentException("An exits section must be first and occur only once in a state");
                    }
                    c.require(":");
                    c.end();
                    exitHeader = source;
                    inExits = true;
                    exitEntries = false;
                    exitDeclared = true;
                    continue;
                }
                if (exitRule) {
                    exitEntries = true;
                    if (c.take("unmatched")) {
                        if (retryExit != null) {
                            throw new IllegalArgumentException("Duplicate unmatched exit");
                        }
                        c.require("->");
                        c.require("retry");
                        c.end();
                        retryExit = source;
                        continue;
                    }
                } else {
                    stateHasRules = true;
                    if (retryExit != null && c.ahead("otherwise")) {
                        throw new IllegalArgumentException("An unmatched exit cannot follow an otherwise rule");
                    }
                }
                if (c.take("pairs")) {
                    if (exitRule) {
                        throw new IllegalArgumentException("A pairs section is not an exit rule");
                    }
                    pairType = tokenType(c.identifier());
                    c.require(":");
                    c.end();
                    pairIndent = source.indent();
                    pairHeader = source;
                    pairEntries = false;
                    continue;
                }
                boolean eol = c.take("eol");
                if (!eol && c.take("include")) {
                    if (exitRule) {
                        throw new IllegalArgumentException("An include is not an exit rule");
                    }
                    state.include(qualify(c.qualified(), prefix, aliasInitial));
                    state.sourceLast(1, prefix, source.number(), source.text());
                    c.end();
                    continue;
                }
                String form;
                String expression = null;
                boolean ignoreCase = false;
                if (eol) {
                    form = "eol";
                } else if (c.take("otherwise")) {
                    if (exitRule) {
                        throw new IllegalArgumentException("Use unmatched -> retry for an unmatched exit");
                    }
                    form = "otherwise";
                } else if (c.take("words")) {
                    form = "words";
                    ignoreCase = c.take("ignorecase");
                    expression = c.quoted();
                } else if (c.take("word")) {
                    form = "word";
                    expression = c.quoted();
                } else if (c.take("symbols")) {
                    form = "regex";
                    expression = FollowedBy.symbolAlternation(c.quoted());
                } else if (c.take("name")) {
                    form = "regex";
                    expression = patterns.expand("{{name}}");
                } else if (c.peek('"')) {
                    form = "literal";
                    expression = c.quoted();
                } else {
                    form = "regex";
                    expression = patterns.expand(c.regex());
                    ignoreCase = c.regexIgnoreCase();
                }
                String rawForm = form;
                String rawExpression = expression;
                List<List<FollowedBy.Atom>> followedAlternatives = null;
                if (c.take("to")) {
                    c.require("eol");
                    if (!form.equals("literal")) {
                        throw new IllegalArgumentException("to eol follows a quoted literal");
                    }
                    expression = FollowedBy.escape(expression) + ".*";
                    form = "regex";
                }
                boolean not = c.take("not");
                if (not || c.take("followed")) {
                    if (not) {
                        c.require("followed");
                    }
                    c.require("by");
                    if (eol || form.equals("otherwise")) {
                        throw new IllegalArgumentException("followed by needs a literal, word, words, name or regex");
                    }
                    if (not) {
                        expression = followedBy(form, expression, ignoreCase, true, c, patterns, ids, null);
                    } else {
                        followedAlternatives = new ArrayList<>();
                        expression = followedBy(form, expression, ignoreCase, false, c, patterns, ids, followedAlternatives);
                    }
                    if (form.startsWith("word")) {
                        ignoreCase = false;
                    }
                    form = "regex";
                }
                if (!exitRule || !eol) {
                    c.require("->");
                }
                if (form.equals("otherwise") && c.take("pop")) {
                    c.require(",");
                    c.require("retry");
                    c.end();
                    state.popRetry();
                    state.sourceLast(1, prefix, source.number(), source.text());
                    continue;
                }
                boolean skip = !eol && c.take("skip");
                if (skip && form.startsWith("word")) {
                    throw new IllegalArgumentException("skip is not supported for word rules");
                }
                TokenType type = skip || eol ? null : tokenType(c.identifier());
                RuleLexer.RuleBuilder rule = switch (form) {
                    case "eol" -> state.eol();
                    case "otherwise" -> skip ? state.otherwiseSkip() : state.otherwise(type);
                    case "words" -> state.words(List.of(expression.trim().split("\\s+")), type, ignoreCase);
                    case "word" -> state.word(expression, type);
                    case "literal" -> skip ? state.literalSkip(expression) : state.literal(expression, type);
                    default -> skip ? state.regexSkip(expression, ignoreCase) : state.regex(expression, type, ignoreCase);
                };
                state.sourceLast(1, prefix, source.number(), source.text());
                OutlineKind outlineKind = null;
                boolean first = eol && !exitRule; // ordinary eol rules start with their transition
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
                        case "enter", "switch" -> {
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
                                    types.add(tokenType(c.identifier()));
                                }
                            } while (!c.atEnd() && !c.peek(','));
                            if (unless) {
                                rule.unlessAfter(types, kindIds);
                            } else {
                                rule.after(types, kindIds);
                            }
                        }
                        case "outline" -> outlineKind = OutlineKind.parse(c.hyphenated());
                        case "pop" -> rule.pop();
                        case "balanceOpen" -> rule.balanceOpen();
                        case "balanceClose" -> rule.balanceClose();
                        default -> throw new IllegalArgumentException("Unknown rule action: " + action);
                    }
                }
                c.end();
                if (outlineKind != null) {
                    outlineRules.add(outlineRule(outlineKind, rawForm, rawExpression, followedAlternatives, ids));
                }
                if (exitRule) {
                    rule.pop();
                }
            } catch (IllegalArgumentException | IllegalStateException ex) {
                throw error(source, ex);
            }
        }
        if (pairType != null && !pairEntries) {
            throw error(pairHeader, new IllegalArgumentException("A pairs section needs at least one pair"));
        }
        if (inExits && !exitEntries) {
            throw error(exitHeader, new IllegalArgumentException("An exits section needs at least one exit"));
        }
        if (retryExit != null) {
            state.popRetry();
            state.sourceLast(1, prefix, retryExit.number(), retryExit.text());
        }
        return patterns.exports();
    }

    /**
     * The outline rule of an {@code outline KIND} action: the rule's word(s) are the keywords and its
     * {@code followed by name ...} says what must follow the name (no {@code followed by}: any name).
     */
    private static OutlineSpec.Rule outlineRule(OutlineKind kind, String form, String expression,
            List<List<FollowedBy.Atom>> alternatives, IdChars ids) {
        List<String> words = switch (form) {
            case "word", "literal" -> List.of(expression);
            case "words" -> List.of(expression.trim().split("\\s+"));
            default -> throw new IllegalArgumentException("outline needs a word, words or quoted literal");
        };
        java.util.regex.Pattern when = null;
        if (alternatives != null) {
            List<String> rests = new ArrayList<>();
            boolean optional = false;
            for (List<FollowedBy.Atom> alternative : alternatives) {
                if (!alternative.get(0).name()) {
                    throw new IllegalArgumentException("outline needs 'followed by name ...': the entry's name comes first");
                }
                List<FollowedBy.Atom> rest = alternative.subList(1, alternative.size());
                if (rest.isEmpty()) {
                    optional = true;
                } else {
                    rests.add(FollowedBy.sequence(rest));
                }
            }
            String after = rests.isEmpty() ? "" : "[ \\t]*(?:" + String.join("|", rests) + ")" + (optional ? "?" : "");
            when = java.util.regex.Pattern.compile("[ \\t]+" + FollowedBy.outlineName(ids) + after,
                    java.util.regex.Pattern.MULTILINE);
        }
        return new OutlineSpec.Rule(kind, words, null, null, when, List.of(), 0, 0);
    }

    /** The header's outline with the rules of the {@code outline} actions added. */
    private static Header withOutlineRules(Header header, List<OutlineSpec.Rule> derived) {
        OutlineSpec spec = header.outline();
        if (spec == null) {
            throw new IllegalArgumentException("The outline actions need an 'outline braces:' (or indent, levels, flat) block");
        }
        List<OutlineSpec.Rule> rules = new ArrayList<>(spec.rules());
        rules.addAll(derived);
        if (rules.isEmpty() && spec.member() == null) {
            throw new IllegalArgumentException("The outline has no rules");
        }
        return header.withOutline(new OutlineSpec(spec.strategy(), spec.ignoreCase(), rules, spec.member(),
                spec.skipLines(), spec.ignoreNames(), spec.ignoreStatements(), spec.locals()));
    }

    /** Compiles {@code <match> followed by <what>} to one regex: the match, then a lookahead for what follows. */
    private static String followedBy(String form, String match, boolean ignoreCase, boolean not, Cursor c,
            PatternExpander patterns, IdChars ids, List<List<FollowedBy.Atom>> collect) {
        String part = ids.partClass();
        String head = switch (form) {
            case "literal" -> FollowedBy.escape(match)
                    + (ids.part(match.codePointBefore(match.length())) ? "(?!" + part + ")" : "");
            case "regex" -> match;
            case "word" -> {
                FollowedBy.checkWords(List.of(match), ids);
                yield "(?<!" + part + ")" + FollowedBy.escape(match) + "(?!" + part + ")";
            }
            default -> "(?<!" + part + ")" + FollowedBy.wordAlternation(match, ids, ignoreCase) + "(?!" + part + ")";
        };
        List<List<FollowedBy.Atom>> alternatives = FollowedBy.alternatives(c, ids, patterns::expand, true);
        if (collect != null) {
            collect.addAll(alternatives);
        }
        return FollowedBy.lookahead(head, FollowedBy.join(alternatives), not);
    }

    private static String qualify(String reference, String prefix, Map<String, String> aliasInitial) {
        if (reference.indexOf('.') >= 0) {
            String alias = reference.substring(0, reference.indexOf('.'));
            if (!aliasInitial.containsKey(alias)) {
                throw new IllegalArgumentException("Unknown import alias: " + alias);
            }
            return prefix + reference;
        }
        if (aliasInitial.containsKey(reference)) {
            String initial = aliasInitial.get(reference);
            if (initial == null) {
                throw new IllegalArgumentException("Import has no states: " + reference);
            }
            return initial;
        }
        return prefix + reference;
    }

    private static final class PatternExpander {
        private static final Pattern STATE_ARGUMENT = Pattern.compile("\\$\\{[1-9]}");
        private final Map<String, PatternDefinition> definitions;
        private final Map<String, String> imported;
        private final Map<String, String> resolved = new LinkedHashMap<>();

        private final IdChars ids;

        PatternExpander(Map<String, PatternDefinition> definitions, Map<String, String> imported, IdChars ids) {
            this.definitions = definitions;
            this.imported = imported;
            this.ids = ids;
        }

        void validate() {
            for (Map.Entry<String, PatternDefinition> entry : definitions.entrySet()) {
                try {
                    resolve(entry.getKey(), new ArrayList<>());
                } catch (IllegalArgumentException ex) {
                    throw error(entry.getValue().source(), ex);
                }
            }
        }

        Map<String, String> exports() {
            resolve("name", new ArrayList<>());
            resolve("ws", new ArrayList<>());
            return Map.copyOf(resolved);
        }

        String expand(String regex) {
            return expand(regex, new ArrayList<>(), false);
        }

        private String resolve(String name, List<String> path) {
            String value = resolved.get(name);
            if (value != null) {
                return value;
            }
            if (name.indexOf('.') >= 0) {
                value = imported.get(name);
                if (value == null) {
                    throw new IllegalArgumentException("Unknown pattern: " + name);
                }
                return value;
            }
            PatternDefinition definition = definitions.get(name);
            if (definition == null && name.equals("ws")) {
                // predefined: blanks within a line
                value = "(?:[ \\t\\f]+)";
                resolved.put(name, value);
                return value;
            }
            if (definition == null && name.equals("name")) {
                // predefined: an identifier, as the grammar's identchars define it
                value = "(?:" + ids.startClass() + ids.partClass() + "*)";
                resolved.put(name, value);
                return value;
            }
            if (definition == null) {
                throw new IllegalArgumentException("Unknown pattern: " + name);
            }
            if (path.contains(name)) {
                throw new IllegalArgumentException("Circular pattern: " + String.join(" -> ", path) + " -> " + name);
            }
            if (STATE_ARGUMENT.matcher(definition.regex()).find()) {
                throw new IllegalArgumentException("State arguments cannot appear in a pattern: " + name);
            }
            path.add(name);
            String body = expand(definition.regex(), path, true);
            path.remove(path.size() - 1);
            if (Pattern.compile(body).matcher("").groupCount() != 0) {
                throw new IllegalArgumentException("Pattern cannot contain capturing groups: " + name);
            }
            value = (definition.ignoreCase() ? "(?iu:" : "(?:") + body + ")";
            resolved.put(name, value);
            return value;
        }

        private String expand(String regex, List<String> path, boolean fragment) {
            StringBuilder result = new StringBuilder();
            List<Integer> classes = new ArrayList<>();
            boolean quoted = false;
            for (int i = 0; i < regex.length(); i++) {
                char ch = regex.charAt(i);
                if (ch == '\\' && i + 1 < regex.length()) {
                    char next = regex.charAt(++i);
                    if (!quoted && classes.isEmpty() && fragment
                            && (next >= '1' && next <= '9' || next == 'k')) {
                        throw new IllegalArgumentException("Pattern cannot contain backreferences");
                    }
                    if (!quoted && next == 'Q') {
                        quoted = true;
                    } else if (quoted && next == 'E') {
                        quoted = false;
                    }
                    result.append(ch).append(next);
                } else if (!quoted && ch == '[') {
                    classes.add(i);
                    result.append(ch);
                } else if (!quoted && ch == ']' && !classes.isEmpty()) {
                    int start = classes.getLast();
                    if (i != start + 1 && !(i == start + 2 && regex.charAt(start + 1) == '^')) {
                        classes.removeLast();
                    }
                    result.append(ch);
                } else if (!quoted && classes.isEmpty() && regex.startsWith("{{", i)) {
                    int end = regex.indexOf("}}", i + 2);
                    if (end < 0) {
                        throw new IllegalArgumentException("Unterminated pattern reference");
                    }
                    String name = regex.substring(i + 2, end);
                    if (!patternName(name)) {
                        throw new IllegalArgumentException("Invalid pattern reference: " + name);
                    }
                    String replacement = resolve(name, path);
                    String body = replacement.startsWith("(?:")
                            ? replacement.substring(3, replacement.length() - 1) : null;
                    int next = end + 2;
                    boolean quantified = next < regex.length() && "*+?{".indexOf(regex.charAt(next)) >= 0;
                    if (body != null && RunMatcher.of(body) != null
                            && (!quantified || RunMatcher.atomEnd(body, 0) == body.length())) {
                        result.append(body);
                    } else {
                        result.append(replacement);
                    }
                    i = end + 1;
                } else {
                    result.append(ch);
                }
            }
            return result.toString();
        }

        private static boolean patternName(String name) {
            for (String part : name.split("\\.", -1)) {
                if (part.isEmpty() || !Character.isJavaIdentifierStart(part.charAt(0))) {
                    return false;
                }
                for (int i = 1; i < part.length(); i++) {
                    if (!Character.isJavaIdentifierPart(part.charAt(i))) {
                        return false;
                    }
                }
            }
            return true;
        }
    }

    private static TokenType tokenType(String name) {
        try {
            return TokenType.valueOf(name);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unknown token type: " + name, ex);
        }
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
