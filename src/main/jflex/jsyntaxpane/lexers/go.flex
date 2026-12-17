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
%class GoLexer
%extends DefaultJFlexLexer
%final
%unicode
%char
%type Token
%state STRING, RUNE, RAW, BLOCK_COMMENT

%{
    public GoLexer() { super(); }

    @Override
    public int yychar() { return yychar; }

    private Token finish(TokenType type) {
        yybegin(YYINITIAL);
        return token(type, tokenStart, tokenLength + yylength());
    }

    private Token unfinished(TokenType type) {
        yybegin(YYINITIAL);
        return token(type, tokenStart, tokenLength);
    }
%}

LineTerminator = \r\n|\r|\n
Identifier = ([:letter:]|_) ([:letter:]|[:digit:]|_)*
Digits = [0-9] ([0-9_]* [0-9])?
HexDigits = [0-9a-fA-F] ([0-9a-fA-F_]* [0-9a-fA-F])?
BinaryDigits = [01] ([01_]* [01])?
OctalDigits = [0-7] ([0-7_]* [0-7])?
Exponent = [eE] [+-]? {Digits}
Decimal = ({Digits} ("." {Digits}?)? | "." {Digits}) {Exponent}?
HexFloat = 0[xX] _? ({HexDigits} ("." {HexDigits}?)? | "." {HexDigits}) [pP] [+-]? {Digits}
Integer = 0[bB] _? {BinaryDigits} | 0[oO] _? {OctalDigits} | 0[xX] _? {HexDigits} | {Digits}
Number = ({HexFloat}|{Decimal}|{Integer}) i?

%%

<YYINITIAL> {
    "break"|"case"|"chan"|"const"|"continue"|"default"|"defer"|"else"|
    "fallthrough"|"for"|"func"|"go"|"goto"|"if"|"import"|"interface"|
    "map"|"package"|"range"|"return"|"select"|"struct"|"switch"|"type"|"var"
        { return token(TokenType.KEYWORD); }
    "bool"|"byte"|"complex64"|"complex128"|"error"|"float32"|"float64"|
    "int"|"int8"|"int16"|"int32"|"int64"|"rune"|"string"|"uint"|"uint8"|
    "uint16"|"uint32"|"uint64"|"uintptr" { return token(TokenType.TYPE); }
    "true"|"false"|"nil" { return token(TokenType.KEYWORD2); }
    {Identifier} { return token(TokenType.IDENTIFIER); }
    {Number} { return token(TokenType.NUMBER); }
    "//" [^\r\n]* { return token(TokenType.COMMENT); }
    "/*" { tokenStart = yychar; tokenLength = yylength(); yybegin(BLOCK_COMMENT); }
    "\"" { tokenStart = yychar; tokenLength = yylength(); yybegin(STRING); }
    "'" { tokenStart = yychar; tokenLength = yylength(); yybegin(RUNE); }
    "`" { tokenStart = yychar; tokenLength = yylength(); yybegin(RAW); }
    "(" { return token(TokenType.OPERATOR, 1); }
    ")" { return token(TokenType.OPERATOR, -1); }
    "[" { return token(TokenType.OPERATOR, 2); }
    "]" { return token(TokenType.OPERATOR, -2); }
    "{" { return token(TokenType.OPERATOR, 3); }
    "}" { return token(TokenType.OPERATOR, -3); }
    "..."|":="|"<-"|"++"|"--"|"=="|"!="|"<="|">="|"&&"|"||"|
    "<<="|">>="|"&^="|"+="|"-="|"*="|"/="|"%="|"&="|"|="|"^="|
    "<<"|">>"|"&^"|"+"|"-"|"*"|"/"|"%"|"&"|"|"|"^"|"<"|">"|"="|"!"|"."|","|";"|":"
        { return token(TokenType.OPERATOR); }
    [ \t\f]+|{LineTerminator} { }
    [^] { }
    <<EOF>> { return null; }
}

<STRING, RUNE> {
    \\[^\r\n] { tokenLength += yylength(); }
    [^\\\"'\r\n]+ { tokenLength += yylength(); }
    "\"" { if (yystate() == STRING) return finish(TokenType.STRING); tokenLength += yylength(); }
    "'" { if (yystate() == RUNE) return finish(TokenType.STRING); tokenLength += yylength(); }
    \\ { tokenLength += yylength(); }
    {LineTerminator} { return unfinished(TokenType.STRING); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<RAW> {
    "`" { return finish(TokenType.STRING); }
    [^`]+ { tokenLength += yylength(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<BLOCK_COMMENT> {
    "*/" { return finish(TokenType.COMMENT); }
    [^*]+|"*" { tokenLength += yylength(); }
    <<EOF>> { return unfinished(TokenType.COMMENT); }
}
