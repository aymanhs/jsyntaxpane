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
%class KotlinLexer
%extends IncrementalJFlexLexer
%final
%unicode
%char
%type Token
%state STRING, RAW, CHARACTER, BLOCK_COMMENT, TEMPLATE, TEMPLATE_STRING, TEMPLATE_CHAR, TEMPLATE_RAW, TEMPLATE_COMMENT

%{
    private int commentDepth;
    private int templateDepth;
    private int templateCommentDepth;

    public KotlinLexer() { super(); }

    @Override
    public long yychar() { return yychar; }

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
Digits = [0-9] [0-9_]*
HexDigits = [0-9a-fA-F] [0-9a-fA-F_]*
Exponent = [eE] [+-]? {Digits}
Number = (0[xX] {HexDigits} | 0[bB] [01][01_]* |
          {Digits} ("." {Digits})? {Exponent}?) ([uU][lL]?|[lL]|[fF])?

%%

<YYINITIAL> {
    "as"|"break"|"class"|"continue"|"do"|"else"|"false"|"for"|"fun"|"if"|
    "import"|"in"|"interface"|"is"|"null"|"object"|"package"|"return"|"super"|"this"|
    "throw"|"true"|"try"|"typealias"|"typeof"|"val"|"var"|"when"|"while"
        { return token(TokenType.KEYWORD); }
    "actual"|"abstract"|"annotation"|"companion"|"const"|"crossinline"|"data"|
    "enum"|"expect"|"external"|"final"|"infix"|"inline"|"inner"|"internal"|
    "lateinit"|"noinline"|"open"|"operator"|"out"|"override"|"private"|
    "protected"|"public"|"reified"|"sealed"|"suspend"|"tailrec"|"vararg"
        { return token(TokenType.KEYWORD2); }
    "Any"|"Boolean"|"Byte"|"Char"|"Double"|"Float"|"Int"|"Long"|"Nothing"|
    "Short"|"String"|"UByte"|"UInt"|"ULong"|"UShort"|"Unit"
        { return token(TokenType.TYPE); }
    "@" {Identifier} { return token(TokenType.ANNOTATION); }
    "`" [^`\r\n]+ "`"? { return token(TokenType.IDENTIFIER); }
    {Identifier} { return token(TokenType.IDENTIFIER); }
    {Number} { return token(TokenType.NUMBER); }
    "//" [^\r\n]* { return token(TokenType.COMMENT); }
    "/*" { tokenStart = matchStart(); tokenLength = yylength(); commentDepth = 1; yybegin(BLOCK_COMMENT); }
    "\"\"\"" { startToken(RAW); }
    "\"" { startToken(STRING); }
    "'" { startToken(CHARACTER); }
    "(" { return token(TokenType.OPERATOR, 1); }
    ")" { return token(TokenType.OPERATOR, -1); }
    "[" { return token(TokenType.OPERATOR, 2); }
    "]" { return token(TokenType.OPERATOR, -2); }
    "{" { return token(TokenType.OPERATOR, 3); }
    "}" { return token(TokenType.OPERATOR, -3); }
    "!in"|"!is"|"?."|"?:"|"!!"|"::"|"->"|".."|"..<"|"==="|"!=="|"=="|"!="|
    "<="|">="|"&&"|"||"|"++"|"--"|"+="|"-="|"*="|"/="|"%="|
    "+"|"-"|"*"|"/"|"%"|"<"|">"|"="|"!"|"."|","|";"|":"|"?"|"@"
        { return token(TokenType.OPERATOR); }
    [ \t\f]+|{LineTerminator} { }
    [^] { }
    <<EOF>> { return null; }
}

<STRING, CHARACTER> {
    "\${" {
        extendToken();
        if (yystate() == STRING) {
            templateDepth = 1;
            yybegin(TEMPLATE);
        }
    }
    \\[^\r\n] { extendToken(); }
    [^\\\"'$\r\n]+|"$" { extendToken(); }
    "\"" { if (yystate() == STRING) return finish(TokenType.STRING); extendToken(); }
    "'" { if (yystate() == CHARACTER) return finish(TokenType.STRING); extendToken(); }
    \\ { extendToken(); }
    {LineTerminator} { return unfinished(TokenType.STRING); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<TEMPLATE> {
    "\"\"\"" { extendToken(); yybegin(TEMPLATE_RAW); }
    "\"" { extendToken(); yybegin(TEMPLATE_STRING); }
    "'" { extendToken(); yybegin(TEMPLATE_CHAR); }
    "/*" { extendToken(); templateCommentDepth = 1; yybegin(TEMPLATE_COMMENT); }
    "//" [^\r\n]* { extendToken(); }
    "{" { templateDepth++; extendToken(); }
    "}" {
        extendToken();
        if (--templateDepth == 0) yybegin(STRING);
    }
    [^] { extendToken(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<TEMPLATE_STRING, TEMPLATE_CHAR> {
    \\[^\r\n] { extendToken(); }
    "\"" { extendToken(); if (yystate() == TEMPLATE_STRING) yybegin(TEMPLATE); }
    "'" { extendToken(); if (yystate() == TEMPLATE_CHAR) yybegin(TEMPLATE); }
    [^\\\"']+|\\ { extendToken(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<TEMPLATE_RAW> {
    "\"\"\"" { extendToken(); yybegin(TEMPLATE); }
    [^\"]+|"\"" { extendToken(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<TEMPLATE_COMMENT> {
    "/*" { templateCommentDepth++; extendToken(); }
    "*/" {
        extendToken();
        if (--templateCommentDepth == 0) yybegin(TEMPLATE);
    }
    [^*/]+|"*"|"/" { extendToken(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<RAW> {
    "\"\"\"" { return finish(TokenType.STRING); }
    [^\"]+|"\"" { extendToken(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<BLOCK_COMMENT> {
    "/*" { commentDepth++; extendToken(); }
    "*/" {
        if (--commentDepth == 0) return finish(TokenType.COMMENT);
        extendToken();
    }
    [^*/]+|"*"|"/" { extendToken(); }
    <<EOF>> { return unfinished(TokenType.COMMENT); }
}
