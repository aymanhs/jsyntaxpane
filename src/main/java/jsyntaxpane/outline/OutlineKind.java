/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.outline;

import java.util.Locale;

/** What an outline entry is; grammar files name the kinds in lower case (see docs/OUTLINE.md). */
public enum OutlineKind {
    CLASS(Group.TYPE), INTERFACE(Group.TYPE), ENUM(Group.TYPE), STRUCT(Group.TYPE), RECORD(Group.TYPE),
    TRAIT(Group.TYPE), MODULE(Group.TYPE), ANNOTATION(Group.TYPE), IMPL(Group.TYPE),

    FUNCTION(Group.FUNCTION), METHOD(Group.FUNCTION), CONSTRUCTOR(Group.FUNCTION),

    FIELD(Group.DATA), CONSTANT(Group.DATA), VARIABLE(Group.DATA), PROPERTY(Group.DATA),
    ENUM_CONSTANT(Group.DATA), HEADING(Group.DATA), SECTION(Group.DATA), KEY(Group.DATA), ALIAS(Group.DATA);

    private enum Group { TYPE, FUNCTION, DATA }

    private final Group group;

    OutlineKind(Group group) {
        this.group = group;
    }

    /** True for kinds whose entries can have children (classes, interfaces, enums, ...). */
    public boolean container() {
        return group == Group.TYPE;
    }

    /** True for functions, methods and constructors. */
    public boolean function() {
        return group == Group.FUNCTION;
    }

    /** True for kinds whose declaration can be followed by a body or an initializer in braces. */
    public boolean hasBody() {
        return group != Group.DATA || this == FIELD;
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
