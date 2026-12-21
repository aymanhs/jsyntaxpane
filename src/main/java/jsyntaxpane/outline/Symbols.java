/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.outline;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import javax.swing.text.BadLocationException;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;

/**
 * Looks names up in a document by its outline and its tokens: no parser, so the answers are the likely ones,
 * not always the right ones (a local variable is not in the outline, an overloaded name has many entries).
 */
public final class Symbols {
    private Symbols() {}

    /**
     * The name under the offset and what the outline knows about it.
     *
     * @param token the identifier token
     * @param name its text
     * @param definitions the entries of that name that are not this very token, the likeliest first
     * @param onDeclaration true if the token is itself the name of an entry
     */
    public record Target(Token token, String name, List<OutlineNode> definitions, boolean onDeclaration) {}

    /** True for a token that can be a name: an identifier or a type. */
    public static boolean isNameLike(Token token) {
        TokenType type = token.type();
        return type == TokenType.IDENTIFIER || type == TokenType.TYPE || type == TokenType.TYPE2
                || type == TokenType.TYPE3;
    }

    /** What is at the offset (or just before it), or null if it is not a name. */
    public static Target resolve(SyntaxDocument doc, int offset) {
        doc.readLock();
        try {
            Token token = offset >= 0 && offset <= doc.getLength() ? doc.getTokenAt(offset) : null;
            if ((token == null || !isNameLike(token)) && offset > 0 && offset <= doc.getLength()) {
                token = doc.getTokenAt(offset - 1);
            }
            if (token == null || !isNameLike(token) || token.end() > doc.getLength()) {
                return null;
            }
            String name = doc.getText(token.start(), token.length());
            Outline outline = doc.getOutline();
            if (!outline.supported()) {
                return new Target(token, name, List.of(), false);
            }
            List<OutlineNode> all = new ArrayList<>();
            boolean onDeclaration = collect(outline.roots(), name, token.start(), all);
            List<OutlineNode> scope = outline.pathAt(token.start());
            all.sort(Comparator.comparingInt((OutlineNode n) -> -scopeScore(n, outline, scope)));
            return new Target(token, name, List.copyOf(all), onDeclaration);
        } catch (BadLocationException ex) {
            return null;
        } finally {
            doc.readUnlock();
        }
    }

    /** Adds the entries named {@code name}, except the one declared at {@code except}; true if there was one. */
    private static boolean collect(List<OutlineNode> nodes, String name, int except, List<OutlineNode> into) {
        boolean found = false;
        for (OutlineNode node : nodes) {
            if (node.name().equals(name)) {
                if (node.nameStart() == except) {
                    found = true;
                } else {
                    into.add(node);
                }
            }
            found |= collect(node.children(), name, except, into);
        }
        return found;
    }

    /** How near the entry is to the scope: the depth of its parent when that parent contains the caret. */
    private static int scopeScore(OutlineNode node, Outline outline, List<OutlineNode> scope) {
        List<OutlineNode> own = outline.pathAt(node.nameStart());
        int shared = 0;
        // own ends with the node itself (or an entry that contains its name): compare the parents
        for (int i = 0; i < own.size() - 1 && i < scope.size() && own.get(i) == scope.get(i); i++) {
            shared++;
        }
        return shared;
    }

    /** The entries of the document's outline named {@code name}, in document order; empty if it has no outline. */
    public static List<OutlineNode> declarations(SyntaxDocument doc, String name) {
        doc.readLock();
        try {
            Outline outline = doc.getOutline();
            List<OutlineNode> all = new ArrayList<>();
            if (outline.supported()) {
                collect(outline.roots(), name, -1, all);
            }
            return all;
        } finally {
            doc.readUnlock();
        }
    }

    /** The offsets of the tokens that read {@code name}, in document order. */
    public static List<Integer> usages(SyntaxDocument doc, String name) {
        List<Integer> found = new ArrayList<>();
        doc.readLock();
        try {
            Iterator<Token> tokens = doc.getTokens(0, doc.getLength());
            while (tokens.hasNext()) {
                Token token = tokens.next();
                if (token.length() == name.length() && isNameLike(token)
                        && name.contentEquals(token.getText(doc))) {
                    found.add(token.start());
                }
            }
        } finally {
            doc.readUnlock();
        }
        return found;
    }
}
