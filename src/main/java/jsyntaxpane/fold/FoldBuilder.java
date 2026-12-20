/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.fold;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;
import jsyntaxpane.outline.Outline;
import jsyntaxpane.outline.OutlineNode;

/** Finds the foldable regions of a document from its tokens, text and outline. */
public final class FoldBuilder {
    private final FoldSpec spec;
    private final List<Token> tokens;
    private final CharSequence text;
    private final Outline outline;
    private int[] lineStarts;
    private final Map<Integer, Fold> byHeader = new TreeMap<>();

    private FoldBuilder(FoldSpec spec, List<Token> tokens, CharSequence text, Outline outline) {
        this.spec = spec;
        this.tokens = tokens;
        this.text = text;
        this.outline = outline;
    }

    /** The folds of the document, ordered by header line, at most one per line; empty if spec is null. */
    public static List<Fold> build(FoldSpec spec, List<Token> tokens, CharSequence text, Outline outline) {
        if (spec == null) {
            return List.of();
        }
        FoldBuilder b = new FoldBuilder(spec, tokens, text, outline);
        b.run();
        return List.copyOf(b.byHeader.values());
    }

    private void run() {
        int n = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                n++;
            }
        }
        lineStarts = new int[n];
        int line = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                lineStarts[line++] = i + 1;
            }
        }
        if (spec.braces() || spec.brackets()) {
            pairs();
        }
        if (spec.comments()) {
            comments();
        }
        if (!spec.imports().isEmpty()) {
            imports();
        }
        if (spec.outline() && outline != null && outline.supported()) {
            outline(outline.roots());
        }
        if (spec.indent()) {
            indent();
        }
    }

    // ---- helpers

    private int lineOf(int offset) {
        int lo = 0;
        int hi = lineStarts.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (lineStarts[mid] <= offset) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo;
    }

    private int lineEnd(int line) {
        return line + 1 < lineStarts.length ? lineStarts[line + 1] - 1 : text.length();
    }

    private boolean blank(int line) {
        for (int i = lineStarts[line]; i < lineEnd(line); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private int indentOf(int line) {
        int col = 0;
        for (int i = lineStarts[line]; i < lineEnd(line); i++) {
            char c = text.charAt(i);
            if (c == ' ') {
                col++;
            } else if (c == '\t') {
                col += 4 - col % 4;
            } else {
                break;
            }
        }
        return col;
    }

    private String lineText(int line) {
        return text.subSequence(lineStarts[line], lineEnd(line)).toString();
    }

    /** Adds a fold, keeping per header line the one that hides most (braces win a tie). */
    private void add(int header, int lastHidden, Fold.Kind kind, String closer) {
        if (lastHidden <= header) {
            return;
        }
        Fold fold = new Fold(header, header + 1, lastHidden, kind, closer);
        Fold old = byHeader.get(header);
        if (old == null || lastHidden > old.lastHidden()
                || lastHidden == old.lastHidden() && rank(kind) < rank(old.kind())) {
            byHeader.put(header, fold);
        }
    }

    private static int rank(Fold.Kind kind) {
        return switch (kind) {
            case BRACES, BRACKETS -> 0;
            case COMMENT, IMPORTS -> 1;
            default -> 2;
        };
    }

    /**
     * A region from the header line to the line of its closing token: the closing line is hidden too (and
     * shown after the placeholder) when it holds nothing but the closer and punctuation, else it stays.
     */
    private void closed(int header, int closeLine, Fold.Kind kind) {
        String t = lineText(closeLine).strip();
        String closer = "";
        if (!t.isEmpty() && "}])".indexOf(t.charAt(0)) >= 0 && t.length() <= 3
                && t.chars().skip(1).allMatch(ch -> ch == ';' || ch == ',' || ch == '}' || ch == ']' || ch == ')')) {
            closer = t;
            add(header, closeLine, kind, closer);
        } else {
            add(header, closeLine - 1, kind, "");
        }
    }

    private int trimBlank(int header, int last) {
        while (last > header && blank(last)) {
            last--;
        }
        return last;
    }

    // ---- sources

    private void pairs() {
        Deque<Token> stack = new ArrayDeque<>();
        for (Token t : tokens) {
            if (t.pairValue() > 0) {
                stack.push(t);
            } else if (t.pairValue() < 0 && !stack.isEmpty()) {
                Token open = stack.pop();
                char o = text.charAt(open.start());
                char c = text.charAt(t.start());
                boolean braces = o == '{' && c == '}';
                boolean brackets = o == '[' && c == ']';
                if (braces && spec.braces() || brackets && spec.brackets()) {
                    int from = lineOf(open.start());
                    int to = lineOf(t.start());
                    if (to > from) {
                        closed(from, to, braces ? Fold.Kind.BRACES : Fold.Kind.BRACKETS);
                    }
                }
            }
        }
    }

    /** Comments that span lines, and runs of comment-only lines (like a block of {@code //} lines). */
    private void comments() {
        int groupStart = -1;
        int groupEnd = -1;
        for (Token t : tokens) {
            if (t.type() != TokenType.COMMENT && t.type() != TokenType.COMMENT2) {
                continue;
            }
            int from = lineOf(t.start());
            int to = lineOf(Math.max(t.start(), t.end() - 1));
            if (to > from && text.charAt(t.end() - 1) == '\n') {
                to = Math.max(from, to - 1);
            }
            boolean first = text.subSequence(lineStarts[from], t.start()).toString().isBlank();
            if (groupStart >= 0 && (from <= groupEnd || from == groupEnd + 1 && first)) {
                groupEnd = Math.max(groupEnd, to);
                continue;
            }
            flushComment(groupStart, groupEnd);
            groupStart = first ? from : -1;
            groupEnd = to;
        }
        flushComment(groupStart, groupEnd);
    }

    private void flushComment(int start, int end) {
        if (start >= 0 && end > start) {
            add(start, end, Fold.Kind.COMMENT, "");
        }
    }

    private void imports() {
        Set<String> words = new HashSet<>(spec.imports());
        int groupStart = -1;
        int groupEnd = -1;
        int lastLine = -1;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.type() != TokenType.KEYWORD && t.type() != TokenType.KEYWORD2 && t.type() != TokenType.IDENTIFIER) {
                continue;
            }
            int line = lineOf(t.start());
            if (!words.contains(text.subSequence(t.start(), t.end()).toString())
                    || !lineText(line).substring(0, t.start() - lineStarts[line]).isBlank()) {
                continue;
            }
            // an import statement whose ( ) group spans lines
            int endLine = line;
            if (i + 1 < tokens.size() && tokens.get(i + 1).pairValue() > 0
                    && text.charAt(tokens.get(i + 1).start()) == '(') {
                int depth = 0;
                for (int j = i + 1; j < tokens.size(); j++) {
                    depth += Integer.signum(tokens.get(j).pairValue());
                    if (depth == 0) {
                        endLine = lineOf(tokens.get(j).start());
                        i = j;
                        break;
                    }
                }
                if (endLine > line) {
                    closed(line, endLine, Fold.Kind.IMPORTS);
                }
            }
            // consecutive import statements, blank lines allowed between
            if (groupStart >= 0 && onlyBlank(lastLine + 1, line - 1)) {
                groupEnd = endLine;
            } else {
                flush(groupStart, groupEnd);
                groupStart = line;
                groupEnd = endLine;
            }
            lastLine = endLine;
        }
        flush(groupStart, groupEnd);
    }

    private boolean onlyBlank(int from, int to) {
        for (int l = from; l <= to; l++) {
            if (!blank(l)) {
                return false;
            }
        }
        return true;
    }

    private void flush(int start, int end) {
        if (start >= 0 && end > start) {
            add(start, end, Fold.Kind.IMPORTS, "");
        }
    }

    private void outline(List<OutlineNode> nodes) {
        for (OutlineNode node : nodes) {
            int from = lineOf(node.start());
            int to = lineOf(Math.max(node.start(), node.end() - 1));
            to = trimBlank(from, to);
            if (to > from) {
                add(from, to, Fold.Kind.OUTLINE, "");
            }
            outline(node.children());
        }
    }

    private void indent() {
        record Open(int line, int indent) {}
        Deque<Open> stack = new ArrayDeque<>();
        int lastNonBlank = -1;
        for (int l = 0; l < lineStarts.length; l++) {
            if (blank(l)) {
                continue;
            }
            int ind = indentOf(l);
            while (!stack.isEmpty() && stack.peek().indent() >= ind) {
                Open o = stack.pop();
                add(o.line(), lastNonBlank, Fold.Kind.INDENT, "");
            }
            stack.push(new Open(l, ind));
            lastNonBlank = l;
        }
        while (!stack.isEmpty()) {
            Open o = stack.pop();
            add(o.line(), lastNonBlank, Fold.Kind.INDENT, "");
        }
    }
}
