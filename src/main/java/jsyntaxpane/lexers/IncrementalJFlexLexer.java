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

/**
 * Base class for JFlex lexers that can be restarted in the middle of a document,
 * so that {@link jsyntaxpane.SyntaxDocument} only re-lexes the part of the text
 * an edit can affect.
 *
 * <p>A lexer may extend this instead of {@link DefaultJFlexLexer} when, at every
 * token boundary where JFlex is in its initial state ({@code YYINITIAL}):
 * <ul>
 * <li>it keeps no state outside the JFlex lexical state, except what
 *     {@code hiddenState()} saves (nesting depth, "previous token" flags and
 *     indentation inside multi-line tokens must live in JFlex states); multi-line tokens must use a
 *     lexical state and the {@code startToken}, {@code extendToken} and
 *     {@code endToken} helpers;</li>
 * <li>no token depends on text arbitrarily far after it (no {@code ~"*&#47;"}
 *     "up to" rules; use a state, so an unterminated construct runs to the end
 *     of the text);</li>
 * <li>no rule uses {@code ^} (extend {@link LineStartJFlexLexer} if one does);
 *     state kept outside JFlex that matters at a token boundary is exposed with
 *     {@code hiddenState()} / {@code restoreHiddenState()};</li>
 * <li>look-ahead rules look at most a couple of lines ahead.</li>
 * </ul>
 * Whether this holds is checked by {@code IncrementalLexingTest}, which edits
 * documents at random and compares with a full lex; add the lexer there.
 */
public abstract class IncrementalJFlexLexer extends DefaultJFlexLexer {
    @Override
    protected final boolean supportsRestart() {
        return true;
    }
}
