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
%class JFlexLexer
%extends IncrementalJFlexLexer
%final
%unicode
%char
%type Token


%{
    /**
     * Create an empty lexer, yyrset will be called later to reset and assign
     * the reader
     */

    public JFlexLexer() {
        super();
    }

    @Override
    public long yychar() {
        return yychar;
    }
%}

/* main character classes */
LineTerminator = \r|\n|\r\n
InputCharacter = [^\r\n]

WhiteSpace = {LineTerminator} | [ \t\f]+

/* comments */
Comment = {TraditionalComment} | {EndOfLineComment} 

/* only the empty forms; other block comments use the BLOCK_COMMENT state so lexing never depends on text after the opening */
TraditionalComment = "/*" "*"+ "/"
EndOfLineComment = "//" {InputCharacter}* {LineTerminator}?

/* identifiers */
Identifier = [:jletter:][:jletterdigit:]*

/* integer literals */
DecIntegerLiteral = 0 | [1-9][0-9]*
DecLongLiteral    = {DecIntegerLiteral} [lL]

HexIntegerLiteral = 0 [xX] 0* {HexDigit} {1,8}
HexLongLiteral    = 0 [xX] 0* {HexDigit} {1,16} [lL]
HexDigit          = [0-9a-fA-F]

OctIntegerLiteral = 0+ [1-3]? {OctDigit} {1,15}
OctLongLiteral    = 0+ 1? {OctDigit} {1,21} [lL]
OctDigit          = [0-7]
    
/* floating point literals */        
FloatLiteral  = ({FLit1}|{FLit2}|{FLit3}) {Exponent}? [fF]
DoubleLiteral = ({FLit1}|{FLit2}|{FLit3}) {Exponent}?

FLit1    = [0-9]+ \. [0-9]* 
FLit2    = \. [0-9]+ 
FLit3    = [0-9]+ 
Exponent = [eE] [+-]? [0-9]+

/* string and character literals */
StringCharacter = [^\r\n\"\\]
SingleCharacter = [^\r\n\'\\]

%state STRING, CHARLITERAL, JDOC, JDOC_TAG, BLOCK_COMMENT
%%

<YYINITIAL> {

  /* keywords */
  "abstract"                     |
  "boolean"                      |
  "break"                        |
  "byte"                         |
  "case"                         |
  "catch"                        |
  "char"                         |
  "class"                        |
  "const"                        |
  "continue"                     |
  "do"                           |
  "double"                       |
  "enum"                         |
  "else"                         |
  "extends"                      |
  "final"                        |
  "finally"                      |
  "float"                        |
  "for"                          |
  "default"                      |
  "implements"                   |
  "import"                       |
  "instanceof"                   |
  "int"                          |
  "interface"                    |
  "long"                         |
  "native"                       |
  "new"                          |
  "goto"                         |
  "if"                           |
  "public"                       |
  "short"                        |
  "super"                        |
  "switch"                       |
  "synchronized"                 |
  "package"                      |
  "private"                      |
  "protected"                    |
  "transient"                    |
  "return"                       |
  "void"                         |
  "static"                       |
  "while"                        |
  "this"                         |
  "throw"                        |
  "throws"                       |
  "try"                          |
  "volatile"                     |
  "strictfp"                     |
  "true"                         |
  "false"                        |
  "null"                         { return token(TokenType.KEYWORD); }

  /* JFlex special types */
  "<<EOF>>"                      |
  "[:jletter:]"                  |
  "[:jletterdigit:]"             |
  "[:letter:]"                   |
  "[:digit:]"                    |
  "[:uppercase:]"                |
  "[:lowercase:]"                |
  \\[pP] "{" [a-zA-Z0-9_=-]+ "}" |
  "<" [a-zA-Z][a-zA-Z0-9_]* ">"  { return token(TokenType.TYPE2); }

  /* JFlex Specials */
  "%%"                           |
  "%{"                           |
  "%}"                           |
  "%class"                       |
  "%implements"                  |
  "%extends"                     |
  "%public"                      |
  "%final"                       |
  "%abstract"                    |
  "%apiprivate"                  |
  "%init{"                       |
  "%init}"                       |
  "%initthrow{"                  |
  "%initthrow}"                  |
  "%initthrow"                   |
  "%ctorarg"                     |
  "%scanerror"                   |
  "%buffer"                      |
  "%token_size_limit"            |
  "%include"                     |
  "%function"                    |
  "%integer"                     |
  "%int"                         |
  "%intwrap"                     |
  "%yylexthrow{"                 |
  "%yylexthrow}"                 |
  "%yylexthrow"                  |
  "%eofval{"                     |
  "%eofval}"                     |
  "%eof{"                        |
  "%eof}"                        |
  "%eofthrow{"                   |
  "%eofthrow}"                   |
  "%eofthrow"                    |
  "%eofclose"                    |
  "%debug"                       |
  "%standalone"                  |
  "%cup"                         |
  "%cupsym"                      |
  "%cupdebug"                    |
  "%byacc"                       |
  "%switch"                      |
  "%table"                       |
  "%pack"                        |
  "%7bit"                        |
  "%8bit"                        |
  "%full"                        |
  "%unicode"                     |
  "%16bit"                       |
  "%caseless"                    |
  "%ignorecase"                  |
  "%char"                        |
  "%line"                        |
  "%column"                      |
  "%notunix"                     |
  "%yyeof"                       |
  "%s"                           |
  "%state"                       |
  "%x"                           |
  "%xstate"                      |
  "%type"                        { return token(TokenType.KEYWORD2); }


  /* Java Built in types and wrappers */
  "Boolean"                      |
  "Byte"                         |
  "Double"                       |
  "Float"                        |
  "Integer"                      |
  "Object"                       |
  "Short"                        |
  "String"                       { return token(TokenType.TYPE); }
  
  /* operators */

  "("                            |
  ")"                            |
  "{"                            | 
  "}"                            | 
  "["                            | 
  "]"                            | 
  ";"                            | 
  ","                            | 
  "."                            | 
  "="                            | 
  ">"                            | 
  "<"                            |
  "!"                            | 
  "~"                            | 
  "?"                            | 
  ":"                            | 
  "=="                           | 
  "<="                           | 
  ">="                           | 
  "!="                           | 
  "&&"                           | 
  "||"                           | 
  "++"                           | 
  "--"                           | 
  "+"                            | 
  "-"                            | 
  "*"                            | 
  "/"                            | 
  "&"                            | 
  "|"                            | 
  "^"                            | 
  "%"                            | 
  "<<"                           | 
  ">>"                           | 
  ">>>"                          | 
  "+="                           | 
  "-="                           | 
  "*="                           | 
  "/="                           | 
  "&="                           | 
  "|="                           | 
  "^="                           | 
  "%="                           | 
  "<<="                          | 
  ">>="                          | 
  ">>>="                         { return token(TokenType.OPERATOR); } 
  
  /* string literal */
  \"                             {  
                                    startToken(STRING, 1); 
                                 }

  /* character literal */
  \'                             {  
                                    startToken(CHARLITERAL, 1); 
                                 }

  /* numeric literals */

  {DecIntegerLiteral}            |
  {DecLongLiteral}               |
  
  {HexIntegerLiteral}            |
  {HexLongLiteral}               |
 
  {OctIntegerLiteral}            |
  {OctLongLiteral}               |
  
  {FloatLiteral}                 |
  {DoubleLiteral}                |
  {DoubleLiteral}[dD]            { return token(TokenType.NUMBER); }
  
  // JavaDoc comments need a state so that we can highlight the @ controls
  "/**"                          {  
                                    startToken(JDOC, 3); 
                                 }

  /* comments */
  "/*"                           {
                                    startToken(BLOCK_COMMENT, 2);
                                 }

  {Comment}                      { return token(TokenType.COMMENT); }

  /* whitespace */
  {WhiteSpace}                   { }

  /* identifiers */ 
  {Identifier}                   { return token(TokenType.IDENTIFIER); }
}


