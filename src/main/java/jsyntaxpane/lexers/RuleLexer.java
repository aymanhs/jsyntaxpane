/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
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
    // Per-rule matchers, created lazily and re-pointed at a line only when a rule is tried on it.
    private final Matcher[] matchers;
    private final int[] matcherLine;
    private final int[] used;
    private final boolean[] bound;
    private int usedCount;
    private int lineSerial;
    // Identifier scanned at wordPos, shared by all `words` rules tried at that position.
    private int wordPos;
    private int wordEnd;
    private int wordHash;

    private RuleLexer(Definition definition) {
        this.definition = definition;
        this.matchers = new Matcher[definition.ruleCount];
        this.matcherLine = new int[definition.ruleCount];
        this.used = new int[definition.ruleCount];
        this.bound = new boolean[definition.ruleCount];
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

    private record Rule(int index, Pattern pattern, String literal, WordSet words, boolean word, boolean otherwise,
            TokenType type, boolean skip, short kind, byte flags, byte pair, Action action, String target,
            BitSet first, RunMatcher run,
            LookaheadGuard guard) {}
    /** Rules of one state, plus the candidates for each ASCII first character (in rule order). */
    private record Dispatch(Rule[] all, Rule[][] ascii) {}
    private record Frame(String state, int balance) {}
    private record State(List<Frame> stack) {}

    /** A validated, shareable lexer definition. */
    public static final class Definition {
        private final String initial;
        private final Map<String, Dispatch> states;
        private final Map<String, Short> kinds;
        private final int ruleCount;

        private Definition(String initial, Map<String, Dispatch> states, Map<String, Short> kinds, int ruleCount) {
            this.initial = initial;
            this.states = states;
            this.kinds = kinds;
            this.ruleCount = ruleCount;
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
            Map<String, Dispatch> compiled = new LinkedHashMap<>();
            Map<RuleBuilder, Rule> built = new IdentityHashMap<>();
            int index = 0;
            for (Map.Entry<String, List<RuleBuilder>> entry : states.entrySet()) {
                List<Rule> rules = new ArrayList<>();
                boolean seenOtherwise = false;
                for (RuleBuilder builder : expand(entry.getKey(), new ArrayList<>())) {
                    if (seenOtherwise) {
                        throw new IllegalArgumentException("Rule after otherwise in state " + entry.getKey());
                    }
                    seenOtherwise = builder.otherwise;
                    if ((builder.action == Action.PUSH || builder.action == Action.PUSH_BALANCED)
                            && !states.containsKey(builder.target)) {
                        throw new IllegalArgumentException("Unknown state: " + builder.target);
                    }
                    Rule rule = built.get(builder);
                    if (rule == null) {
                        rule = builder.build(index++);
                        built.put(builder, rule);
                    }
                    rules.add(rule);
                }
                compiled.put(entry.getKey(), dispatch(rules));
            }
            return new Definition(initial, Map.copyOf(compiled), Map.copyOf(kinds), index);
        }

        /** The rules of a state with each {@code include} replaced, in place, by the included state's rules. */
        private List<RuleBuilder> expand(String state, List<String> path) {
            if (path.contains(state)) {
                throw new IllegalArgumentException("Circular include: " + String.join(" -> ", path) + " -> " + state);
            }
            path.add(state);
            List<RuleBuilder> result = new ArrayList<>();
            for (RuleBuilder builder : states.get(state)) {
                if (builder.include == null) {
                    result.add(builder);
                } else if (!states.containsKey(builder.include)) {
                    throw new IllegalArgumentException("Unknown state: " + builder.include);
                } else {
                    result.addAll(expand(builder.include, path));
                }
            }
            path.remove(path.size() - 1);
            return result;
        }

        private static Dispatch dispatch(List<Rule> rules) {
            Rule[][] ascii = new Rule[128][];
            for (char c = 0; c < 128; c++) {
                List<Rule> candidates = new ArrayList<>();
                for (Rule rule : rules) {
                    if (rule.otherwise() || rule.first() == null || rule.first().get(c)) {
                        candidates.add(rule);
                    }
                }
                ascii[c] = candidates.toArray(Rule[]::new);
            }
            return new Dispatch(rules.toArray(Rule[]::new), ascii);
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

        /** Consumes matching text without emitting a token, leaving a gap like JFlex whitespace. */
        public RuleBuilder regexSkip(String regex) {
            return regex(regex, null).skip();
        }

        public RuleBuilder literalSkip(String literal) {
            return literal(literal, null).skip();
        }

        /** Matches a complete Java-identifier word, not a prefix of one. */
        public RuleBuilder word(String word, TokenType type) {
            if (word.isEmpty()) {
                throw new IllegalArgumentException("Empty word");
            }
            return literalRule(word, true, type);
        }

        /**
         * Matches any one of the given whole words, with a single identifier scan and hash
         * lookup instead of one regex alternation; boundaries are as for {@link #word}.
         */
        public RuleBuilder words(Collection<String> words, TokenType type) {
            if (words.isEmpty()) {
                throw new IllegalArgumentException("Empty word list");
            }
            for (String word : words) {
                if (word.isEmpty() || !Character.isJavaIdentifierStart(word.codePointAt(0))
                        || !word.codePoints().allMatch(Character::isJavaIdentifierPart)) {
                    throw new IllegalArgumentException("Invalid word: " + word);
                }
            }
            RuleBuilder rule = add(null, null, true, false, type);
            rule.words = new WordSet(new LinkedHashSet<>(words));
            return rule;
        }

        /**
         * Inserts, at this point, every rule of another state (which may itself include others),
         * so that states can share rules. Rules after the include are tried after the included ones.
         */
        public void include(String state) {
            RuleBuilder rule = add(null, null, false, false, null);
            rule.include = name(state);
        }

        /** Consumes one character without a token if no earlier rule matches. */
        public RuleBuilder otherwiseSkip() {
            return otherwise(null).skip();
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
        private WordSet words;
        private String include;
        private boolean skip;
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

        /** Marks the rule as emitting no token; used by the {@code skip} forms. */
        private RuleBuilder skip() { skip = true; return this; }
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

        private Rule build(int index) {
            if (action != Action.POP_RETRY && !skip) {
                Objects.requireNonNull(type, "token type");
            }
            if (pattern != null && pattern.matcher("").lookingAt()) {
                throw new IllegalArgumentException("Rule can match empty text: " + pattern);
            }
            return new Rule(index, pattern, literal, words, word, otherwise, type, skip, kind, flags, pair, action,
                    target, firstChars(), pattern == null ? null : RunMatcher.of(pattern.pattern()),
                    pattern == null ? null : LookaheadGuard.of(pattern.pattern()));
        }

        private BitSet firstChars() {
            if (otherwise) {
                return null;
            }
            if (words != null) {
                return words.firstChars();
            }
            if (literal != null) {
                BitSet set = new BitSet(128);
                set.set(literal.charAt(0));
                return set;
            }
            return FirstSet.of(pattern.pattern());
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
        CharSequence line = text.subSequence(start, end);
        lineSerial++;
        wordPos = -1;
        return lexLine(line, start, (State) state, out);
    }

    /** Releases the text held by matchers once a run ends. */
    @Override
    protected void lexEnded() {
        for (int i = 0; i < usedCount; i++) {
            matchers[used[i]].reset("");
            bound[used[i]] = false;
        }
        usedCount = 0;
    }

    private Matcher matcher(Rule rule, CharSequence line) {
        int index = rule.index();
        Matcher matcher = matchers[index];
        if (matcher == null) {
            matcher = rule.pattern().matcher(line);
            matcher.useAnchoringBounds(false).useTransparentBounds(true);
            matchers[index] = matcher;
        } else if (matcherLine[index] != lineSerial) {
            matcher.reset(line);
        } else {
            return matcher;
        }
        matcherLine[index] = lineSerial;
        if (!bound[index]) {
            bound[index] = true;
            used[usedCount++] = index;
        }
        return matcher;
    }

    private Object lexLine(CharSequence line, int start, State original, Consumer<Token> out) {
        // The stack is copied only when a rule changes it.
        List<Frame> stack = original.stack();
        boolean copied = false;
        int pos = 0;
        int length = line.length();
        int fallbackStart = -1;
        Rule fallbackRule = null;
        Dispatch dispatch = definition.states.get(stack.getLast().state());
        while (pos < length) {
            Rule matched = null;
            int matchLength = 0;
            char first = line.charAt(pos);
            for (Rule rule : first < 128 ? dispatch.ascii()[first] : dispatch.all()) {
                if (rule.otherwise()) {
                    matched = rule;
                    matchLength = rule.action() == Action.POP_RETRY ? 0 : 1;
                    break;
                }
                if (rule.literal() != null) {
                    int end = pos + rule.literal().length();
                    if (matchesLiteral(line, pos, rule.literal())
                            && (!rule.word() || wordBoundary(line, pos, end))) {
                        matched = rule;
                        matchLength = rule.literal().length();
                        break;
                    }
                    continue;
                }
                if (rule.words() != null) {
                    if (wordPos != pos) {
                        scanWord(line, pos);
                    }
                    if (wordEnd > pos && startsWord(line, pos)
                            && rule.words().contains(line, pos, wordEnd, wordHash)) {
                        matched = rule;
                        matchLength = wordEnd - pos;
                        break;
                    }
                    continue;
                }
                if (rule.run() != null) {
                    int runEnd = rule.run().match(line, pos);
                    if (runEnd > pos && (!rule.word() || wordBoundary(line, pos, runEnd))) {
                        matched = rule;
                        matchLength = runEnd - pos;
                        break;
                    }
                    continue;
                }
                if (rule.guard() != null && !rule.guard().mayMatch(line, pos)) {
                    continue;
                }
                Matcher matcher = matcher(rule, line);
                matcher.region(pos, length);
                if (matcher.lookingAt() && (!rule.word() || wordBoundary(line, pos, matcher.end()))) {
                    matchLength = matcher.end() - pos;
                    if (matchLength == 0) {
                        throw new IllegalArgumentException("Rule matched empty text in state "
                                + stack.getLast().state() + ": " + rule.pattern());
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
            if (matchLength > 0) {
                emit(out, matched, start + pos, matchLength);
                pos += matchLength;
            }
            if (matched.action() == Action.NONE) {
                continue;
            }
            if (!copied) {
                stack = new ArrayList<>(stack);
                copied = true;
            }
            Frame frame = stack.getLast();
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
            dispatch = definition.states.get(stack.getLast().state());
        }
        if (fallbackRule != null) {
            emit(out, fallbackRule, start + fallbackStart, pos - fallbackStart);
        }
        if (!copied) {
            return original;
        }
        State result = new State(List.copyOf(stack));
        return result.equals(original) ? original : result;
    }

    /** Scans the identifier at pos (wordEnd == pos if none) and hashes it like String.hashCode. */
    private void scanWord(CharSequence line, int pos) {
        int length = line.length();
        int i = pos;
        int hash = 0;
        while (i < length) {
            char ch = line.charAt(i);
            int cp = ch;
            int width = 1;
            if (Character.isHighSurrogate(ch) && i + 1 < length && Character.isLowSurrogate(line.charAt(i + 1))) {
                cp = Character.toCodePoint(ch, line.charAt(i + 1));
                width = 2;
            }
            if (i == pos ? !Character.isJavaIdentifierStart(cp) : !Character.isJavaIdentifierPart(cp)) {
                break;
            }
            hash = 31 * hash + ch;
            if (width == 2) {
                hash = 31 * hash + line.charAt(i + 1);
            }
            i += width;
        }
        wordPos = pos;
        wordEnd = i;
        wordHash = hash;
    }

    private static boolean startsWord(CharSequence text, int start) {
        return start == 0 || !Character.isJavaIdentifierPart(Character.codePointBefore(text, start));
    }

    private static void emit(Consumer<Token> out, Rule rule, int start, int length) {
        if (rule.skip()) {
            return;
        }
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
