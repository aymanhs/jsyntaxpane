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
package jsyntaxpane.lexers;

import jsyntaxpane.IncrementalLexer;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;
import java.io.CharArrayReader;
import java.io.IOException;
import java.io.Reader;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.text.Segment;

/**
 * This is a default, and abstract implementation of a Lexer using JFLex
 * with some utility methods that Lexers can implement.
 *
 * @author Ayman Al-Sairafi
 */
public abstract class DefaultJFlexLexer implements IncrementalLexer {

    /** The only state this class reports: JFlex's initial lexical state, with no pending token. */
    private static final Integer INITIAL = 0;

    protected int tokenStart;
    protected int tokenLength;
    protected int offset;

    /** Pair values for the paired operators, so that matching tokens can be found. */
    protected static final byte PARAN   = 1;
    protected static final byte BRACKET = 2;
    protected static final byte CURLY   = 3;

    /*
     * Multi-line tokens (block comments, strings, ...) are lexed in a JFlex state
     * of their own while tokenStart and tokenLength accumulate the token. The four
     * helpers below are the only things that should touch them. The lexer is only
     * ever restartable between such tokens, where this state is unused.
     */

    /**
     * Begins a multi-line token at the current match and switches to {@code state}.
     */
    protected final void startToken(int state) {
        startToken(state, yylength());
    }

    /**
     * Begins a multi-line token at the current match, of which only the first
     * {@code length} characters belong to the token, and switches to {@code state}.
     */
    protected final void startToken(int state, int length) {
        tokenStart = matchStart();
        tokenLength = length;
        yybegin(state);
    }

    /**
     * Ends the multi-line token accumulated so far, <em>excluding</em> the current
     * match, returns it, and immediately begins a new multi-line token of
     * {@code newLength} characters at the current match in {@code state}. Used to
     * cut a token in two, for example a comment at a tag inside it.
     */
    protected final Token splitToken(TokenType type, int state, int newLength) {
        Token ended = token(type, tokenStart, tokenLength);
        startToken(state, newLength);
        return ended;
    }

    /**
     * Adds the current match to the multi-line token being accumulated.
     */
    protected final void extendToken() {
        tokenLength += yylength();
    }

    /**
     * Ends the multi-line token <em>including</em> the current match (for example
     * the closing quote), and returns to the initial state.
     */
    protected final Token endToken(TokenType type) {
        yybegin(0);
        return token(type, tokenStart, tokenLength + yylength());
    }

    /**
     * Ends the multi-line token <em>before</em> the current match (for example at
     * the end of the input, or at a line break that terminates it), and returns to
     * the initial state.
     */
    protected final Token endTokenBefore(TokenType type) {
        yybegin(0);
        return token(type, tokenStart, tokenLength);
    }

    /**
     * Helper method to create and return a new Token from of TokenType
     * tokenStart and tokenLength will be modified to the newStart and
     * newLength params
     */
    protected Token token(TokenType type, int tStart, int tLength,
            int newStart, int newLength) {
        tokenStart = newStart;
        tokenLength = newLength;
        return new Token(type, tStart + offset, tLength);
    }

    /**
     * Create and return a Token of given type from start with length
     * offset is added to start
     */
    protected Token token(TokenType type, int start, int length) {
        return new Token(type, start + offset, length);
    }

    /**
     * Create and return a Token of given type.  start is obtained from {@link DefaultJFlexLexer#matchStart()}
     * and length from {@link DefaultJFlexLexer#yylength()}
     * offset is added to start
     */
    protected Token token(TokenType type) {
        return new Token(type, matchStart() + offset, yylength());
    }

    /**
     * Create and return a Token of given type and pairValue.
     * start is obtained from {@link DefaultJFlexLexer#matchStart()}
     * and length from {@link DefaultJFlexLexer#yylength()}
     * offset is added to start
     */
    protected Token token(TokenType type, int pairValue) {
        return new Token(type, matchStart() + offset, yylength(), (byte) pairValue);
    }

    /**
     * Creates a token for the current match with a pair value, kind and symbol hints.
     */
    protected Token token(TokenType type, int pairValue, short kind, byte symbolFlags) {
        return new Token(type, matchStart() + offset, yylength(), (byte) pairValue, kind, symbolFlags);
    }

    /**
     * The DefaultJFlexLexer simply calls the yylex method of a JFlex compatible
     * Lexer and adds the tokens obtained to the list.
     */
    @Override
    public void parse(Segment segment, int ofst, List<Token> tokens) {
        lex(segment, 0, INITIAL, new LexSink() {
            @Override
            public boolean token(Token token) {
                tokens.add(ofst == 0 ? token
                        : new Token(token.type(), token.start() + ofst, token.length(), token.pairValue(),
                                token.kind(), token.symbolFlags()));
                return true;
            }

            @Override
            public void safePoint(int at, Object state) {
            }
        });
    }

