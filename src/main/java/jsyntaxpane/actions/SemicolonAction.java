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

import java.awt.event.ActionEvent;
import java.util.Iterator;
import java.util.Set;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;

/**
 * For C-like languages: adds a {@code ;} after the last code on the caret's line, if the statement needs one. The
 * caret may be anywhere on the line; a trailing comment stays after the {@code ;}, and the caret ends up after it.
 *
 * <p>Nothing is added to a blank or comment-only line, when the line already ends with {@code ; { } , ( [ :} or
 * an operator (it continues on the next line), after the header of a block ({@code if (x)}, {@code for (...)},
 * {@code else}...), or when the next line starts with {@code {}. These are heuristics, not a parser.
 */
public class SemicolonAction extends DefaultSyntaxAction {

    private static final String OPEN_ENDINGS = ";{},([:=+-*/%&|^<>!?.\\@";
    private static final Set<String> BLOCK_KEYWORDS = Set.of("if", "for", "while", "switch", "catch", "synchronized",
            "try", "else", "finally", "do", "default", "class", "interface", "enum", "namespace", "struct", "function");

    public SemicolonAction() {
        super("insert-semicolon");
    }

    @Override
    public void actionPerformed(JTextComponent target, SyntaxDocument sdoc, int dot, ActionEvent e) {
        if (sdoc == null) {
            return;
        }
        try {
            Element line = sdoc.getParagraphElement(dot);
            int start = line.getStartOffset();
            int end = Math.min(line.getEndOffset(), sdoc.getLength());
            int codeEnd = lastCodeEnd(sdoc, start, end);
            if (codeEnd < 0) {
                return;
            }
            String code = sdoc.getText(start, codeEnd - start).strip();
            if (needsSemicolon(code, nextLine(sdoc, line))) {
                sdoc.insertString(codeEnd, ";", null);
                target.setCaretPosition(codeEnd + 1);
            }
        } catch (BadLocationException ex) {
            // nothing to do
        }
    }

    /** End offset of the last token on the line that is not whitespace or a comment, or -1. */
    private static int lastCodeEnd(SyntaxDocument sdoc, int start, int end) throws BadLocationException {
        int last = -1;
        for (Iterator<Token> it = sdoc.getTokens(start, end); it.hasNext();) {
            Token t = it.next();
            if (t.type() == TokenType.COMMENT || t.type() == TokenType.COMMENT2 || t.end() > end || t.start() < start) {
                continue;
            }
            if (!sdoc.getText(t.start(), t.length()).isBlank()) {
                last = Math.max(last, t.end());
            }
        }
        return last;
    }

    private static String nextLine(SyntaxDocument sdoc, Element line) throws BadLocationException {
        for (int offs = line.getEndOffset(); offs < sdoc.getLength();) {
            Element next = sdoc.getParagraphElement(offs);
            String text = sdoc.getText(next.getStartOffset(), Math.min(next.getEndOffset(), sdoc.getLength()) - next.getStartOffset()).strip();
            if (!text.isEmpty()) {
                return text;
            }
            offs = next.getEndOffset();
        }
        return "";
    }

    /** The heuristics; {@code code} is the line without its trailing comment, stripped. */
    static boolean needsSemicolon(String code, String nextLine) {
        if (code.isEmpty() || code.startsWith("#") || code.startsWith("@") || nextLine.startsWith("{")) {
            return false;
        }
        char last = code.charAt(code.length() - 1);
        boolean incdec = code.endsWith("++") || code.endsWith("--");
        if (OPEN_ENDINGS.indexOf(last) >= 0 && !incdec) {
            return false;
        }
        String head = code.startsWith("}") ? code.substring(1).strip() : code;
        String word = head.split("[^\\w]", 2)[0];
        if (code.startsWith("}") && word.equals("while")) {
            return true;                       // end of do { } while (...)
        }
        if (BLOCK_KEYWORDS.contains(word)) {
            // a block header: "if (x)", "else", "class Foo"; but "else x = 1" or "if (x) return y" are statements
            boolean header = last == ')' || head.equals(word) || Set.of("class", "interface", "enum", "namespace",
                    "struct", "function").contains(word);
            return !header;
        }
        return true;
    }
}