<STRING> {
  \"                             { 
                                     yybegin(YYINITIAL); 
                                     // length also includes the trailing quote
                                     return token(TokenType.STRING, tokenStart, tokenLength + 1);
                                 }
  
  {StringCharacter}+             { extendToken(); }

  \\[0-3]?{OctDigit}?{OctDigit}  { extendToken(); }
  
  /* escape sequences */

  \\[^\n]                            { tokenLength += 2; }
  {LineTerminator}               { yybegin(YYINITIAL);  }
}

<CHARLITERAL> {
  \'                             { 
                                     yybegin(YYINITIAL); 
                                     // length also includes the trailing quote
                                     return token(TokenType.STRING, tokenStart, tokenLength + 1);
                                 }
  
  {SingleCharacter}+             { extendToken(); }
  
  /* escape sequences */

  \\[^\n]                            { tokenLength += 2; }
  {LineTerminator}               { yybegin(YYINITIAL);  }
}

<BLOCK_COMMENT> {
  "*/"                           {
                                     yybegin(YYINITIAL);
                                     return token(TokenType.COMMENT, tokenStart, tokenLength + 2);
                                 }
  [^*]+                          { extendToken(); }
  "*"                            { tokenLength++; }
  <<EOF>>                        {
                                     return endTokenBefore(TokenType.COMMENT);
                                 }
}

<JDOC> {
  "*/"                           { 
                                     yybegin(YYINITIAL); 
                                     return token(TokenType.COMMENT, tokenStart, tokenLength + 2);
                                 }

  "@"                            {   
                                     return splitToken(TokenType.COMMENT, JDOC_TAG, 1);
                                 }

  [^]                           { tokenLength ++; }

}

<JDOC_TAG> {
  ([:letter:])+ ":"?             { extendToken(); }

  "*/"                           { 
                                     yybegin(YYINITIAL); 
                                     return token(TokenType.COMMENT, tokenStart, tokenLength + 2);
                                 }

  [^]                           {   
                                     return splitToken(TokenType.COMMENT2, JDOC, 1);
                                 }
}


/* error fallback */
[^]                             {  }
<<EOF>>                          { return null; }

