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
%class JavaLexer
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

    public JavaLexer() {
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

/* only the empty forms; other block comments use the BLOCK_COMMENT state so that lexing never depends on text after the opening */
TraditionalComment = "/*" "*"+ "/"
EndOfLineComment = "//" {InputCharacter}* {LineTerminator}?

/* identifiers */
Identifier = [:jletter:][:jletterdigit:]*

/* integer literals */
Digits = [0-9] ([0-9_]* [0-9])?
HexDigits = [0-9a-fA-F] ([0-9a-fA-F_]* [0-9a-fA-F])?
BinaryDigits = [01] ([01_]* [01])?
DecIntegerLiteral = 0 | [1-9] ([0-9_]* [0-9])?
DecLongLiteral    = {DecIntegerLiteral} [lL]

HexIntegerLiteral = 0 [xX] {HexDigits}
HexLongLiteral    = {HexIntegerLiteral} [lL]
BinaryIntegerLiteral = 0 [bB] {BinaryDigits} [lL]?

OctIntegerLiteral = 0 [0-7_]* {OctDigit}
OctLongLiteral    = {OctIntegerLiteral} [lL]
OctDigit          = [0-7]
    
/* floating point literals */        
FloatLiteral  = ({FLit1}|{FLit2}|{FLit3}) {Exponent}? [fF]
DoubleLiteral = ({FLit1}|{FLit2}|{FLit3}) {Exponent}?

FLit1    = {Digits} \. {Digits}?
FLit2    = \. {Digits}
FLit3    = {Digits}
Exponent = [eE] [+-]? {Digits}
HexFloatLiteral = 0 [xX] ({HexDigits} (\. {HexDigits}?)? | \. {HexDigits}) [pP] [+-]? {Digits} [fFdD]?

/* string and character literals */
StringCharacter = [^\r\n\"\\]
SingleCharacter = [^\r\n\'\\]

%state STRING, TEXT_BLOCK, CHARLITERAL, JDOC, JDOC_TAG, BLOCK_COMMENT

%%

<YYINITIAL> {

  /* Restricted words are highlighted in their declaration contexts. */
  "record" / {WhiteSpace}+ {Identifier}                    { return token(TokenType.KEYWORD); }
  "@" "interface"                { return token(TokenType.KEYWORD); }
  "@" {Identifier} ("." {Identifier})*  { return token(TokenType.ANNOTATION); }
  "sealed" / {WhiteSpace}+ ("class"|"interface")          { return token(TokenType.KEYWORD); }
  "non-sealed" / {WhiteSpace}+ ("class"|"interface")      { return token(TokenType.KEYWORD); }
  "permits" / {WhiteSpace}+ {Identifier}                   { return token(TokenType.KEYWORD); }
  "var" / {WhiteSpace}+ {Identifier}                       { return token(TokenType.KEYWORD); }
  "module" / {WhiteSpace}+ {Identifier}                    { return token(TokenType.KEYWORD); }
  "open" / {WhiteSpace}+ "module"                          { return token(TokenType.KEYWORD); }
  // module-info.java directives: keywords only when a name follows, so variables called "to" or "uses" stay identifiers
  "requires" / {WhiteSpace}+ {Identifier}               { return token(TokenType.KEYWORD); }
  "transitive" / {WhiteSpace}+ {Identifier}             { return token(TokenType.KEYWORD); }
  "exports" / {WhiteSpace}+ {Identifier}                { return token(TokenType.KEYWORD); }
  "opens" / {WhiteSpace}+ {Identifier}                  { return token(TokenType.KEYWORD); }
  "uses" / {WhiteSpace}+ {Identifier}                   { return token(TokenType.KEYWORD); }
  "provides" / {WhiteSpace}+ {Identifier}               { return token(TokenType.KEYWORD); }
  "to" / {WhiteSpace}+ {Identifier}                     { return token(TokenType.KEYWORD); }
  "with" / {WhiteSpace}+ {Identifier}                   { return token(TokenType.KEYWORD); }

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
  "_"                            |
  
  "true"                         |
  "false"                        |
  "null"                         { return token(TokenType.KEYWORD); }

  /* Java Built in types and wrappers */
  "Boolean"                      |
  "Byte"                         |
  "Character"                    |
  "Double"                       |
  "Float"                        |
  "Integer"                      |
  "Object"                       |
  "Short"                        |
  "Void"                         |
  "Class"                        |
  "Number"                       |
  "Package"                      |
  "StringBuffer"                 |
  "StringBuilder"                |
  "CharSequence"                 |
  "Thread"                       |
  "String"                       { return token(TokenType.TYPE); }

  /* Some Java standard Library Types */
  "Throwable"                    |
  "Cloneable"                    |
  "Comparable"                   |
  "Serializable"                 |
  "Runnable"                     { return token(TokenType.TYPE); }

  "WARNING"                      { return token(TokenType.WARNING); }
  "ERROR"                        { return token(TokenType.ERROR); }

  /* Frequently used Standard Exceptions */
  "ArithmeticException"              |
  "ArrayIndexOutOfBoundsException"   |
  "ClassCastException"               |
  "ClassNotFoundException"           |
  "CloneNotSupportedException"       |
  "Exception"                        |
  "IllegalAccessException"           |
  "IllegalArgumentException"         |
  "IllegalStateException"            |
  "IllegalThreadStateException"      |
  "IndexOutOfBoundsException"        |
  "InstantiationException"           |
  "InterruptedException"             |
  "NegativeArraySizeException"       |
  "NoSuchFieldException"             |
  "NoSuchMethodException"            |
  "NullPointerException"             |
  "NumberFormatException"            |
  "RuntimeException"                 |
  "SecurityException"                |
  "StringIndexOutOfBoundsException"  |
  "UnsupportedOperationException"    { return token(TokenType.TYPE2); }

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
  ">>>="                         |
  "->"                           |
  "::"                           |
  "..."                          { return token(TokenType.OPERATOR); }
  
  /* string literal */
  "\"\"\"" [ \t\f]* {LineTerminator} {
                                    startToken(TEXT_BLOCK);
                                 }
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
  {BinaryIntegerLiteral}         |
 
  {OctIntegerLiteral}            |
  {OctLongLiteral}               |
  
  {FloatLiteral}                 |
  {DoubleLiteral}                |
  {DoubleLiteral}[dD]            |
  {HexFloatLiteral}              { return token(TokenType.NUMBER); }
  
  // JavaDoc comments need a state so that we can highlight the @ controls
  "/**"                          {  
                                    startToken(JDOC, 3); 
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

<TEXT_BLOCK> {
  "\"\"\""                       {
                                     return endToken(TokenType.STRING);
                                 }
  \\[^]                    { extendToken(); }
  [^\\\"]+                       { extendToken(); }
  \"                             { extendToken(); }
  \\                             { extendToken(); }
  <<EOF>>                        {
                                     return endTokenBefore(TokenType.STRING);
                                 }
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

