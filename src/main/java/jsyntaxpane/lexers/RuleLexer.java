/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.text.Segment;
import jsyntaxpane.LineLexer;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;

/**
 * An incremental, line-oriented lexer defined by ordered regular-expression
 * rules and a stack of states. Definitions are immutable and may be shared
 * between documents; each call to {@link Definition#newLexer()} creates a lexer.
 */
public final class RuleLexer extends LineLexer {
    private final Definition definition;
    private final Map<Pattern, Matcher> matchers = new LinkedHashMap<>();

    private RuleLexer(Definition definition) {
        this.definition = definition;
    }

    /** Reads a definition in the rule-lexer resource format. */
    public static Definition read(Reader reader) throws IOException {
        return RuleLexerParser.read(reader);
    }

    /** Starts a Java definition with the named initial state. */
    public static Builder builder(String initialState) {
        return new Builder(initialState);
    }

    private enum Action { NONE, PUSH, PUSH_BALANCED, POP, POP_RETRY, BALANCE_OPEN, BALANCE_CLOSE }

    private record Rule(Pattern pattern, String literal, boolean word, boolean otherwise, TokenType type,
            short kind, byte flags, byte pair, Action action, String target) {}
    private record Frame(String state, int balance) {}
    private record State(List<Frame> stack) {}

    /** A validated, shareable lexer definition. */
    public static final class Definition {
        private final String initial;
        private final Map<String, Rule[]> states;
        private final Map<String, Short> kinds;

        private Definition(String initial, Map<String, Rule[]> states, Map<String, Short> kinds) {
            this.initial = initial;
            this.states = states;
            this.kinds = kinds;
        }

        public RuleLexer newLexer() {
            return new RuleLexer(this);
        }

        /** Returns the numeric subtype assigned to a name in this definition. */
        public short kind(String name) {
            Short kind = kinds.get(name);
            if (kind == null) {
                throw new IllegalArgumentException("Unknown kind: " + name);
            }
            return kind;
        }
    }

    /** Mutable definition builder; build before using it from a document. */
    public static final class Builder {
        private final String initial;
        private final Map<String, List<RuleBuilder>> states = new LinkedHashMap<>();
        private final Map<String, Short> kinds = new LinkedHashMap<>();

        private Builder(String initial) {
            this.initial = name(initial);
        }

        /** Defines a stable name for a nonzero subtype. */
        public Builder kind(String name, short value) {
            if (name == null || name.isEmpty() || value == 0 || kinds.containsKey(name)) {
                throw new IllegalArgumentException("Invalid or duplicate kind: " + name);
            }
            kinds.put(name, value);
            return this;
        }

        /** Adds a state; duplicate state declarations are rejected. */
        public StateBuilder state(String name) {
            name = name(name);
            if (states.containsKey(name)) {
                throw new IllegalArgumentException("Duplicate state: " + name);
            }
            List<RuleBuilder> rules = new ArrayList<>();
            states.put(name, rules);
            return new StateBuilder(rules);
        }

        public Definition build() {
            if (!states.containsKey(initial)) {
                throw new IllegalArgumentException("Unknown initial state: " + initial);
            }
            Map<String, Rule[]> compiled = new LinkedHashMap<>();
            for (Map.Entry<String, List<RuleBuilder>> entry : states.entrySet()) {
                List<Rule> rules = new ArrayList<>();
                boolean seenOtherwise = false;
                for (RuleBuilder builder : entry.getValue()) {
                    if (seenOtherwise) {
                        throw new IllegalArgumentException("Rule after otherwise in state " + entry.getKey());
                    }
                    seenOtherwise = builder.otherwise;
                    if ((builder.action == Action.PUSH || builder.action == Action.PUSH_BALANCED)
                            && !states.containsKey(builder.target)) {
                        throw new IllegalArgumentException("Unknown state: " + builder.target);
                    }
                    rules.add(builder.build());
                }
                compiled.put(entry.getKey(), rules.toArray(Rule[]::new));
            }
            return new Definition(initial, Map.copyOf(compiled), Map.copyOf(kinds));
        }
    }

    /** Adds ordered rules to one state. */
    public static final class StateBuilder {
        private final List<RuleBuilder> rules;

        private StateBuilder(List<RuleBuilder> rules) {
            this.rules = rules;
        }

