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
%class JsonLexer
%extends DefaultJFlexLexer
%final
%unicode
%char
%type Token
%state STRING

%{
    public JsonLexer() { super(); }

    @Override
    public int yychar() { return yychar; }
%}

LineTerminator = \r\n|\r|\n
String = "\"" ([^\"\\\r\n] | \\[^\r\n])* "\""
Number = "-"? (0|[1-9][0-9]*) ("."[0-9]+)? ([eE][+-]?[0-9]+)?
Identifier = ([:letter:]|_|"$") ([:letter:]|[:digit:]|_|"$")*

%%

<YYINITIAL> {
    {String} / [ \t\r\n]* ":" { return token(TokenType.TYPE); }
    {String} { return token(TokenType.STRING); }
    "\"" { tokenStart = yychar; tokenLength = yylength(); yybegin(STRING); }
    "true"|"false"|"null" { return token(TokenType.KEYWORD); }
    {Number} { return token(TokenType.NUMBER); }
    {Identifier} { }
    "{" { return token(TokenType.OPERATOR, 1); }
    "}" { return token(TokenType.OPERATOR, -1); }
    "[" { return token(TokenType.OPERATOR, 2); }
    "]" { return token(TokenType.OPERATOR, -2); }
    ":"|"," { return token(TokenType.OPERATOR); }
    [ \t\f]+|{LineTerminator} { }
    [^] { }
    <<EOF>> { return null; }
}

<STRING> {
    \\[^\r\n] { tokenLength += yylength(); }
    [^\\\"\r\n]+|\\ { tokenLength += yylength(); }
    {LineTerminator} { yybegin(YYINITIAL); return token(TokenType.STRING, tokenStart, tokenLength); }
    <<EOF>> { yybegin(YYINITIAL); return token(TokenType.STRING, tokenStart, tokenLength); }
}
