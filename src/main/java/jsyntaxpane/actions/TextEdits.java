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
package jsyntaxpane.actions;

import java.util.Arrays;
import java.util.regex.Pattern;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Element;

/** Text clean-ups on plain strings (lines separated by \n), and a way to apply them to a document. */
public final class TextEdits {

    private static final Pattern TRAILING = Pattern.compile("[ \\t]+$", Pattern.MULTILINE);
    private static final Pattern LEADING = Pattern.compile("^[ \\t]+", Pattern.MULTILINE);

    private TextEdits() {
    }

    public static String trimTrailing(String text) {
        return TRAILING.matcher(text).replaceAll("");
    }

    /** The text ends with exactly one \n (an empty text stays empty). */
    public static String ensureFinalNewline(String text) {
        return text.isEmpty() || text.endsWith("\n") ? text : text + "\n";
    }

    /** Replaces every tab by spaces up to the next tab stop. */
    public static String tabsToSpaces(String text, int size) {
        if (text.indexOf('\t') < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        int col = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\t') {
                int n = size - col % size;
                out.append(" ".repeat(n));
                col += n;
            } else {
                out.append(c);
                col = c == '\n' ? 0 : col + 1;
            }
        }
        return out.toString();
    }

    /** Turns the leading spaces of each line into tabs (one per full tab stop); other spaces are left alone. */
    public static String spacesToTabs(String text, int size) {
        return LEADING.matcher(text).replaceAll(m -> {
            String ws = tabsToSpaces(m.group(), size);
            return "\t".repeat(ws.length() / size) + " ".repeat(ws.length() % size);
        });
    }

    public static String sortLines(String block) {
        boolean nl = block.endsWith("\n");
        String[] lines = (nl ? block.substring(0, block.length() - 1) : block).split("\n", -1);
        Arrays.sort(lines, String.CASE_INSENSITIVE_ORDER.thenComparing(java.util.Comparator.naturalOrder()));
        return String.join("\n", lines) + (nl ? "\n" : "");
    }

    /** Joins the lines of the block into one, collapsing the indentation of the lines that follow into one space. */
    public static String joinLines(String block) {
        boolean nl = block.endsWith("\n");
        String[] lines = (nl ? block.substring(0, block.length() - 1) : block).split("\n", -1);
        StringBuilder out = new StringBuilder(lines[0]);
        for (int i = 1; i < lines.length; i++) {
            String next = lines[i].strip();
            if (!next.isEmpty()) {
                if (!out.isEmpty() && !Character.isWhitespace(out.charAt(out.length() - 1))) {
                    out.append(' ');
                }
                out.append(next);
            }
        }
        return out + (nl ? "\n" : "");
    }

    /**
     * Removes trailing whitespace of every line and, if asked, adds the final newline, editing line by line from
     * the end so the caret and the undo history stay sensible. Meant for "on save".
     */
    public static void cleanUp(Document doc, boolean trim, boolean finalNewline) {
        try {
            if (trim) {
                Element root = doc.getDefaultRootElement();
                for (int i = root.getElementCount() - 1; i >= 0; i--) {
                    Element line = root.getElement(i);
                    int start = line.getStartOffset();
                    int end = Math.min(line.getEndOffset(), doc.getLength());
                    String text = doc.getText(start, end - start);
                    int len = text.endsWith("\n") ? text.length() - 1 : text.length();
                    int keep = len;
                    while (keep > 0 && (text.charAt(keep - 1) == ' ' || text.charAt(keep - 1) == '\t')) {
                        keep--;
                    }
                    if (keep < len) {
                        doc.remove(start + keep, len - keep);
                    }
                }
            }
            int n = doc.getLength();
            if (finalNewline && n > 0 && !doc.getText(n - 1, 1).equals("\n")) {
                doc.insertString(n, "\n", null);
            }
        } catch (BadLocationException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
