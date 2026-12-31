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
import java.util.Map;
import java.util.Set;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;

/**
 * The local names of a document: every brace block that is not the body of a type is a scope, and the names
 * the grammar's {@code local} rules find (see {@link OutlineSpec.Locals}) are declared in it. Parameters and
 * the variables of {@code for (...)} or {@code catch (...)} belong to the block that follows their
 * parentheses. A name resolves to the nearest declaration before it in its own or an enclosing scope, so
 * shadowing works; nothing is known about types. Members, and anything declared outside a function, are the
 * {@link Outline}'s business, not this class's.
 */
public final class Scopes {
    /** What a grammar without {@code local} rules gets: nothing resolves. */
    public static final Scopes NONE = new Scopes(List.of(), Map.of());

    private static final Set<String> NOT_A_TYPE = Set.of("return", "throw", "else", "new", "case", "yield", "assert",
            "goto", "import", "package", "extends", "implements", "throws", "instanceof", "in", "is", "as", "do",
            "break", "continue", "default", "typeof", "delete", "void");
    private static final Set<String> TERMINATORS = Set.of("=", ";", ",", ")", ":");

    /**
     * A local name.
     *
     * @param name the name
     * @param nameStart offset of its declaration, which is also where it becomes visible
     * @param nameEnd offset after the declaration
     */
    public record Local(String name, int nameStart, int nameEnd) {}

    private static final class Scope {
        int start;
        final Scope parent;
        final boolean local;
        final List<Local> decls = new ArrayList<>();
        int end = Integer.MAX_VALUE;
        int parens;

        Scope(int start, Scope parent, boolean local) {
            this.start = start;
            this.parent = parent;
            this.local = local;
        }
    }

    private final List<Scope> scopes;
    private final Map<Integer, Local> byStart;
    private final Map<Local, Scope> owner = new HashMap<>();

    private Scopes(List<Scope> scopes, Map<Integer, Local> byStart) {
        this.scopes = scopes;
        this.byStart = byStart;
        for (Scope scope : scopes) {
            for (Local local : scope.decls) {
                owner.put(local, scope);
            }
        }
    }

    /** Offset after the block that ends the life of the local. */
    public int end(Local local) {
        Scope scope = owner.get(local);
        return scope == null ? 0 : scope.end;
    }

    /** True if no local was found. */
    public boolean isEmpty() {
        return byStart.isEmpty();
    }

    /** The local declared at exactly this offset, or null. */
    public Local declaredAt(int offset) {
        return byStart.get(offset);
    }

    /** The local the name at the offset refers to (or declares), or null if it is not a local. */
    public Local at(int offset, String name) {
        Local declared = byStart.get(offset);
        if (declared != null) {
            return declared.name().equals(name) ? declared : null;
        }
        for (Scope s = innermost(offset); s != null; s = s.parent) {
            for (int i = s.decls.size() - 1; i >= 0; i--) {
                Local local = s.decls.get(i);
                if (local.nameStart() <= offset && local.name().equals(name)) {
                    return local;
                }
            }
        }
        return null;
    }

