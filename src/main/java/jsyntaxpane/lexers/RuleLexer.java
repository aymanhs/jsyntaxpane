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
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Set;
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
import jsyntaxpane.IncrementalLexer;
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
    private final Slot[] slots;
    private Slot[] used = new Slot[16];
    private int usedCount;
    private int lineSerial;
    // Rules using ${n} are compiled per distinct captured arguments.
    private final Map<BoundKey, Bound> bounds = new HashMap<>();
    // Identifier scanned at wordPos, shared by all `words` rules tried at that position.
    private int wordPos;
    private int wordEnd;
    private int wordHash;
    private int wordHashFolded;
    // The last significant token of the current line's run, for `after` conditions.
    private TokenType prevType;
    private short prevKind;
    // The last token emitted on the current line, for `eol` conditions.
    private TokenType lineType;
    private short lineKind;
    private List<TraceStep> trace;
    private boolean traceTruncated;
    private boolean traceRange;
    private int traceFrom;
    private int traceTo;
    private int traceDocumentLength;
    private static final int TRACE_LIMIT = 50000;

    private RuleLexer(Definition definition) {
        this.definition = definition;
        this.slots = new Slot[definition.ruleCount];
    }

    /** The immutable grammar used by this lexer. */
    public Definition definition() {
        return definition;
    }

    /** A matcher and when it was last pointed at a line. */
    private static final class Slot {
        Matcher matcher;
        int line;
        boolean listed;
    }

    /** Supplies the text of a grammar named in an {@code import}, or null if there is none. */
    @FunctionalInterface
    public interface Imports {
        Reader open(String name) throws IOException;
    }

    /**
     * Reads a definition in the rule-lexer resource format. Imports are resolved to the
     * {@code jsyntaxpane/<name>.syntax} resources of this library.
     */
    public static Definition read(Reader reader) throws IOException {
        return read(reader, RuleLexer::bundledReader);
    }

    /** Reads a definition, resolving {@code import "name" as alias} through {@code imports}. */
    public static Definition read(Reader reader, Imports imports) throws IOException {
        return RuleLexerParser.read(reader, Objects.requireNonNull(imports, "imports"));
    }

    private static final Map<String, Definition> BUNDLED = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Returns the definition of the bundled grammar {@code jsyntaxpane/<name>.syntax}, reading it
     * the first time it is asked for. The definition is shared; call {@link Definition#newLexer()}
     * for each document.
     *
     * @throws IllegalArgumentException if there is no such grammar or it is invalid
     */
    public static Definition bundled(String name) {
        Definition definition = BUNDLED.get(name);
        if (definition == null) {
            try (Reader reader = bundledReader(name)) {
                if (reader == null) {
                    throw new IllegalArgumentException("No bundled grammar jsyntaxpane/" + name + ".syntax");
                }
                definition = read(reader);
            } catch (IOException ex) {
                throw new java.io.UncheckedIOException("Cannot read grammar " + name, ex);
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Grammar " + name + ": " + ex.getMessage(), ex);
            }
            BUNDLED.put(name, definition);
        }
        return definition;
    }

    /**
     * Makes {@code name} resolve to {@code definition}: for {@link #bundled(String)}, and so for the kits
     * and {@code extends} that look a grammar up by name. Used for grammars from a configuration folder.
     */
    public static void replaceBundled(String name, Definition definition) {
        BUNDLED.put(name, Objects.requireNonNull(definition, "definition"));
    }

    /** Supplies the text of the bundled grammars, for {@link #read(Reader, Imports)} to fall back on. */
    public static Reader bundledReader(String name) {
        java.io.InputStream stream = RuleLexer.class.getResourceAsStream("/jsyntaxpane/" + name + ".syntax");
        return stream == null ? null
                : new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Starts a Java definition with the named initial state. */
    public static Builder builder(String initialState) {
        return new Builder(initialState);
    }

    private enum Action { NONE, PUSH, PUSH_BALANCED, SWITCH, POP, POP_RETRY, BALANCE_OPEN, BALANCE_CLOSE }

    private record Rule(int index, Pattern pattern, String literal, WordSet words, boolean word, boolean otherwise,
            TokenType type, boolean skip, short kind, byte flags, byte pair, Action action, String target,
            BitSet first, RunMatcher run, LookaheadGuard guard,
            Template template, int[] captures, Cond cond, Source source) {}
    private record Source(String grammar, int line, String text) {}

    private static String sourcePrefix(Source source) {
        if (source == null) {
            return "";
        }
        return source.grammar().isEmpty() ? "Line " + source.line() + ": "
                : "Import " + source.grammar() + ", line " + source.line() + ": ";
    }

    /**
     * One matched rule (or unmatched input); offsets are UTF-16. Before and after describe the full
     * stacks, while beforeState and afterState name their active states.
     */
    public record TraceStep(int start, int length, String grammar, int line, String rule,
            String before, String after, String beforeState, String afterState) {
        /** Constructs a step without separate active-state information. */
        public TraceStep(int start, int length, String grammar, int line, String rule, String before, String after) {
            this(start, length, grammar, line, rule, before, after, null, null);
        }
    }

    /** Tokens and rule matches from a diagnostic run; adjacent matches can form one token. */
    public record TraceResult(List<Token> tokens, List<TraceStep> steps, boolean truncated) {}
    /** A literal or regex with ${n} placeholders, filled from the arguments of the current state. */
    private record Template(String text, boolean regex, int flags) {}
    /** Condition on the previous significant token: a type or a kind must (or, if unless, must not) match. */
    private record Cond(boolean unless, Set<TokenType> types, Set<Short> kinds) {
        boolean passes(TokenType prevType, short prevKind) {
            boolean hit = prevType != null && (types.contains(prevType) || prevKind != 0 && kinds.contains(prevKind));
            return hit != unless;
        }
    }
    private record BoundKey(int rule, List<String> args) {}
    private static final class Bound {
        Pattern pattern;
        String literal;
        final Slot slot = new Slot();
    }
    /** Rules of one state, plus the candidates for each ASCII first character (in rule order). */
    private record Dispatch(Rule[] all, Rule[][] ascii, Rule[] eol) {}
    private record Frame(String state, int balance, List<String> args) {
        Frame(String state, int balance) {
            this(state, balance, List.of());
        }
    }
    private record State(List<Frame> stack, TokenType prevType, short prevKind) {
        State(List<Frame> stack) {
            this(stack, null, (short) 0);
        }
    }
    private record Pair(String open, String close) {}

    /** A validated, shareable lexer definition. */
    public static final class Definition {
        private final Header header;
        private final String initial;
        private final Map<String, Dispatch> states;
        private final Map<String, Short> kinds;
        private final int ruleCount;
        private final boolean tracksPrev;
        private final boolean patternLibrary;
        private final IdChars ids;

        private Definition(String initial, Map<String, Dispatch> states, Map<String, Short> kinds, int ruleCount,
                boolean tracksPrev, boolean patternLibrary, IdChars ids, Header header) {
            this.header = header;
            this.ids = ids;
            this.initial = initial;
            this.states = states;
            this.kinds = kinds;
            this.ruleCount = ruleCount;
            this.tracksPrev = tracksPrev;
            this.patternLibrary = patternLibrary;
        }

        public RuleLexer newLexer() {
            return new RuleLexer(this);
        }

        /** Runs an independent diagnostic scan without changing any editor's lexer. */
        public TraceResult trace(String text) {
            return trace(text, 0, text.length(), false);
        }

        /**
         * Traces matches intersecting {@code [from, to)}, retaining preceding document context.
         * Matches and tokens crossing a boundary are returned whole, with document-relative offsets.
         */
        public TraceResult trace(String text, int from, int to) {
            Objects.checkFromToIndex(from, to, text.length());
            return trace(text, from, to, true);
        }

        private TraceResult trace(String text, int from, int to, boolean range) {
            if (range && from == to) {
                return new TraceResult(List.of(), List.of(), false);
            }
            RuleLexer lexer = newLexer();
            lexer.trace = new ArrayList<>();
            lexer.traceRange = range;
            lexer.traceFrom = from;
            lexer.traceTo = to;
            lexer.traceDocumentLength = text.length();
            List<Token> tokens = new ArrayList<>();
            int scanEnd = text.length();
            if (range) {
                scanEnd = to;
                while (scanEnd < text.length() && text.charAt(scanEnd) != '\n' && text.charAt(scanEnd) != '\r') {
                    scanEnd++;
                }
                if (scanEnd < text.length()) {
                    scanEnd += text.charAt(scanEnd) == '\r' && scanEnd + 1 < text.length()
                            && text.charAt(scanEnd + 1) == '\n' ? 2 : 1;
                }
            }
            char[] chars = new char[scanEnd];
            text.getChars(0, scanEnd, chars, 0);
            lexer.lex(new Segment(chars, 0, chars.length), 0, lexer.initialState(), new IncrementalLexer.LexSink() {
                @Override public boolean token(Token token) {
                    if (!range || lexer.traceIncludes(token.start(), token.length())) tokens.add(token);
                    return true;
                }
                @Override public void safePoint(int offset, Object state) { }
            });
            return new TraceResult(List.copyOf(tokens), List.copyOf(lexer.trace), lexer.traceTruncated);
        }

        /** The language facts declared in the grammar's header; never null. */
        public Header header() {
            return header;
        }

        /** Whether this definition only supplies reusable patterns and has no initial state. */
        public boolean isPatternLibrary() {
            return patternLibrary;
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
        private Source initialSource;
        private final Map<String, List<RuleBuilder>> states = new LinkedHashMap<>();
        private final Map<String, Short> kinds = new LinkedHashMap<>();
        private IdChars ids = IdChars.DEFAULT;
        private Header header = Header.EMPTY;
        private boolean patternLibrary;

        void patternLibrary() {
            patternLibrary = true;
        }

        void initialSource(int line, String text) {
            initialSource = new Source("", line, text);
        }

        /** Sets the language facts of the definition (see {@link Header}). */
        public Builder header(Header header) {
            this.header = Objects.requireNonNull(header, "header");
            return this;
        }

        /**
         * Adds characters (beyond Unicode letters, digits and {@code _}) that count as part of an
         * identifier for {@code word}/{@code words} rules, such as {@code "$"} or {@code "-"}.
         */
        public Builder identChars(String extra) {
            ids = ids.plus(extra);
            return this;
        }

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
                String location = initialSource == null ? "" : "Line " + initialSource.line() + ": ";
                throw new IllegalArgumentException(location + "Unknown initial state: " + initial);
            }
            BitSet usedPairs = new BitSet(128);
            for (List<RuleBuilder> rules : states.values()) {
                for (RuleBuilder rule : rules) {
                    if (rule.automaticPair == null && rule.pair != 0) {
                        usedPairs.set(Math.abs((int) rule.pair));
                    }
                }
            }
            Map<Pair, Byte> pairs = new LinkedHashMap<>();
            for (List<RuleBuilder> rules : states.values()) {
                for (RuleBuilder rule : rules) {
                    if (rule.automaticPair != null) {
                        Byte id = pairs.get(rule.automaticPair);
                        if (id == null) {
                            int next = usedPairs.nextClearBit(1);
                            if (next > Byte.MAX_VALUE) {
                                throw new IllegalArgumentException("Too many distinct pairs");
                            }
                            id = (byte) next;
                            usedPairs.set(next);
                            pairs.put(rule.automaticPair, id);
                        }
                        rule.pair = rule.pairOpen ? id : (byte) -id;
                    }
                }
            }
            Map<String, Dispatch> compiled = new LinkedHashMap<>();
            Map<RuleBuilder, Rule> built = new IdentityHashMap<>();
            int index = 0;
            boolean tracksPrev = false;
            for (Map.Entry<String, List<RuleBuilder>> entry : states.entrySet()) {
                List<Rule> rules = new ArrayList<>();
                List<Rule> eolRules = new ArrayList<>();
                boolean seenOtherwise = false;
                for (RuleBuilder builder : expand(entry.getKey(), new ArrayList<>())) {
                    if (seenOtherwise && !builder.eol) {
                        throw builder.error("Rule after otherwise in state " + entry.getKey(), null);
                    }
                    seenOtherwise |= builder.otherwise;
                    if ((builder.action == Action.PUSH || builder.action == Action.PUSH_BALANCED
                            || builder.action == Action.SWITCH)
                            && !states.containsKey(builder.target)) {
                        throw builder.error("Unknown state: " + builder.target, null);
                    }
                    Rule rule = built.get(builder);
                    if (rule == null) {
                        try {
                            rule = builder.build(index++, ids);
                        } catch (IllegalArgumentException ex) {
                            throw builder.error(ex.getMessage(), ex);
                        }
                        built.put(builder, rule);
                    }
                    tracksPrev |= rule.cond() != null;
                    (builder.eol ? eolRules : rules).add(rule);
                }
                compiled.put(entry.getKey(), dispatch(rules, eolRules));
            }
            return new Definition(initial, Map.copyOf(compiled), Map.copyOf(kinds), index, tracksPrev,
                    patternLibrary, ids, header);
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
                    throw builder.error("Unknown state: " + builder.include, null);
                } else {
                    try {
                        result.addAll(expand(builder.include, path));
                    } catch (IllegalArgumentException ex) {
                        if (ex.getMessage().startsWith("Circular include:")) {
                            throw builder.error(ex.getMessage(), ex);
                        }
                        throw ex;
                    }
                }
            }
            path.remove(path.size() - 1);
            return result;
        }

        private static Dispatch dispatch(List<Rule> rules, List<Rule> eolRules) {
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
            return new Dispatch(rules.toArray(Rule[]::new), ascii, eolRules.toArray(Rule[]::new));
        }
    }

    /** Adds ordered rules to one state. */
    public static final class StateBuilder {
        private final List<RuleBuilder> rules;

        private StateBuilder(List<RuleBuilder> rules) {
            this.rules = rules;
        }

        public RuleBuilder regex(String regex, TokenType type) {
            return regex(regex, type, false);
        }

        /**
         * Adds a regex rule. {@code ${1}} to {@code ${9}} stand for the arguments captured when the
         * current state was pushed (see {@link RuleBuilder#push(String, int...)}).
         */
        public RuleBuilder regex(String regex, TokenType type, boolean ignoreCase) {
            int flags = ignoreCase ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
            if (hasArgs(regex)) {
                Pattern.compile(fill(regex, List.of(), true), flags); // fail early on a bad regex
                RuleBuilder rule = add(null, null, false, false, type);
                rule.template = new Template(regex, true, flags);
                return rule;
            }
            RuleBuilder rule = add(Pattern.compile(regex, flags), null, false, false, type);
            rule.regexFlags = flags;
            return rule;
        }

        public RuleBuilder literal(String literal, TokenType type) {
            if (literal.isEmpty()) {
                throw new IllegalArgumentException("Empty literal");
            }
            if (hasArgs(literal)) {
                RuleBuilder rule = add(null, null, false, false, type);
                rule.template = new Template(literal, false, 0);
                return rule;
            }
            return literalRule(literal, false, type);
        }

        void pair(String open, String close, TokenType type) {
            if (open.isEmpty() || close.isEmpty() || open.equals(close)
                    || open.indexOf('\n') >= 0 || open.indexOf('\r') >= 0
                    || close.indexOf('\n') >= 0 || close.indexOf('\r') >= 0
                    || hasArgs(open) || hasArgs(close)) {
                throw new IllegalArgumentException("Pair delimiters must be distinct, nonempty single-line literals");
            }
            Pair pair = new Pair(open, close);
            RuleBuilder opening = literal(open, type);
            opening.automaticPair = pair;
            opening.pairOpen = true;
            literal(close, type).automaticPair = pair;
        }

        void sourceLast(int count, String grammar, int line, String text) {
            Source source = new Source(grammar, line, text);
            for (int i = rules.size() - count; i < rules.size(); i++) {
                rules.get(i).source = source;
            }
        }

        /** Consumes matching text without emitting a token, leaving a gap like JFlex whitespace. */
        public RuleBuilder regexSkip(String regex) {
            return regexSkip(regex, false);
        }

        public RuleBuilder regexSkip(String regex, boolean ignoreCase) {
            return regex(regex, null, ignoreCase).skip();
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
            return words(words, type, false);
        }

        /** As {@link #words(Collection, TokenType)}, optionally ignoring case. */
        public RuleBuilder words(Collection<String> words, TokenType type, boolean ignoreCase) {
            if (words.isEmpty()) {
                throw new IllegalArgumentException("Empty word list");
            }
            RuleBuilder rule = add(null, null, true, false, type);
            rule.wordList = List.copyOf(words); // validated against the identifier characters at build
            rule.wordIgnoreCase = ignoreCase;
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

        /**
         * A rule applied when the end of a line is reached in this state, after every other rule
         * has had its turn. It emits no token, so it needs a transition, and may be conditioned
         * with {@code after}/{@code unless after}, which then look at the last token of this line.
         * Used for constructs that end with the line unless it is continued.
         */
        public RuleBuilder eol() {
            RuleBuilder rule = add(null, null, false, false, null);
            rule.skip = true;
            rule.eol = true;
            return rule;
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
        private List<String> wordList;
        private boolean wordIgnoreCase;
        private Template template;
        private int regexFlags;
        private int[] captures = new int[0];
        private Cond cond;
        private String include;
        private boolean skip;
        private boolean eol;
        private short kind;
        private byte flags;
        private byte pair;
        private Pair automaticPair;
        private boolean pairOpen;
        private Action action = Action.NONE;
        private String target;
        private Source source;

        private RuleBuilder(Pattern pattern, String literal, boolean word, boolean otherwise, TokenType type) {
            this.pattern = pattern;
            this.literal = literal;
            this.word = word;
            this.otherwise = otherwise;
            this.type = type;
        }

        private IllegalArgumentException error(String message, Throwable cause) {
            return new IllegalArgumentException(sourcePrefix(source) + message, cause);
        }

        /** Marks the rule as emitting no token; used by the {@code skip} forms. */
        private RuleBuilder skip() { skip = true; return this; }
        public RuleBuilder kind(short value) { kind = value; return this; }
        public RuleBuilder symbolFlags(byte value) { flags |= value; return this; }
        public RuleBuilder pair(byte value) { pair = value; return this; }
        /**
         * Pushes a state. Regex groups of this rule listed in {@code captures} are remembered as
         * the state's arguments and are available to its rules as {@code ${1}}, {@code ${2}}, ...
         */
        public RuleBuilder push(String state, int... captures) {
            this.captures = captures.clone();
            return transition(Action.PUSH, name(state));
        }
        /** Replaces the current state with another (a pop and a push in one). */
        public RuleBuilder switchTo(String state, int... captures) {
            this.captures = captures.clone();
            return transition(Action.SWITCH, name(state));
        }
        /** Pushes a state with brace balancing enabled. */
        public RuleBuilder pushBalanced(String state, int... captures) {
            this.captures = captures.clone();
            return transition(Action.PUSH_BALANCED, name(state));
        }
        /** The rule applies only if the previous significant (non-comment) token has one of these types or kinds. */
        public RuleBuilder after(Set<TokenType> types, Set<Short> kinds) { return condition(false, types, kinds); }
        /** The rule applies only if the previous significant token has none of these types or kinds. */
        public RuleBuilder unlessAfter(Set<TokenType> types, Set<Short> kinds) { return condition(true, types, kinds); }

        private RuleBuilder condition(boolean unless, Set<TokenType> types, Set<Short> kinds) {
            if (cond != null) {
                throw new IllegalStateException("A rule can have only one after/unless condition");
            }
            cond = new Cond(unless, types.isEmpty() ? EnumSet.noneOf(TokenType.class) : EnumSet.copyOf(types),
                    Set.copyOf(kinds));
            return this;
        }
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

        private Rule build(int index, IdChars ids) {
            if (eol && action == Action.NONE) {
                throw new IllegalArgumentException("An eol rule needs a transition such as pop");
            }
            if (wordList != null) {
                for (String word : wordList) {
                    if (!ids.isWord(word)) {
                        throw new IllegalArgumentException("Invalid word: " + word);
                    }
                }
                words = new WordSet(new LinkedHashSet<>(wordList), wordIgnoreCase);
            }
            if (action != Action.POP_RETRY && !skip) {
                Objects.requireNonNull(type, "token type");
            }
            if (pattern != null && pattern.matcher("").lookingAt()) {
                throw new IllegalArgumentException("Rule can match empty text: " + pattern);
            }
            if (captures.length > 0) {
                if (pattern == null && (template == null || !template.regex())) {
                    throw new IllegalArgumentException("Only a regex rule can capture arguments");
                }
                int groups = pattern == null ? 9 : pattern.matcher("").groupCount();
                // a negative number passes on the argument of the state being left
                for (int group : captures) {
                    if (group == 0 || group > groups) {
                        throw new IllegalArgumentException("Rule has no group " + group);
                    }
                }
            }
            String source = pattern == null ? null : pattern.pattern();
            return new Rule(index, pattern, literal, words, word, otherwise, type, skip, kind, flags, pair, action,
                    target, firstChars(), source == null ? null : RunMatcher.of(source, regexFlags),
                    source == null ? null : LookaheadGuard.of(source, regexFlags), template, captures, cond, this.source);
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
            return pattern == null ? null : FirstSet.of(pattern.pattern(), regexFlags);
        }
    }

    private static final Pattern ARG = Pattern.compile("\\$\\{([1-9])}");

    private static boolean hasArgs(String text) {
        return ARG.matcher(text).find();
    }

    /** Replaces ${n} with the n-th argument (quoted for a regex); a missing argument is empty. */
    private static String fill(String text, List<String> args, boolean regex) {
        Matcher matcher = ARG.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            int n = matcher.group(1).charAt(0) - '1';
            String value = n < args.size() ? args.get(n) : "";
            matcher.appendReplacement(result, Matcher.quoteReplacement(regex && !value.isEmpty()
                    ? Pattern.quote(value) : value));
        }
        return matcher.appendTail(result).toString();
    }

    private static String name(String value) {
        if (value == null || !value.matches("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*")) {
            throw new IllegalArgumentException("Invalid state name: " + value);
        }
        return value;
    }

    @Override
    public jsyntaxpane.fold.FoldSpec fold() {
        return definition.header().fold();
    }

    @Override
    public jsyntaxpane.outline.OutlineSpec outline() {
        return definition.header().outline();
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
            used[i].matcher.reset("");
            used[i].listed = false;
            used[i] = null;
        }
        usedCount = 0;
    }

    private Matcher matcher(Slot slot, Pattern pattern, CharSequence line) {
        Matcher matcher = slot.matcher;
        if (matcher == null) {
            matcher = pattern.matcher(line);
            matcher.useAnchoringBounds(false).useTransparentBounds(true);
            slot.matcher = matcher;
        } else if (slot.line != lineSerial) {
            matcher.reset(line);
        } else {
            return matcher;
        }
        slot.line = lineSerial;
        if (!slot.listed) {
            slot.listed = true;
            if (usedCount == used.length) {
                used = java.util.Arrays.copyOf(used, usedCount * 2);
            }
            used[usedCount++] = slot;
        }
        return matcher;
    }

    private Matcher matcher(Rule rule, CharSequence line) {
        Slot slot = slots[rule.index()];
        if (slot == null) {
            slot = new Slot();
            slots[rule.index()] = slot;
        }
        return matcher(slot, rule.pattern(), line);
    }

    /** The rule's template filled in for the arguments of the current state, compiled once per argument list. */
    private Bound bound(Rule rule, List<String> args) {
        BoundKey key = new BoundKey(rule.index(), args);
        Bound bound = bounds.get(key);
        if (bound == null) {
            if (bounds.size() >= 256) {
                bounds.clear();
            }
            bound = new Bound();
            Template template = rule.template();
            String text = fill(template.text(), args, template.regex());
            if (template.regex()) {
                bound.pattern = Pattern.compile(text, template.flags());
            } else {
                bound.literal = text;
            }
            bounds.put(key, bound);
        }
        return bound;
    }

    private Object lexLine(CharSequence line, int start, State original, Consumer<Token> out) {
        // The stack is copied only when a rule changes it.
        List<Frame> stack = original.stack();
        boolean copied = false;
        boolean tracksPrev = definition.tracksPrev;
        prevType = original.prevType();
        prevKind = original.prevKind();
        lineType = null;
        lineKind = 0;
        held = null;
        int pos = 0;
        int length = line.length();
        int fallbackStart = -1;
        Rule fallbackRule = null;
        Dispatch dispatch = definition.states.get(stack.getLast().state());
        while (pos < length) {
            Rule matched = null;
            int matchLength = 0;
            Matcher groups = null; // the matcher of the matched regex rule, for captured arguments
            char first = line.charAt(pos);
            for (Rule rule : first < 128 ? dispatch.ascii()[first] : dispatch.all()) {
                if (rule.cond() != null && !rule.cond().passes(prevType, prevKind)) {
                    continue;
                }
                if (rule.otherwise()) {
                    matched = rule;
                    matchLength = rule.action() == Action.POP_RETRY ? 0 : 1;
                    break;
                }
                if (rule.template() != null) {
                    Bound bound = bound(rule, stack.getLast().args());
                    if (bound.literal != null) {
                        if (!bound.literal.isEmpty() && matchesLiteral(line, pos, bound.literal)) {
                            matched = rule;
                            matchLength = bound.literal.length();
                            break;
                        }
                        continue;
                    }
                    Matcher matcher = matcher(bound.slot, bound.pattern, line);
                    matcher.region(pos, length);
                    if (matcher.lookingAt() && matcher.end() > pos) {
                        matched = rule;
                        matchLength = matcher.end() - pos;
                        groups = matcher;
                        break;
                    }
                    continue;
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
                    if (wordEnd > pos && startsWord(line, pos) && rule.words().contains(line, pos, wordEnd,
                            rule.words().ignoreCase() ? wordHashFolded : wordHash)) {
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
                        throw new IllegalArgumentException(sourcePrefix(rule.source()) + "Rule matched empty text in state "
                                + stack.getLast().state() + ": " + rule.pattern());
                    }
                    matched = rule;
                    groups = matcher;
                    break;
                }
            }
            if (matched != null && matched.otherwise() && matched.action() == Action.NONE) {
                if (fallbackRule != matched) {
                    if (fallbackRule != null) {
                        trace(fallbackRule, start + fallbackStart, pos - fallbackStart, stack, null, null);
                        emit(out, fallbackRule, start + fallbackStart, pos - fallbackStart, tracksPrev);
                    }
                    fallbackStart = pos;
                    fallbackRule = matched;
                }
                pos++;
                continue;
            }
            if (fallbackRule != null) {
                trace(fallbackRule, start + fallbackStart, pos - fallbackStart, stack, null, null);
                emit(out, fallbackRule, start + fallbackStart, pos - fallbackStart, tracksPrev);
                fallbackRule = null;
            }
            if (matched == null) {
                trace(null, start + pos, 1, stack, null, null);
                pos++;
                continue;
            }
            int matchStart = pos;
            String before = trace != null && traceIncludes(start + matchStart, matchLength)
                    ? stackDescription(stack) : null;
            String beforeState = before == null ? null : stack.getLast().state();
            if (matchLength > 0) {
                emit(out, matched, start + pos, matchLength, tracksPrev);
                pos += matchLength;
            }
            if (matched.action() == Action.NONE) {
                trace(matched, start + matchStart, matchLength, stack, before, beforeState);
                continue;
            }
            if (!copied) {
                stack = new ArrayList<>(stack);
                copied = true;
            }
            apply(matched, stack, groups);
            trace(matched, start + matchStart, matchLength, stack, before, beforeState);
            dispatch = definition.states.get(stack.getLast().state());
        }
        if (fallbackRule != null) {
            trace(fallbackRule, start + fallbackStart, pos - fallbackStart, stack, null, null);
            emit(out, fallbackRule, start + fallbackStart, pos - fallbackStart, tracksPrev);
        }
        flush(out);
        // end-of-line rules; a transition may expose the enclosing state's own end-of-line rules
        for (int turns = stack.size() + 1; turns > 0 && dispatch.eol().length > 0; turns--) {
            Rule fired = null;
            for (Rule rule : dispatch.eol()) {
                if (rule.cond() == null || rule.cond().passes(lineType, lineKind)) {
                    fired = rule;
                    break;
                }
            }
            if (fired == null) {
                break;
            }
            if (!copied) {
                stack = new ArrayList<>(stack);
                copied = true;
            }
            String before = trace != null && traceIncludes(start + length, 0) ? stackDescription(stack) : null;
            String beforeState = before == null ? null : stack.getLast().state();
            apply(fired, stack, null);
            trace(fired, start + length, 0, stack, before, beforeState);
            dispatch = definition.states.get(stack.getLast().state());
        }
        boolean samePrev = prevType == original.prevType() && prevKind == original.prevKind();
        if (!copied && samePrev) {
            return original;
        }
        State result = new State(copied ? List.copyOf(stack) : stack, prevType, prevKind);
        return result.equals(original) ? original : result;
    }

    private void trace(Rule rule, int start, int length, List<Frame> stack, String before, String beforeState) {
        if (trace == null || !traceIncludes(start, length)) {
            return;
        }
        if (trace.size() >= TRACE_LIMIT) {
            traceTruncated = true;
            return;
        }
        String after = stackDescription(stack);
        Source source = rule == null ? null : rule.source();
        String description = rule == null ? "(unmatched)" : source != null ? source.text()
                : rule.pattern() != null ? "/" + rule.pattern() + "/"
                : rule.literal() != null ? "\"" + rule.literal() + "\""
                : rule.otherwise() ? "otherwise" : rule.words() != null ? "words" : "eol";
        String afterState = stack.getLast().state();
        trace.add(new TraceStep(start, length, source == null ? "" : source.grammar(),
                source == null ? 0 : source.line(), description, before == null ? after : before, after,
                beforeState == null ? afterState : beforeState, afterState));
    }

    private boolean traceIncludes(int start, int length) {
        if (!traceRange) return true;
        if (traceFrom == traceTo) return false;
        if (length == 0) {
            return start >= traceFrom && (start < traceTo || start == traceTo && traceTo == traceDocumentLength);
        }
        return start < traceTo && start + length > traceFrom;
    }

    private static String stackDescription(List<Frame> stack) {
        StringBuilder text = new StringBuilder();
        for (Frame frame : stack) {
            if (!text.isEmpty()) {
                text.append(" > ");
            }
            text.append(frame.state());
            if (frame.balance() >= 0) {
                text.append(" [depth ").append(frame.balance()).append(']');
            }
            if (!frame.args().isEmpty()) {
                text.append(frame.args());
            }
        }
        return text.toString();
    }

    /** Performs the state transition of a matched rule on a stack the lexer owns. */
    private static void apply(Rule rule, List<Frame> stack, Matcher groups) {
        Frame frame = stack.getLast();
        switch (rule.action()) {
            case PUSH -> stack.add(new Frame(rule.target(), -1, arguments(rule, groups, frame.args())));
            case SWITCH -> {
                List<String> args = arguments(rule, groups, frame.args());
                stack.set(stack.size() - 1, new Frame(rule.target(), -1, args));
            }
            case PUSH_BALANCED -> stack.add(new Frame(rule.target(), 0, arguments(rule, groups, frame.args())));
            case POP, POP_RETRY -> pop(stack, rule);
            case BALANCE_OPEN -> {
                if (frame.balance() >= 0) {
                    stack.set(stack.size() - 1, new Frame(frame.state(), frame.balance() + 1, frame.args()));
                }
            }
            case BALANCE_CLOSE -> {
                if (frame.balance() == 0) {
                    pop(stack, rule);
                } else if (frame.balance() > 0) {
                    stack.set(stack.size() - 1, new Frame(frame.state(), frame.balance() - 1, frame.args()));
                }
            }
            case NONE -> { }
        }
    }

    private static List<String> arguments(Rule rule, Matcher groups, List<String> inherited) {
        int[] captures = rule.captures();
        if (captures.length == 0) {
            return List.of();
        }
        String[] values = new String[captures.length];
        for (int i = 0; i < values.length; i++) {
            int source = captures[i];
            String value = source < 0 ? (-source <= inherited.size() ? inherited.get(-source - 1) : "")
                    : groups.group(source);
            values[i] = value == null ? "" : value;
        }
        return List.of(values);
    }

    /** Scans the identifier at pos (wordEnd == pos if none), hashing it like String.hashCode, plain and case-folded. */
    private void scanWord(CharSequence line, int pos) {
        int length = line.length();
        int i = pos;
        int hash = 0;
        int folded = 0;
        while (i < length) {
            char ch = line.charAt(i);
            int cp = ch;
            int width = 1;
            if (Character.isHighSurrogate(ch) && i + 1 < length && Character.isLowSurrogate(line.charAt(i + 1))) {
                cp = Character.toCodePoint(ch, line.charAt(i + 1));
                width = 2;
            }
            if (i == pos ? !definition.ids.start(cp) : !definition.ids.part(cp)) {
                break;
            }
            hash = 31 * hash + ch;
            folded = 31 * folded + Character.toLowerCase(ch);
            if (width == 2) {
                hash = 31 * hash + line.charAt(i + 1);
                folded = 31 * folded + Character.toLowerCase(line.charAt(i + 1));
            }
            i += width;
        }
        wordPos = pos;
        wordEnd = i;
        wordHash = hash;
        wordHashFolded = folded;
    }

    private boolean startsWord(CharSequence text, int start) {
        return start == 0 || !definition.ids.part(Character.codePointBefore(text, start));
    }

    private Token held; // the last token of the line, kept back so that a following one can extend it

    private void emit(Consumer<Token> out, Rule rule, int start, int length, boolean tracksPrev) {
        if (rule.skip()) {
            return;
        }
        Token held = this.held;
        if (held != null && held.type() == rule.type() && held.start() + held.length() == start
                && held.pairValue() == 0 && rule.pair() == 0 && held.symbolFlags() == 0 && rule.flags() == 0
                && held.kind() == rule.kind()) {
            // adjacent text of one type is one token, as in "a string" lexed piece by piece
            this.held = new Token(held.type(), held.start(), held.length() + length, (byte) 0, held.kind(), (byte) 0);
        } else {
            flush(out);
            this.held = new Token(rule.type(), start, length, rule.pair(), rule.kind(), rule.flags());
        }
        lineType = rule.type();
        lineKind = rule.kind();
        if (tracksPrev && rule.type() != TokenType.COMMENT && rule.type() != TokenType.COMMENT2) {
            prevType = rule.type();
            prevKind = rule.kind();
        }
    }

    /** Hands on the token being built, if any. */
    private void flush(Consumer<Token> out) {
        if (held != null) {
            out.accept(held);
            held = null;
        }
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

    private static void pop(List<Frame> stack, Rule rule) {
        if (stack.size() == 1) {
            throw new IllegalStateException(sourcePrefix(rule.source()) + "Cannot pop the initial lexer state");
        }
        stack.removeLast();
    }

    private boolean wordBoundary(CharSequence text, int start, int end) {
        return (start == 0 || !definition.ids.part(Character.codePointBefore(text, start)))
                && (end == text.length() || !definition.ids.part(Character.codePointAt(text, end)));
    }
}