    @Override
    public Object initialState() {
        return INITIAL;
    }

    /**
     * Whether this lexer can be restarted at any token boundary where JFlex is
     * back in its initial lexical state. Rather than overriding this, make the
     * lexer extend {@link IncrementalJFlexLexer}, which documents the conditions.
     */
    protected boolean supportsRestart() {
        return false;
    }

    @Override
    public boolean isIncremental() {
        return supportsRestart();
    }

    /**
     * Whether rules use {@code ^}. JFlex then needs to know, on a restart, whether
     * the restart offset is at the start of a line, and safe points record it.
     * See {@link LineStartJFlexLexer}.
     */
    protected boolean usesLineStart() {
        return false;
    }

    /**
     * State the lexer keeps outside JFlex that affects later tokens (for example
     * "a '/' here starts a regex"), as a non-negative int, 0 meaning the state at
     * the start of a text. It is recorded with every safe point and passed to
     * {@link #restoreHiddenState} when a lexing run restarts there.
     */
    protected int hiddenState() {
        return 0;
    }

    /** Restores what {@link #hiddenState()} returned; also called with 0 at the start of a text. */
    protected void restoreHiddenState(int hidden) {
    }

    /** Tells JFlex whether the next match starts a line ({@code zzAtBOL}). */
    protected void setAtLineStart(boolean atLineStart) {
    }

    /** True if JFlex would consider {@code at} the beginning of a line. */
    private static boolean isLineStart(Segment segment, int at) {
        if (at <= 0) {
            return true;
        }
        char[] a = segment.array;
        int base = segment.offset;
        return switch (a[base + at - 1]) {
            case '\n', '\u000B', '\u000C', '\u0085', '\u2028', '\u2029' -> true;
            case '\r' -> at < segment.count && a[base + at] != '\n';
            default -> false;
        };
    }

    @Override
    public void lex(Segment segment, int from, Object state, LexSink sink) {
        boolean restartable = supportsRestart();
        try {
            yyreset(new CharArrayReader(segment.array, segment.offset + from, segment.count - from));
            this.offset = from;
            int saved = state instanceof Integer i ? i : 0;
            restoreHiddenState(saved >> 1);
            if (usesLineStart() && from > 0) {
                setAtLineStart(isLineStart(segment, from));
            }
            for (Token t = yylex(); t != null; t = yylex()) {
                if (!sink.token(t)) {
                    return;
                }
                if (restartable && yystate() == 0) {
                    int at = from + matchStart() + yylength();
                    int midLine = usesLineStart() && !isLineStart(segment, at) ? 1 : 0;
                    sink.safePoint(at, (hiddenState() << 1) | midLine);
                    if (!sink.continueLexing()) {
                        return;
                    }
                }
            }
        } catch (IOException ex) {
            Logger.getLogger(DefaultJFlexLexer.class.getName()).log(Level.SEVERE, null, ex);
        }
    }

    /**
     * This will be called to reset the the lexer.
     * This is created automatically by JFlex.
     */
    public abstract void yyreset(Reader reader);

    /**
     * This is called to return the next Token from the Input Reader
     * @return next token, or null if no more tokens.
     * @throws java.io.IOException
     */
    public abstract Token yylex() throws java.io.IOException;

    /**
     * Returns the character at position <tt>pos</tt> from the
     * matched text.
     *
     * It is equivalent to yytext().charAt(pos), but faster
     *
     * @param pos the position of the character to fetch.
     *            A value from 0 to yylength()-1.
     *
     * @return the character at position pos
     */
    public abstract char yycharat(int pos);

    /**
     * Returns the length of the matched text region.
     * This method is automatically implemented by JFlex lexers
     */
    public abstract int yylength();

    /**
     * Enters a lexical state. Implemented by JFlex.
     */
    public abstract void yybegin(int state);

    /**
     * Returns the current lexical state. Implemented by JFlex.
     */
    public abstract int yystate();

    /**
     * Returns the text matched by the current regular expression.
     * This method is automatically implemented by JFlex lexers
     */
    public abstract String yytext();

    /**
     * Return the char number from beginning of input stream.
     * This is NOT implemented by JFlex, so the code must be
     * added to create this and return the private yychar field:
     * {@code public long yychar() { return yychar; }}
     */
    public abstract long yychar();

    /**
     * The start of the current match as a document offset (relative to this lex;
     * {@link #token} adds the offset of a restart).
     */
    protected final int matchStart() {
        return (int) yychar();
    }
}
