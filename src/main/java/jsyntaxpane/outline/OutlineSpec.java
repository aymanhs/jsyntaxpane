/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.outline;

import java.util.List;
import java.util.regex.Pattern;
import jsyntaxpane.TokenType;

/**
 * What a grammar says about its outline: how entries nest and how declarations are recognized in the token
 * stream (see docs/OUTLINE.md). It is plain data read from the {@code outline} block of a grammar header.
 *
 * @param strategy how entries nest
 * @param ignoreCase true if keywords are compared ignoring case
 * @param rules the declarations, tried in order
 * @param member how declarations without a keyword (methods and fields) are found, or null for none
 * @param skipLines lines matching this are not code (C preprocessor lines), or null
 * @param ignoreNames names matching this are never members (C macro calls), or null
 * @param ignoreStatements words that start a statement that declares no member ({@code package}, {@code typedef})
 */
public record OutlineSpec(OutlineStrategy strategy, boolean ignoreCase, List<Rule> rules, Member member,
        Pattern skipLines, Pattern ignoreNames, List<String> ignoreStatements, Locals locals) {

    /**
     * A declaration found from one token.
     *
     * @param kind what it declares
     * @param words for a keyword rule, the keyword texts; the name is the next identifier
     * @param type for a token rule, the token type; the name is in the token itself
     * @param pattern for a token rule, matched against the token text: the name and level are groups of it
     * @param when matched against the text after the token (a keyword rule needs more than the keyword)
     * @param after the token before must be one of these words
     * @param level for a token rule, the group whose length is the level of a {@code levels} outline, or 0
     * @param name for a token rule, the group that is the name (0 is the whole text)
     */
    public record Rule(OutlineKind kind, List<String> words, TokenType type, Pattern pattern, Pattern when,
            List<String> after, int level, int name) {}

    /**
     * Declarations found by the shape of the statement: the name before the first {@code (} is a function,
     * the name before the first {@code =} or the {@code ;} is a field.
     *
     * @param functions find functions
     * @param fields find fields
     * @param body a function counts only if a {@code {} follows its parameters (a call is not a declaration)
     */
    public record Member(boolean functions, boolean fields, boolean body) {}

    /**
     * How local names are declared, for {@link Scopes}: the name right after one of the {@code after} words
     * ({@code var x}), the names before one of the {@code before} texts ({@code a, b := f()}), and with
     * {@code typed} the name of {@code Type name} when a {@code = ; , ) :} follows.
     */
    public record Locals(List<String> after, List<String> before, boolean typed) {
        public Locals {
            after = List.copyOf(after);
            before = List.copyOf(before);
        }
    }

    public OutlineSpec {
        rules = List.copyOf(rules);
        ignoreStatements = List.copyOf(ignoreStatements);
    }
}
