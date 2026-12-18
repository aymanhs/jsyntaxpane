/*
 * Copyright 2008 Ayman Al-Sairafi ayman.alsairafi@gmail.com
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License
 *       at http://www.apache.org/licenses/LICENSE-2.0
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package jsyntaxpane;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.text.BadLocationException;

/**
 * What a {@link CompletionProvider} is asked to complete: the document, the caret and the identifier prefix that
 * ends at the caret. Text only, nothing about how completions are displayed. When a candidate is chosen, the range
 * {@code [prefixStart, caret)} is replaced with its insert text.
 *
 * @param doc         the document (tokens are available through it)
 * @param caret       caret offset
 * @param prefixStart offset where the identifier prefix before the caret starts (== caret if there is none)
 */
public record CompletionContext(SyntaxDocument doc, int caret, int prefixStart) {

    private static final Pattern IDENT_BEFORE = Pattern.compile("[\\p{L}\\p{N}_$]*$");

    /** Builds a context at the given caret, scanning back over identifier characters on the same line. */
    public static CompletionContext at(SyntaxDocument doc, int caret) {
        int start = caret;
        try {
            int from = Math.max(0, caret - 128);
            String before = doc.getText(from, caret - from);
            int nl = before.lastIndexOf('\n');
            if (nl >= 0) {
                from += nl + 1;
                before = before.substring(nl + 1);
            }
            Matcher m = IDENT_BEFORE.matcher(before);
            if (m.find()) {
                start = from + m.start();
            }
        } catch (BadLocationException ex) {
            // keep an empty prefix
        }
        return new CompletionContext(doc, caret, start);
    }

    /** The identifier prefix typed so far, possibly empty. */
    public String prefix() {
        return textBetween(prefixStart, caret);
    }

    /** The whole document text. */
    public String text() {
        return textBetween(0, doc.getLength());
    }

    /** Up to {@code max} characters before the prefix on the current line (e.g. to detect a preceding '.'). */
    public String textBeforePrefix(int max) {
        int from = Math.max(0, prefixStart - max);
        String s = textBetween(from, prefixStart);
        int nl = s.lastIndexOf('\n');
        return nl >= 0 ? s.substring(nl + 1) : s;
    }

    private String textBetween(int from, int to) {
        try {
            return doc.getText(from, to - from);
        } catch (BadLocationException ex) {
            return "";
        }
    }
}
