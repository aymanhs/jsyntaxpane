/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

/**
 * What counts as an identifier character for {@code word}, {@code words} and their boundaries:
 * Unicode letters, digits and combining marks, {@code _}, and the grammar's extra characters
 * (its {@code identchars}, such as {@code $} for Java or {@code -} for Lisp-like languages).
 */
final class IdChars {
    static final IdChars DEFAULT = new IdChars("");

    private final String extra;

    IdChars(String extra) {
        this.extra = extra;
    }

    IdChars plus(String more) {
        if (more.isEmpty()) {
            return this;
        }
        StringBuilder all = new StringBuilder(extra);
        more.codePoints().filter(cp -> extra.indexOf(cp) < 0).forEach(all::appendCodePoint);
        return new IdChars(all.toString());
    }

    boolean start(int cp) {
        return cp == '_' || Character.isUnicodeIdentifierStart(cp) || extra.indexOf(cp) >= 0;
    }

    boolean part(int cp) {
        return cp == '_' || Character.isUnicodeIdentifierPart(cp) && !Character.isIdentifierIgnorable(cp)
                || extra.indexOf(cp) >= 0;
    }

    /** A regex character class of the characters that may start an identifier. */
    String startClass() {
        return "[\\p{L}\\p{Nl}_" + escaped() + "]";
    }

    /** A regex character class of the characters that may continue an identifier. */
    String partClass() {
        return "[\\p{L}\\p{Nl}\\p{Nd}\\p{M}\\p{Pc}" + escaped() + "]";
    }

    private String escaped() {
        StringBuilder out = new StringBuilder();
        extra.codePoints().forEach(cp -> {
            if (cp < 128 && !Character.isLetterOrDigit(cp)) {
                out.append('\\');
            }
            out.appendCodePoint(cp);
        });
        return out.toString();
    }

    boolean isWord(String word) {
        return !word.isEmpty() && start(word.codePointAt(0)) && word.codePoints().allMatch(this::part);
    }
}
