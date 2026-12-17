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
 *
 * --
 *
 * The original .flex file is full of errors. With my inexisting JFlex
 * knowledge, I try to fix the problems based on the Scala Language
 * Specification (SLS) v2.9 (published draft May 24, 2011). (H. H. Rutz)
 */

package jsyntaxpane.lexers;

import jsyntaxpane.Token;
import jsyntaxpane.TokenType;

%%

%public
%class ScalaLexer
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

    public ScalaLexer() {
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

/* plain comment added by HHR as a quick work-around for embedding non-highlighted text portions */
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
Digits = [0-9] ([0-9_]* [0-9])?
ModernNumber = (0[xX] [0-9a-fA-F] ([0-9a-fA-F_]* [0-9a-fA-F])? | {Digits}) [lL]? |
               ({Digits} "." {Digits}? | "." {Digits}) ([eE] [+-]? {Digits})? [fFdD]? |
               {Digits} [eE] [+-]? {Digits} [fFdD]?

/* string and character literals */
StringCharacter = [^\r\n\"\\]
SingleCharacter = [^\r\n\'\\]

%state STRING, MULTILINE_STRING, CHARLITERAL, JDOC, JDOC_TAG, BLOCK_COMMENT, PLAIN_COMMENT
%%

<YYINITIAL> {

  "@" {Identifier} ("." {Identifier})*  { return token(TokenType.ANNOTATION); }

  ("enum"|"given"|"extension"|"opaque"|"inline") / [ \t]+ {Identifier}
                                 { return token(TokenType.KEYWORD); }
  "extension" / [ \t]+ "("       { return token(TokenType.KEYWORD); }
  /* keywords, SLS 1.1 */
  "abstract"       |
  "case"           |
  "catch"          |
  "class"          |
  "def"            |
  "do"             |
  "else"           |
  "extends"        |
  "false"          |
  "final"          |
  "finally"        |
  "for"            |
  "forSome"        |
  "if"             |
  "implicit"       |
  "import"         |
  "lazy"           |
  "macro"          |
  "match"          |
  "new"            |
  "null"           |
  "object"         |
  "override"       |
  "package"        |
  "private"        |
  "protected"      |
  "return"         |
  "sealed"         |
  "super"          |
  "this"           |
  "throw"          |
  "trait"          |
  "try"            |
  "true"           |
  "type"           |
  "val"            |
  "var"            |
  "while"          |
  "with"           |
  "yield"          { return token(TokenType.KEYWORD); }

/* "_" ":" "=" "=>" "<-" "<:" "<%" ">:" "#" "@" */

  /* Java Built in types and wrappers XXX Wrong -- doesn't make sense to add a list */
  "Unit"                         |
  "Boolean"                      |
  "Byte"                         |
  "Char"                         |
  "Short"                        |
  "Int"                          |
  "Long"                         |
  "Float"                        |
  "Double"                       |
  "Any"                          |
  "AnyRef"                       |
  "String"                       { return token(TokenType.TYPE); }

  /* Some Scala predefines */
/*  "println"                      { return token(TokenType.KEYWORD2); } */

  /* Some Java standard Library Types */
/*  "Throwable"                    |
  "Cloneable"                    |
  "Comparable"                   |
  "Serializable"                 |
  "Runnable"                     { return token(TokenType.TYPE); }
*/
  "WARNING"                      { return token(TokenType.WARNING); }
  "ERROR"                        { return token(TokenType.ERROR); }

  /* operators */

  "("                            { return token(TokenType.OPERATOR,  PARAN); }
  ")"                            { return token(TokenType.OPERATOR, -PARAN); }
  "{"                            { return token(TokenType.OPERATOR,  CURLY); }
  "}"                            { return token(TokenType.OPERATOR, -CURLY); }
  "["                            { return token(TokenType.OPERATOR,  BRACKET); }
  "]"                            { return token(TokenType.OPERATOR, -BRACKET); }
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
  [sfr]? \"{3}                  {
                                    startToken(MULTILINE_STRING);
                                 }
  [sfr]? \"                     {
                                    startToken(STRING);
                                 }

  /* character literal */
  \'                             {
                                    startToken(CHARLITERAL, 1);
                                 }

  /* numeric literals */

  {ModernNumber}                 |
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
  "/*---" / [^*]                 {
                                    startToken(PLAIN_COMMENT, 5);
                                 }

  "/*"                           {
                                    startToken(BLOCK_COMMENT, 2);
                                 }

  /* comments */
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
  \\                             { extendToken(); }
  {LineTerminator}               { return endTokenBefore(TokenType.STRING); }
  <<EOF>>                        { return endTokenBefore(TokenType.STRING); }
}

<MULTILINE_STRING> {
  \"{3}                          { return endToken(TokenType.STRING); }
  [^\"]+|\"                     { extendToken(); }
  <<EOF>>                        { return endTokenBefore(TokenType.STRING); }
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

<PLAIN_COMMENT> {
  "*/"                           {
                                     yybegin(YYINITIAL);
                                     return token(TokenType.DEFAULT, tokenStart, tokenLength + 2);
                                 }
  [^*]+                          { extendToken(); }
  "*"                            { tokenLength++; }
  <<EOF>>                        {
                                     return endTokenBefore(TokenType.DEFAULT);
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

