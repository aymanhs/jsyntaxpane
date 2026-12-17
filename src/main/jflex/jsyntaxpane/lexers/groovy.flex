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
%class GroovyLexer
%extends IncrementalJFlexLexer
%final
%unicode
%char
%type Token


%{
    /**
     * Default constructor is needed as we will always call the yyreset
     */

    public GroovyLexer() {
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

WhiteSpace = {LineTerminator} | [ \t\f]

/* comments */
Comment = {TraditionalComment} | {EndOfLineComment} 

/* only the empty forms; other block comments use the BLOCK_COMMENT state so lexing never depends on text after the opening */
TraditionalComment = "/*" "*"+ "/"
EndOfLineComment = "//" {InputCharacter}* {LineTerminator}?

/* identifiers */
Identifier = [:jletter:][:jletterdigit:]*

/* Groovy and generally Java types have first UpperCase Letter */
// Type = [:uppercase:][:jletterdigit:]*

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
ModernNumber = (0[bB] [01] ([01_]* [01])? |
                0[xX] [0-9a-fA-F] ([0-9a-fA-F_]* [0-9a-fA-F])? | {Digits}) [gGiIlL]? |
               ({Digits} "." {Digits}? | "." {Digits}) ([eE] [+-]? {Digits})? [gGfFdD]?

/* string and character literals */
StringCharacter = [^\r\n\"\\\$]
SingleCharacter = [^\r\n\'\\]
RegexCharacter  = [^\r\n\/]

%state STRING, CHARLITERAL, REGEX, GSTRING_EXPR, CHARLITERAL, JDOC, JDOC_TAG, BLOCK_COMMENT
%state ML_STRING, ML_STRING_EXPR, ML_SINGLE_STRING

%%

<YYINITIAL> {

  "@" "interface"                { return token(TokenType.KEYWORD); }
  "@" {Identifier} ("." {Identifier})*  { return token(TokenType.ANNOTATION); }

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

  /* Groovy reserved words not in Java */
  "as"                           |
  "asssert"                      | 
  "def"                          |
  "in"                           |
  "threadsafe"                   |
  "trait"                        |

  /* Booleans and null */
  "true"                         |
  "false"                        |
  "null"                         { return token(TokenType.KEYWORD); }


  /* Builtin Types and Object Wrappers */
  "Boolean"                      |
  "Byte"                         |
  "Character"                    |
  "Double"                       |
  "Float"                        |
  "Integer"                      |
  "Object"                       |
  "Short"                        |
  "String"                       |
  "Void"                         |
  "Class"                        |
  "Number"                       |
  "Package"                      |
  "StringBuffer"                 |
  "StringBuilder"                |
  "CharSequence"                 |
  "Thread"                       |
  "Regex"                        { return token(TokenType.TYPE); }
  
  /* Some Java standard Library Types */
  "Throwable"                    |
  "Cloneable"                    |
  "Comparable"                   |
  "Serializable"                 |
  "Runnable"                     { return token(TokenType.TYPE); }

  /* Groovy commonly used methods */
  "print"                        |
  "println"                      { return token(TokenType.KEYWORD); }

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
  "@"                            | 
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

  "~="                           | 
  "?."|"->"|"?="|"*."|"::"|".@"|"<=>"|"==="|"!==" { return token(TokenType.OPERATOR); }

  /* string literal */
  \"{3}                          {
                                    startToken(ML_STRING, 3);
                                 }

  /* string literal */
  \"                             {  
                                    startToken(STRING, 1); 
                                 }

  \'{3}                          {
                                    startToken(ML_SINGLE_STRING);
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
  "/*"                           {
                                    startToken(BLOCK_COMMENT, 2);
                                 }

  {Comment}                      { return token(TokenType.COMMENT); }

  /* whitespace */
  {WhiteSpace}+                  { /* skip */ }

  /* identifiers */ 
  {Identifier}                   { return token(TokenType.IDENTIFIER); }

  /*
     Groovy Regex -- state cannot be easily used here due to / by itself being
     a valid operator.  So if we flip into the REGEX state, we cannot distinguish
     a regular /
  */
  "/" [^*] {RegexCharacter}+ "/"  { return token(TokenType.REGEX); }

}


<STRING> {

  \"                             { 
                                    yybegin(YYINITIAL); 
                                    // length also includes the trailing quote
                                    return token(TokenType.STRING, tokenStart, tokenLength + 1);
                                 }

  "${"                           { 
                                    yybegin(GSTRING_EXPR); 
                                    // length also includes the trailing quote
                                    int s = tokenStart;
                                    int l = tokenLength;
                                    tokenStart = matchStart();
                                    tokenLength = 2;
                                    return token(TokenType.STRING, s, l);
                                 }
  
  {StringCharacter}+             { extendToken(); }

  \\[0-3]?{OctDigit}?{OctDigit}  { extendToken(); }
  
  /* escape sequences */


  \\[^\n]                            { tokenLength += 2; }
  {LineTerminator}               { yybegin(YYINITIAL);  }

}

<GSTRING_EXPR> {
    "}"                          { 
                                    yybegin(STRING); 
                                    // length also includes the trailing quote
                                    int s = tokenStart;
                                    int l = tokenLength + 1;
                                    tokenStart = matchStart() + 1;
                                    tokenLength = 0;
                                    return token(TokenType.STRING2, s, l);
                                 }

  {StringCharacter}              { tokenLength ++; }
}

<ML_STRING> {

  \"{3}                          {
                                    yybegin(YYINITIAL);
                                    // length also includes the trailing quote
                                    return token(TokenType.STRING, tokenStart, tokenLength + 3);
                                 }

  "${"                           {
                                    yybegin(ML_STRING_EXPR);
                                    // length also includes the trailing quote
                                    int s = tokenStart;
                                    int l = tokenLength;
                                    tokenStart = matchStart();
                                    tokenLength = 2;
                                    return token(TokenType.STRING, s, l);
                                 }

  \\[0-3]?{OctDigit}?{OctDigit}  { extendToken(); }

  /* escape sequences */

  \\[^\n]                            { tokenLength += 2; }
  [^]             { extendToken(); }

}

<ML_STRING_EXPR> {
    "}"                          {
                                    yybegin(ML_STRING);
                                    // length also includes the trailing quote
                                    int s = tokenStart;
                                    int l = tokenLength + 1;
                                    tokenStart = matchStart() + 1;
                                    tokenLength = 0;
                                    return token(TokenType.STRING2, s, l);
                                 }

  [^]                        { tokenLength ++; }
}

<ML_SINGLE_STRING> {
  \'{3}                          { return endToken(TokenType.STRING); }
  \\[^\r\n]|\\{LineTerminator}  { extendToken(); }
  [^\\']+|\\|\'                 { extendToken(); }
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

<REGEX> {
  "/"                            { 
                                     yybegin(YYINITIAL); 
                                     // length also includes the trailing quote
                                     return token(TokenType.REGEX, tokenStart, tokenLength + 1);
                                 }
  
  {RegexCharacter}+             { extendToken(); }
  
  /* escape sequences */

  \\[^\n]                            { tokenLength += 2; }
  {LineTerminator}               { yybegin(YYINITIAL);  }
}

/* error fallback */
[^]                             {  }
<<EOF>>                          { return null; }

