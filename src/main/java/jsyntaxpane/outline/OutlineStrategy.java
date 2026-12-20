/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.outline;

import java.util.Locale;

/** How the outline of a document is nested; see docs/OUTLINE.md. {@code NONE}: the language has no outline. */
public enum OutlineStrategy {
    NONE, BRACES, INDENT, LEVELS, FLAT;

    /** The strategy named in a grammar header ({@code braces}, {@code indent}, {@code levels}, {@code flat}). */
    public static OutlineStrategy parse(String name) {
        for (OutlineStrategy strategy : values()) {
            if (strategy != NONE && strategy.name().toLowerCase(Locale.ROOT).equals(name)) {
                return strategy;
            }
        }
        throw new IllegalArgumentException("Unknown outline strategy: " + name + ", expected braces, indent, levels or flat");
    }
}
