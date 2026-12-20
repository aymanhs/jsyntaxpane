/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.fold;

/**
 * A region that can be folded. Lines are 0 based. Folding hides the lines {@code firstHidden} to
 * {@code lastHidden}; the header line stays and shows {@link #placeholder()} after its text.
 *
 * @param headerLine the line that stays visible
 * @param firstHidden the first hidden line, always headerLine + 1
 * @param lastHidden the last hidden line
 * @param kind what is folded
 * @param closer text of the last hidden line that is shown after the placeholder (like {@code "}"}), or ""
 */
public record Fold(int headerLine, int firstHidden, int lastHidden, Kind kind, String closer) {

    public enum Kind { BRACES, BRACKETS, COMMENT, IMPORTS, OUTLINE, INDENT }

    public Fold {
        if (firstHidden != headerLine + 1 || lastHidden < firstHidden) {
            throw new IllegalArgumentException("Invalid fold " + headerLine + ".." + lastHidden);
        }
    }

    /** What is drawn after the header line while folded. */
    public String placeholder() {
        return "…" + closer;
    }

    /** True if the other fold lies within this one's hidden lines or header. */
    public boolean encloses(Fold other) {
        return other.headerLine > headerLine && other.lastHidden <= lastHidden;
    }
}
