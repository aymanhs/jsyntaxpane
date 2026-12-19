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

import java.util.List;
import javax.swing.text.Segment;

/**
 * An optional extension of {@link Lexer} that lets a {@link SyntaxDocument}
 * re-lex only the part of the text an edit can affect.
 *
 * <p>Nothing needs to implement this: a plain {@link Lexer} keeps working and the
 * whole text is lexed after every edit. Implementing it is purely a performance
 * option for large documents, and it is invisible to users of the library.
 *
 * <p>The contract is built on <em>safe points</em>. A safe point is a text offset
 * that falls between two tokens, together with a <em>state</em> object that
 * captures everything the lexer needs to continue from there: lexing from that
 * offset with that state must produce exactly the tokens a lex from the start of
 * the text would have produced after the offset. A lexer with state that cannot
 * be captured (nesting depth, previous-token context, ...) reports a safe point
 * only at moments when that state is empty, or none at all.
 *
 * <p>After an edit the document restarts at an earlier safe point, lexes through
 * the changed text, and stops as soon as the lexer reports a safe point with the
 * same state at the same (shifted) position as before the edit; the remaining
 * tokens are reused. Safe-point states are compared with {@link Object#equals},
 * so they must implement it.
 *
 * <p>You rarely need to implement this directly: extend {@link LineLexer} for a
 * hand-written lexer, or {@link jsyntaxpane.lexers.IncrementalJFlexLexer} for a
 * JFlex one.
 */
public interface IncrementalLexer extends Lexer {

    /**
     * Receives the output of {@link #lex}.
     */
    interface LexSink {
        /**
         * Called for each token, in order, with absolute offsets.
         *
         * @return false to stop lexing
         */
        boolean token(Token token);

        /**
         * Called between tokens when the lexer could be restarted at the given
         * offset. A safe point is reported after the tokens that end at or before
         * it.
         */
        void safePoint(int offset, Object state);

        /**
         * Whether lexing should continue after the most recently reported safe
         * point. Implementations that support this can stop without consuming
         * the next token.
         */
        default boolean continueLexing() {
            return true;
        }
    }

    /**
     * The state at the start of the text.
     */
    Object initialState();

    /**
     * Lexes {@code text} from {@code from} to the end, starting in {@code state}
     * (either {@link #initialState()} with {@code from == 0}, or a state and offset
     * reported earlier as a safe point). Token offsets are absolute positions in
     * {@code text}.
     *
     * @param text  the complete document text
     * @param from  where to start lexing
     * @param state the state at {@code from}
     * @param sink  receives tokens and safe points, and may stop the lexing
     */
    void lex(Segment text, int from, Object state, LexSink sink);

    /**
     * Whether this lexer reports usable safe points. A lexer that does not is
     * treated as a plain {@link Lexer}.
     */
    default boolean isIncremental() {
        return true;
    }

    /**
     * Lexes the whole text. Implemented with {@link #lex}, so an implementation
     * normally only has to provide {@link #initialState()} and {@code lex}.
     */
    @Override
    default void parse(Segment segment, int ofst, List<Token> tokens) {
        lex(segment, 0, initialState(), new LexSink() {
            @Override
            public boolean token(Token token) {
                tokens.add(ofst == 0 ? token
                        : new Token(token.type(), token.start() + ofst, token.length(), token.pairValue(),
                                token.kind(), token.symbolFlags()));
                return true;
            }

            @Override
            public void safePoint(int offset, Object state) {
            }
        });
    }
}