        public RuleBuilder regex(String regex, TokenType type) {
            return add(Pattern.compile(regex), null, false, false, type);
        }

        public RuleBuilder literal(String literal, TokenType type) {
            if (literal.isEmpty()) {
                throw new IllegalArgumentException("Empty literal");
            }
            return literalRule(literal, false, type);
        }

        /** Matches a complete Java-identifier word, not a prefix of one. */
        public RuleBuilder word(String word, TokenType type) {
            if (word.isEmpty()) {
                throw new IllegalArgumentException("Empty word");
            }
            return literalRule(word, true, type);
        }

        /** Consumes one character if no earlier rule matches. */
        public RuleBuilder otherwise(TokenType type) {
            return add(null, null, false, true, type);
        }

        /** Pops a state without consuming input, then retries in the previous state. */
        public void popRetry() {
            RuleBuilder rule = add(null, null, false, true, null);
            rule.action = Action.POP_RETRY;
        }

        private RuleBuilder literalRule(String literal, boolean word, TokenType type) {
            // Regex matching treats surrogate pairs as code points; keep that behavior for non-ASCII.
            if (literal.chars().allMatch(ch -> ch < 128)) {
                return add(null, literal, word, false, type);
            }
            return add(Pattern.compile(Pattern.quote(literal)), null, word, false, type);
        }

        private RuleBuilder add(Pattern pattern, String literal, boolean word, boolean otherwise, TokenType type) {
            RuleBuilder rule = new RuleBuilder(pattern, literal, word, otherwise, type);
            rules.add(rule);
            return rule;
        }
    }

    /** Configures the subtype, symbol hints, and optional transition of a rule. */
    public static final class RuleBuilder {
        private final Pattern pattern;
        private final String literal;
        private final boolean word;
        private final boolean otherwise;
        private final TokenType type;
        private short kind;
        private byte flags;
        private byte pair;
        private Action action = Action.NONE;
        private String target;

        private RuleBuilder(Pattern pattern, String literal, boolean word, boolean otherwise, TokenType type) {
            this.pattern = pattern;
            this.literal = literal;
            this.word = word;
            this.otherwise = otherwise;
            this.type = type;
        }

        public RuleBuilder kind(short value) { kind = value; return this; }
        public RuleBuilder symbolFlags(byte value) { flags = value; return this; }
        public RuleBuilder pair(byte value) { pair = value; return this; }
        public RuleBuilder push(String state) { return transition(Action.PUSH, name(state)); }
        /** Pushes a state with brace balancing enabled. */
        public RuleBuilder pushBalanced(String state) { return transition(Action.PUSH_BALANCED, name(state)); }
        public RuleBuilder pop() { return transition(Action.POP, null); }
        /** Increases brace depth when in a balanced state. */
        public RuleBuilder balanceOpen() { return transition(Action.BALANCE_OPEN, null); }
        /** Decreases brace depth, or pops a balanced state at depth zero. */
        public RuleBuilder balanceClose() { return transition(Action.BALANCE_CLOSE, null); }

        private RuleBuilder transition(Action next, String state) {
            if (action != Action.NONE) {
                throw new IllegalStateException("A rule can have only one transition");
            }
            action = next;
            target = state;
            return this;
        }

        private Rule build() {
            if (action != Action.POP_RETRY) {
                Objects.requireNonNull(type, "token type");
            }
            if (pattern != null && pattern.matcher("").lookingAt()) {
                throw new IllegalArgumentException("Rule can match empty text: " + pattern);
            }
            return new Rule(pattern, literal, word, otherwise, type, kind, flags, pair, action, target);
        }
    }

    private static String name(String value) {
        if (value == null || !value.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("Invalid state name: " + value);
        }
        return value;
    }

    @Override
    public Object initialState() {
        return new State(List.of(new Frame(definition.initial, -1)));
    }

    @Override
    protected Object lexLine(CharSequence text, int start, int end, Object state, Consumer<Token> out) {
        State original = (State) state;
        List<Frame> stack = new ArrayList<>(original.stack());
        CharSequence line = text.subSequence(start, end);
        for (Matcher matcher : matchers.values()) {
            matcher.reset(line);
        }
        try {
            return lexLine(line, start, original, stack, out);
        } finally {
            for (Matcher matcher : matchers.values()) {
                matcher.reset("");
            }
        }
    }

