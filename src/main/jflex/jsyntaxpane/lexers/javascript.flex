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


import java.util.ArrayDeque;
import java.util.Deque;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;

%%

%public
%class JavaScriptLexer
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

    public JavaScriptLexer() {
        super();
    }

    @Override
    public long yychar() {
        return yychar;
    }

    private final Deque<Integer> templateExpressions = new ArrayDeque<Integer>();
%}

/* main character classes */
LineTerminator = \r|\n|\r\n
InputCharacter = [^\r\n]

WhiteSpace = {LineTerminator} | [ \t\f]+

/* comments */
Comment = {TraditionalComment} | {EndOfLineComment} 

TraditionalComment = "/*" [^*] ~"*/" | "/*" "*"+ "/"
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
ModernExponent = [eE] [+-]? {Digits}
ModernInteger = 0[xX] [0-9a-fA-F] ([0-9a-fA-F_]* [0-9a-fA-F])? |
                0[bB] [01] ([01_]* [01])? |
                0[oO] [0-7] ([0-7_]* [0-7])? | {Digits}
ModernNumber = {ModernInteger} n? |
               ({Digits} "." {Digits}? | "." {Digits}) {ModernExponent}? |
               {Digits} {ModernExponent}
RegexClass = \[ ([^\\\]\r\n] | \\[^\r\n])* \]
RegexFirst = [^*/\\\[\r\n] | \\[^\r\n] | {RegexClass}
RegexRest = [^/\\\[\r\n] | \\[^\r\n] | {RegexClass}
RegexLiteral = "/" {RegexFirst} {RegexRest}* "/" [:letter:]*

/* string and character literals */
StringCharacter  = [^\r\n\"\\]
SStringCharacter = [^\r\n\'\\]

%state STRING SSTRING TEMPLATE TEMPLATE_EXPR TEMPLATE_STRING TEMPLATE_SINGLE_STRING TEMPLATE_COMMENT BLOCK_COMMENT

%%

<YYINITIAL> {

  /* keywords */
  "break"                        |
  "await"                        |
  "case"                         |
  "catch"                        |
  "continue"                     |
  "class"                        |
  "const"                        |
  "do"                           |
  "else"                         |
  "export"                       |
  "extends"                      |
  "finally"                      |
  "for"                          |
  "default"                      |
  "delete"                       |
  "new"                          |
  "goto"                         |
  "if"                           |
  "import"                       |
  "let"                          |
  "switch"                       |
  "return"                       |
  "super"                        |
  "while"                        |
  "this"                         |
  "try"                          |
  "var"                          |
  "function"                     |
  "with"                         |
  "yield"                        |
  "in"                           |
  
  /* boolean literals */
  "true"                         |
  "false"                        |
  
  /* null literal */
  "null"                         { return token(TokenType.KEYWORD); }
  "async" / [ \t]+ "function"   { return token(TokenType.KEYWORD); }
  "async" / [ \t]+ {Identifier} [ \t]* "=>"
                                 { return token(TokenType.KEYWORD); }

  /* standard / builtin functions */
  "Infinity"                     |
  "NaN"                          |
  "undefined"                    |
  "decodeURI"                    |
  "encodeURIComponent"           |
  "escape"                       |
  "eval"                         |
  "isFinite"                     |
  "isNaN"                        |
  "parseFloat"                   |
  "parseInt"                     |
  "unescape"                     { return token(TokenType.KEYWORD2); }

  /* Built-in Types*/
  "Array"                        |
  "Boolean"                      |
  "Date"                         |
  "Math"                         |
  "Number"                       |
  "Object"                       |
  "RegExp"                       |
  "String"                       |
  {Identifier} ":"               { return token(TokenType.TYPE); }

  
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
  "==="|"!=="|"=>"|"?."|"??"|"??="|"**"|"**="|"&&="|"||="|"..."
                                  { return token(TokenType.OPERATOR); }
  
  /* string literal */
  \"                             {  
                                    startToken(STRING, 1); 
                                 }

  \'                             {
                                    startToken(SSTRING, 1);
                                 }

  "`"                            {
                                    tokenStart = matchStart();
                                    tokenLength = yylength();
                                    templateExpressions.clear();
                                    yybegin(TEMPLATE);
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
  
  /* comments */
  {Comment}                      { return token(TokenType.COMMENT); }
  "/*"                           { startToken(BLOCK_COMMENT); }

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

  \\{LineTerminator}             { extendToken(); }
  \\[^\n]                            { tokenLength += 2; }
  \\                             { extendToken(); }
  {LineTerminator}               { return endTokenBefore(TokenType.STRING); }
  <<EOF>>                        { return endTokenBefore(TokenType.STRING); }
}

<SSTRING> {
  \'                             {
                                     yybegin(YYINITIAL);
                                     // length also includes the trailing quote
                                     return token(TokenType.STRING, tokenStart, tokenLength + 1);
                                 }

  {SStringCharacter}+            { extendToken(); }

  \\[0-3]?{OctDigit}?{OctDigit}  { extendToken(); }

  /* escape sequences */

  \\{LineTerminator}             { extendToken(); }
  \\[^\n]                            { tokenLength += 2; }
  \\                             { extendToken(); }
  {LineTerminator}               { return endTokenBefore(TokenType.STRING); }
  <<EOF>>                        { return endTokenBefore(TokenType.STRING); }
}

<BLOCK_COMMENT> {
  "*/"                           { return endToken(TokenType.COMMENT); }
  [^*]+|"*"                     { extendToken(); }
  <<EOF>>                        { return endTokenBefore(TokenType.COMMENT); }
}

<TEMPLATE> {
  "\${"                          { extendToken(); templateExpressions.push(1); yybegin(TEMPLATE_EXPR); }
  \\([^\r\n]|{LineTerminator})   { extendToken(); }
  "`"                            {
                                    extendToken();
                                    if (templateExpressions.isEmpty()) {
                                        return endTokenBefore(TokenType.STRING);
                                    }
                                    yybegin(TEMPLATE_EXPR);
                                 }
  [^\\`$]+|"$"|\\               { extendToken(); }
  <<EOF>>                        { return endTokenBefore(TokenType.STRING); }
}

<TEMPLATE_EXPR> {
  "\""                           { extendToken(); yybegin(TEMPLATE_STRING); }
  "'"                            { extendToken(); yybegin(TEMPLATE_SINGLE_STRING); }
  "`"                            { extendToken(); yybegin(TEMPLATE); }
  "//" [^\r\n]*                 { extendToken(); }
  "/*"                           { extendToken(); yybegin(TEMPLATE_COMMENT); }
  {RegexLiteral}                 { extendToken(); }
  "{"                            { extendToken(); templateExpressions.push(templateExpressions.pop() + 1); }
  "}"                            {
                                    extendToken();
                                    int depth = templateExpressions.pop() - 1;
                                    if (depth == 0) yybegin(TEMPLATE);
                                    else templateExpressions.push(depth);
                                 }
  [^]                            { extendToken(); }
  <<EOF>>                        { return endTokenBefore(TokenType.STRING); }
}

<TEMPLATE_STRING, TEMPLATE_SINGLE_STRING> {
  \\([^\r\n]|{LineTerminator})   { extendToken(); }
  "\""                           { extendToken(); if (yystate() == TEMPLATE_STRING) yybegin(TEMPLATE_EXPR); }
  "'"                            { extendToken(); if (yystate() == TEMPLATE_SINGLE_STRING) yybegin(TEMPLATE_EXPR); }
  [^\\\"']+|\\                 { extendToken(); }
  <<EOF>>                        { return endTokenBefore(TokenType.STRING); }
}

<TEMPLATE_COMMENT> {
  "*/"                           { extendToken(); yybegin(TEMPLATE_EXPR); }
  [^*]+|"*"                     { extendToken(); }
  <<EOF>>                        { return endTokenBefore(TokenType.STRING); }
}

/* error fallback */
[^]                             {  }
<<EOF>>                          { return null; }

