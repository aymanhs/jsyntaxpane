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


import jsyntaxpane.Token;
import jsyntaxpane.TokenType;

%%

%public
%class PropertiesLexer
%extends LineStartJFlexLexer
%final
%unicode
%char
%type Token


%{
    /**
     * Create an empty lexer, yyrset will be called later to reset and assign
     * the reader
     */
    public PropertiesLexer() {
        super();
    }

    @Override
    public long yychar() {
        return yychar;
    }

    @Override
    protected void setAtLineStart(boolean atLineStart) { zzAtBOL = atLineStart; }
%}

WhiteSpace = [ \t\f]
LineTerminator = \r|\n|\r\n
InputCharacter = [^\r\n]
KeyCharacter = [^ \t\f\r\n:=\\] | \\[^\r\n]

%state CONTINUATION

%%

<YYINITIAL> 
{
        ^ {WhiteSpace}* [#!] {InputCharacter}* {LineTerminator}?
                                         { return token(TokenType.COMMENT); }
        ^ {WhiteSpace}* {KeyCharacter}+ {WhiteSpace}* [=:]
                                         { return token(TokenType.KEYWORD); }
        ^ {WhiteSpace}* {KeyCharacter}+  { return token(TokenType.KEYWORD); }
        \\ {LineTerminator}              { yybegin(CONTINUATION); }
        \\ [^\r\n]                      { }
        [^]             { }
}

<CONTINUATION> {
        \\ {LineTerminator}              { }
        \\ [^\r\n]                      { }
        {LineTerminator}                 { yybegin(YYINITIAL); }
        [^\n]                                { }
}

<<EOF>>                   { return null; }