    private Object lexLine(CharSequence line, int start, State original, List<Frame> stack, Consumer<Token> out) {
        int pos = 0;
        int fallbackStart = -1;
        Rule fallbackRule = null;
        Rule[] rules = definition.states.get(stack.getLast().state());
        while (pos < line.length()) {
            Frame frame = stack.getLast();
            Rule matched = null;
            int length = 0;
            for (Rule rule : rules) {
                if (rule.otherwise()) {
                    matched = rule;
                    length = rule.action() == Action.POP_RETRY ? 0 : 1;
                    break;
                }
                if (rule.literal() != null) {
                    int end = pos + rule.literal().length();
                    if (matchesLiteral(line, pos, rule.literal())
                            && (!rule.word() || wordBoundary(line, pos, end))) {
                        matched = rule;
                        length = rule.literal().length();
                        break;
                    }
                    continue;
                }
                Matcher matcher = matchers.get(rule.pattern());
                if (matcher == null) {
                    matcher = rule.pattern().matcher(line);
                    matchers.put(rule.pattern(), matcher);
                }
                matcher.region(pos, line.length()).useAnchoringBounds(false).useTransparentBounds(true);
                if (matcher.lookingAt() && (!rule.word() || wordBoundary(line, pos, matcher.end()))) {
                    length = matcher.end() - pos;
                    if (length == 0) {
                        throw new IllegalArgumentException("Rule matched empty text in state " + frame.state()
                                + ": " + rule.pattern());
                    }
                    matched = rule;
                    break;
                }
            }
            if (matched != null && matched.otherwise() && matched.action() == Action.NONE) {
                if (fallbackRule != matched) {
                    if (fallbackRule != null) {
                        emit(out, fallbackRule, start + fallbackStart, pos - fallbackStart);
                    }
                    fallbackStart = pos;
                    fallbackRule = matched;
                }
                pos++;
                continue;
            }
            if (fallbackRule != null) {
                emit(out, fallbackRule, start + fallbackStart, pos - fallbackStart);
                fallbackRule = null;
            }
            if (matched == null) {
                pos++;
                continue;
            }
            if (length > 0) {
                emit(out, matched, start + pos, length);
                pos += length;
            }
            switch (matched.action()) {
                case PUSH -> stack.add(new Frame(matched.target(), -1));
                case PUSH_BALANCED -> stack.add(new Frame(matched.target(), 0));
                case POP, POP_RETRY -> pop(stack);
                case BALANCE_OPEN -> {
                    if (frame.balance() >= 0) {
                        stack.set(stack.size() - 1, new Frame(frame.state(), frame.balance() + 1));
                    }
                }
                case BALANCE_CLOSE -> {
                    if (frame.balance() == 0) {
                        pop(stack);
                    } else if (frame.balance() > 0) {
                        stack.set(stack.size() - 1, new Frame(frame.state(), frame.balance() - 1));
                    }
                }
                case NONE -> { }
            }
            if (matched.action() != Action.NONE) {
                rules = definition.states.get(stack.getLast().state());
            }
        }
        if (fallbackRule != null) {
            emit(out, fallbackRule, start + fallbackStart, pos - fallbackStart);
        }
        State result = new State(List.copyOf(stack));
        return result.equals(original) ? original : result;
    }

    private static void emit(Consumer<Token> out, Rule rule, int start, int length) {
        out.accept(new Token(rule.type(), start, length, rule.pair(), rule.kind(), rule.flags()));
    }

    private static boolean matchesLiteral(CharSequence text, int start, String literal) {
        if (literal.length() > text.length() - start) {
            return false;
        }
        for (int i = 0; i < literal.length(); i++) {
            if (text.charAt(start + i) != literal.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static void pop(List<Frame> stack) {
        if (stack.size() == 1) {
            throw new IllegalStateException("Cannot pop the initial lexer state");
        }
        stack.removeLast();
    }

    private static boolean wordBoundary(CharSequence text, int start, int end) {
        return (start == 0 || !Character.isJavaIdentifierPart(Character.codePointBefore(text, start)))
                && (end == text.length() || !Character.isJavaIdentifierPart(Character.codePointAt(text, end)));
    }
}
