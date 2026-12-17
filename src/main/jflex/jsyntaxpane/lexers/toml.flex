/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import jsyntaxpane.Token;
import jsyntaxpane.TokenType;

%%

%public
%class TomlLexer
%extends LineStartJFlexLexer
%final
%unicode
%char
%type Token
%state ML_BASIC, ML_LITERAL

%{
    public TomlLexer() { super(); }

    @Override
    public long yychar() { return yychar; }

    @Override
    protected void setAtLineStart(boolean atLineStart) { zzAtBOL = atLineStart; }
%}

LineTerminator = \r\n|\r|\n

BareKey = [A-Za-z0-9_-]+
BasicString = "\"" ([^\"\\\r\n] | \\[^\r\n])* "\""
LiteralString = "'" [^'\r\n]* "'"
KeyPart = {BareKey} | {BasicString} | {LiteralString}
Key = {KeyPart} ([ \t]* "." [ \t]* {KeyPart})*

Digits = [0-9] ("_"? [0-9])*
Float = [+-]? {Digits} ("." {Digits})? ([eE] [+-]? {Digits})?
Radix = "0x" [0-9a-fA-F_]+ | "0o" [0-7_]+ | "0b" [01_]+
Special = [+-]? ("inf"|"nan")
Date = [0-9]{4} "-" [0-9]{2} "-" [0-9]{2}
Time = [0-9]{2} ":" [0-9]{2} (":" [0-9]{2} ("." [0-9]+)?)?
Zone = "Z" | "z" | [+-] [0-9]{2} ":" [0-9]{2}
DateTime = {Date} ([Tt ] {Time} {Zone}?)? | {Time}
Number = {Radix} | {Float} | {Special} | {DateTime}

%%

<YYINITIAL> {
    "#" [^\r\n]* { return token(TokenType.COMMENT); }
    ^ [ \t]* "[[" [A-Za-z0-9_. \t\"'-]+ "]]" { return token(TokenType.TYPE2); }
    ^ [ \t]* "[" [A-Za-z0-9_. \t\"'-]+ "]" { return token(TokenType.TYPE2); }
    {Key} / [ \t]* "=" { return token(TokenType.TYPE); }
    "\"\"\"" { startToken(ML_BASIC); }
    "'''" { startToken(ML_LITERAL); }
    {BasicString} | {LiteralString} { return token(TokenType.STRING); }
    "\"" ([^\"\\\r\n] | \\[^\r\n])* | "'" [^'\r\n]* { return token(TokenType.STRING); }
    "true"|"false" { return token(TokenType.KEYWORD); }
    {Number} { return token(TokenType.NUMBER); }
    "[" { return token(TokenType.OPERATOR, 1); }
    "]" { return token(TokenType.OPERATOR, -1); }
    "{" { return token(TokenType.OPERATOR, 2); }
    "}" { return token(TokenType.OPERATOR, -2); }
    "="|","|"." { return token(TokenType.OPERATOR); }
    [^] { }
    <<EOF>> { return null; }
}

<ML_BASIC> {
    "\"\"\"" "\""{0,2} { return endToken(TokenType.STRING); }
    \\[^] { extendToken(); }
    [^\"\\]+|"\""|\\ { extendToken(); }
    <<EOF>> { return endTokenBefore(TokenType.STRING); }
}

<ML_LITERAL> {
    "'''" "'"{0,2} { return endToken(TokenType.STRING); }
    [^']+|"'" { extendToken(); }
    <<EOF>> { return endTokenBefore(TokenType.STRING); }
}
