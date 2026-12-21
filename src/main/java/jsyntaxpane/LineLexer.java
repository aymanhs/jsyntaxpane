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

import java.util.function.Consumer;
import javax.swing.text.Segment;

/**
 * The simplest way to write an {@link IncrementalLexer} by hand, with whatever
 * technique you like (regular expressions, a hand-written scanner, another
 * library): lex one line at a time and carry what matters across lines in a
 * small state object.
 *
 * <p>A construct that spans lines, such as a block comment, is expressed by the
 * state: a line that opens a comment returns a state meaning "inside a comment",
 * and the next line starts from it. Tokens never span lines. After every line the
 * document may restart lexing there, so the state must capture <em>everything</em>
 * the next line needs, and must implement {@code equals} (a {@code Boolean}, an
 * {@code Integer}, an enum or a record all do).
 *
 * <pre>{@code
 * class MyLexer extends LineLexer {
 *     protected Object lexLine(CharSequence text, int start, int end, Object state, Consumer<Token> out) {
 *         boolean inComment = Boolean.TRUE.equals(state);
 *         // ... add Tokens with absolute offsets in text, for the characters in [start, end) ...
 *         return inComment;   // the state at the start of the next line
 *     }
 * }
 * }</pre>
 */
public abstract class LineLexer implements IncrementalLexer {

    /**
     * Lexes one line.
     *
     * @param text  the whole document text
     * @param start offset of the first character of the line
     * @param end   offset after the last character of the line, excluding the line terminator
     * @param state the state at the start of the line, {@link #initialState()} for the first line
     * @param out   receives the line's tokens, in order, with absolute offsets
     * @return the state at the start of the next line
     */
    protected abstract Object lexLine(CharSequence text, int start, int end, Object state, Consumer<Token> out);

    /**
     * The state at the start of the text. The default is {@code null}.
     */
    @Override
    public Object initialState() {
        return null;
    }

    /**
     * Called once after each {@link #lex} call, however it ends; override to
     * release per-run resources. The default does nothing.
     */
    protected void lexEnded() {
    }

    @Override
    public final void lex(Segment text, int from, Object state, LexSink sink) {
        lexText(text, from, state, sink);
    }

    final void lexText(CharSequence text, int from, Object state, LexSink sink) {
        try {
            lexLines(text, from, state, sink);
        } finally {
            lexEnded();
        }
    }

    private void lexLines(CharSequence text, int from, Object state, LexSink sink) {
        int length = text instanceof Segment segment ? segment.count : text.length();
        boolean[] go = {true};
        Consumer<Token> out = token -> go[0] = go[0] && sink.token(token);
        int start = from;
        while (go[0] && start < length) {
            int end = start;
            while (end < length && text.charAt(end) != '\n' && text.charAt(end) != '\r') {
                end++;
            }
            int next = end;
            if (next < length) {
                next += text.charAt(next) == '\r' && next + 1 < length && text.charAt(next + 1) == '\n' ? 2 : 1;
            }
            state = lexLine(text, start, end, state, out);
            if (!go[0]) {
                return;
            }
            sink.safePoint(next, state);
            start = next;
        }
    }
}
