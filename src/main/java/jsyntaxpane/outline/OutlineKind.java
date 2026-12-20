/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.outline;

import java.util.Locale;
import jsyntaxpane.Token;

/**
 * What an outline entry is. A lexer marks the name token of a declaration with {@code DEFINITION}, a group
 * bit ({@code CLASS}, {@code FUNCTION} or neither) and a detail number 1..15 in bits 4-7 of
 * {@link Token#symbolFlags()}; this enum is that coding. See docs/OUTLINE.md.
 */
public enum OutlineKind {
    CLASS(Token.SYMBOL_CLASS, 1), INTERFACE(Token.SYMBOL_CLASS, 2), ENUM(Token.SYMBOL_CLASS, 3),
    STRUCT(Token.SYMBOL_CLASS, 4), RECORD(Token.SYMBOL_CLASS, 5), TRAIT(Token.SYMBOL_CLASS, 6),
    MODULE(Token.SYMBOL_CLASS, 7), ANNOTATION(Token.SYMBOL_CLASS, 8), IMPL(Token.SYMBOL_CLASS, 9),

    FUNCTION(Token.SYMBOL_FUNCTION, 1), METHOD(Token.SYMBOL_FUNCTION, 2), CONSTRUCTOR(Token.SYMBOL_FUNCTION, 3),

    FIELD(0, 1), CONSTANT(0, 2), VARIABLE(0, 3), PROPERTY(0, 4), ENUM_CONSTANT(0, 5), HEADING(0, 6),
    SECTION(0, 7), KEY(0, 8), ALIAS(0, 9);

    private static final int GROUPS = Token.SYMBOL_CLASS | Token.SYMBOL_FUNCTION;
    private static final OutlineKind[][] BY_CODE = new OutlineKind[3][16];

    static {
        for (OutlineKind kind : values()) {
            BY_CODE[kind.group()][kind.detail] = kind;
        }
    }

    private final int coarse;
    private final int detail;

    OutlineKind(int coarse, int detail) {
        this.coarse = coarse;
        this.detail = detail;
    }

    private int group() {
        return coarse == Token.SYMBOL_CLASS ? 1 : coarse == Token.SYMBOL_FUNCTION ? 2 : 0;
    }

    /** The {@code symbolFlags} byte of a token that declares an entry of this kind. */
    public byte flags() {
        return (byte) (Token.SYMBOL_DEFINITION | coarse | detail << Token.OUTLINE_SHIFT);
    }

    /** True for kinds whose entries can have children (classes, interfaces, enums, ...). */
    public boolean container() {
        return coarse == Token.SYMBOL_CLASS;
    }

    /** True for kinds whose declaration can be followed by a body or an initializer in braces. */
    public boolean hasBody() {
        return coarse == Token.SYMBOL_CLASS || coarse == Token.SYMBOL_FUNCTION || this == FIELD;
    }

    /** The kind coded in {@code symbolFlags}, or null if they do not describe an outline entry. */
    public static OutlineKind of(byte symbolFlags) {
        int detail = (symbolFlags >> Token.OUTLINE_SHIFT) & 0xF;
        if (detail == 0 || (symbolFlags & Token.SYMBOL_DEFINITION) == 0) {
            return null;
        }
        int bits = symbolFlags & GROUPS;
        int group = bits == Token.SYMBOL_CLASS ? 1 : bits == Token.SYMBOL_FUNCTION ? 2 : 0;
        return BY_CODE[group][detail];
    }

    /** The name used in grammar files: lower case, with a hyphen for an underscore. */
    public String grammarName() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** The kind a grammar file names (see {@link #grammarName()}). */
    public static OutlineKind parse(String name) {
        for (OutlineKind kind : values()) {
            if (kind.grammarName().equals(name)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("Unknown outline kind: " + name);
    }
}