    private Scope innermost(int offset) {
        int lo = 0;
        int hi = scopes.size() - 1;
        int found = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (scopes.get(mid).start <= offset) {
                found = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        Scope s = found < 0 ? null : scopes.get(found);
        while (s != null && s.end <= offset) {
            s = s.parent;
        }
        return s;
    }

    /**
     * Builds the scopes of a document.
     *
     * @param spec the grammar's outline, whose {@code local} rules say what declares a name; none gives {@link #NONE}
     * @param tokens the document's tokens in order
     * @param text the document's text
     * @param outline the document's outline, to tell a type's body (members: not local) from a function's
     */
    public static Scopes build(OutlineSpec spec, List<Token> tokens, CharSequence text, Outline outline) {
        if (spec == null || spec.locals() == null || tokens == null) {
            return NONE;
        }
        return new Run(spec.locals(), tokens, text, outline).build();
    }

    private static final class Run {
        private final OutlineSpec.Locals rules;
        private final List<Token> tokens = new ArrayList<>();
        private final CharSequence text;
        private final Outline outline;
        private final List<Scope> scopes = new ArrayList<>();
        private final Map<Integer, Local> byStart = new HashMap<>();
        private final Deque<Scope> stack = new ArrayDeque<>();
        private Scope top;
        private List<int[]> pending = new ArrayList<>();
        private int parens;

        Run(OutlineSpec.Locals rules, List<Token> all, CharSequence text, Outline outline) {
            this.rules = rules;
            this.text = text;
            this.outline = outline;
            for (Token token : all) {
                if (token.type() != TokenType.COMMENT && token.type() != TokenType.COMMENT2
                        && token.type() != TokenType.STRING && token.type() != TokenType.STRING2
                        && token.type() != TokenType.REGEX && token.type() != TokenType.REGEX2
                        && token.end() <= text.length()) {
                    tokens.add(token);
                }
            }
        }

        private String textOf(int i) {
            return i < 0 || i >= tokens.size() ? "" : text.subSequence(tokens.get(i).start(), tokens.get(i).end()).toString();
        }

        private boolean name(int i) {
            return i >= 0 && i < tokens.size() && TokenType.isName(tokens.get(i).type());
        }

        /** A word of the language, keyword or not: what a type or a modifier looks like. */
        private boolean word(int i) {
            String s = textOf(i);
            return !s.isEmpty() && Character.isJavaIdentifierStart(s.charAt(0));
        }

        private boolean sameLine(int a, int b) {
            for (int i = tokens.get(a).end(); i < tokens.get(b).start(); i++) {
                if (text.charAt(i) == '\n' || text.charAt(i) == '\r') {
                    return false;
                }
            }
            return true;
        }

        Scopes build() {
            for (int i = 0; i < tokens.size(); i++) {
                Token token = tokens.get(i);
                if (token.length() == 1 && !TokenType.isName(token.type())) {
                    switch (text.charAt(token.start())) {
                        case '{' -> open(token.start());
                        case '}' -> close(token.end());
                        case '(' -> parens++;
                        case ')' -> parens = Math.max(0, parens - 1);
                        case ';' -> {
                            if (parens == 0) {
                                pending = new ArrayList<>();
                            }
                        }
                        default -> { }
                    }
                } else if (name(i) && declares(i)) {
                    declare(token.start(), token.end());
                }
            }
            return new Scopes(scopes, byStart);
        }

        private void open(int at) {
            boolean local = true;
            if (outline != null && outline.supported()) {
                List<OutlineNode> path = outline.pathAt(at);
                local = path.isEmpty() || !path.get(path.size() - 1).kind().container();
            }
            Scope scope = new Scope(at, top, local);
            scope.parens = parens;
            scopes.add(scope);
            if (top != null) {
                stack.push(top);
            }
            top = scope;
            parens = 0;
            if (local) {
                for (int[] p : pending) {
                    add(scope, p[0], p[1]);
                    // the parameters are visible from their own declaration, before the brace
                    scope.start = Math.min(scope.start, p[0]);
                }
            }
            pending = new ArrayList<>();
        }

        private void close(int at) {
            if (top == null) {
                return;
            }
            top.end = at;
            parens = top.parens;
            top = stack.isEmpty() ? null : stack.pop();
            pending = new ArrayList<>();
        }

        private void declare(int start, int end) {
            if (parens > 0) {
                pending.add(new int[] {start, end});
            } else if (top != null && top.local) {
                add(top, start, end);
            }
        }

        private void add(Scope scope, int start, int end) {
            if (byStart.containsKey(start)) {
                return;
            }
            Local local = new Local(text.subSequence(start, end).toString(), start, end);
            scope.decls.add(local);
            byStart.put(start, local);
        }

        // ---- what declares ----

        private boolean declares(int i) {
            if (i > 0 && rules.after().contains(textOf(i - 1))) {
                return true;
            }
            if (!rules.before().isEmpty()) {
                int j = i + 1;
                while (textOf(j).equals(",") && name(j + 1)) {
                    j += 2;
                }
                if (rules.before().contains(textOf(j))) {
                    return true;
                }
            }
            return rules.typed() && typed(i);
        }

        /** {@code Type name} followed by one of {@code = ; , ) :}, with the type possibly generic or an array. */
        private boolean typed(int i) {
            if (tokens.get(i).type() == TokenType.KEYWORD || i == 0 || i + 1 >= tokens.size()
                    || !TERMINATORS.contains(textOf(i + 1)) || !sameLine(i - 1, i)) {
                return false;
            }
            String prev = textOf(i - 1);
            if (word(i - 1)) {
                return !NOT_A_TYPE.contains(prev);
            }
            if (prev.equals("]")) {
                return true;
            }
            if (prev.equals(">")) {
                return genericTypeEndingAt(i - 1);
            }
            return false;
        }

        /** True if the {@code >} at token {@code close} ends {@code Name<...>} made only of type-looking tokens. */
        private boolean genericTypeEndingAt(int close) {
            int depth = 0;
            for (int j = close; j >= 0 && close - j < 40; j--) {
                String s = textOf(j);
                switch (s) {
                    case ">" -> depth++;
                    case "<" -> {
                        depth--;
                        if (depth == 0) {
                            return j > 0 && word(j - 1) && !NOT_A_TYPE.contains(textOf(j - 1));
                        }
                    }
                    case ",", ".", "?", "&", "[", "]" -> { }
                    default -> {
                        if (!word(j)) {
                            return false;
                        }
                    }
                }
            }
            return false;
        }
    }
}
