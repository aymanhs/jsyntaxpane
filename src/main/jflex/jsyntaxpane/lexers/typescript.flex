/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import javax.swing.text.Segment;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;

%%

%public
%class TypeScriptLexer
%extends DefaultJFlexLexer
%final
%unicode
%char
%type Token
%state STRING, SINGLE_STRING, BLOCK_COMMENT, TEMPLATE, EXPR, EXPR_STRING, EXPR_SINGLE_STRING, EXPR_COMMENT

%{
    private boolean regexAllowed = true;
    private final Deque<Integer> expressionDepths = new ArrayDeque<Integer>();

    public TypeScriptLexer() { super(); }

    @Override
    public int yychar() { return yychar; }

    @Override
    public void parse(Segment segment, int offset, List<Token> tokens) {
        regexAllowed = true;
        expressionDepths.clear();
        super.parse(segment, offset, tokens);
    }

    private Token code(TokenType type, boolean nextRegexAllowed) {
        regexAllowed = nextRegexAllowed;
        return token(type);
    }

    private Token pair(int value) {
        regexAllowed = value > 0;
        return token(TokenType.OPERATOR, value);
    }

    private Token finish(TokenType type) {
        yybegin(YYINITIAL);
        if (type != TokenType.COMMENT) regexAllowed = false;
        return token(type, tokenStart, tokenLength + yylength());
    }

    private Token unfinished(TokenType type) {
        yybegin(YYINITIAL);
        if (type != TokenType.COMMENT) regexAllowed = false;
        return token(type, tokenStart, tokenLength);
    }
%}

LineTerminator = \r\n|\r|\n
Identifier = ([:letter:]|_|"$") ([:letter:]|[:digit:]|_|"$")*
Digits = [0-9] ([0-9_]* [0-9])?
HexDigits = [0-9a-fA-F] ([0-9a-fA-F_]* [0-9a-fA-F])?
BinaryDigits = [01] ([01_]* [01])?
OctalDigits = [0-7] ([0-7_]* [0-7])?
Exponent = [eE] [+-]? {Digits}
Integer = 0[xX] {HexDigits}|0[bB] {BinaryDigits}|0[oO] {OctalDigits}|{Digits}
Decimal = ({Digits} "." {Digits}? | "." {Digits}) {Exponent}? | {Digits} {Exponent}
Number = {Integer} n? | {Decimal}
RegexClass = \[ ([^\\\]\r\n] | \\[^\r\n])* \]
RegexFirst = [^*/\\\[\r\n] | \\[^\r\n] | {RegexClass}
RegexRest = [^/\\\[\r\n] | \\[^\r\n] | {RegexClass}
RegexLiteral = "/" {RegexFirst} {RegexRest}* "/" [:letter:]*

%%

<YYINITIAL> {
    ("interface"|"type"|"namespace"|"module"|"enum") / [ \t]+ {Identifier}
        { return code(TokenType.KEYWORD2, true); }
    ("as"|"satisfies"|"extends"|"implements") / [ \t]+ {Identifier}
        { return code(TokenType.KEYWORD2, true); }
    "asserts"|"declare"|"infer"|"keyof"|"override"|"private"|"protected"|
    "public"|"readonly"|"static"|"unique" { return code(TokenType.KEYWORD2, true); }
    "abstract"|"async"|"await"|"break"|"case"|"catch"|"class"|"const"|
    "continue"|"debugger"|"default"|"delete"|"do"|"else"|"export"|"finally"|
    "for"|"function"|"if"|"import"|"in"|"instanceof"|"let"|"new"|"return"|
    "switch"|"throw"|"try"|"typeof"|"var"|"void"|"while"|"with"|"yield"
        { return code(TokenType.KEYWORD, true); }
    "true"|"false"|"null"|"this"|"super" { return code(TokenType.KEYWORD, false); }
    "any"|"bigint"|"boolean"|"never"|"number"|"object"|"string"|"symbol"|"unknown"
        { return code(TokenType.TYPE, false); }
    {Identifier} { return code(TokenType.IDENTIFIER, false); }
    {Number} { return code(TokenType.NUMBER, false); }
    "//" [^\r\n]* { return token(TokenType.COMMENT); }
    "/*" { tokenStart = yychar; tokenLength = yylength(); yybegin(BLOCK_COMMENT); }
    {RegexLiteral} {
        if (regexAllowed) return code(TokenType.REGEX, false);
        yypushback(yylength() - 1);
        return code(TokenType.OPERATOR, true);
    }
    "\"" { tokenStart = yychar; tokenLength = yylength(); yybegin(STRING); }
    "'" { tokenStart = yychar; tokenLength = yylength(); yybegin(SINGLE_STRING); }
    "`" { tokenStart = yychar; tokenLength = yylength(); expressionDepths.clear(); yybegin(TEMPLATE); }
    "(" { return pair(1); }
    ")" { return pair(-1); }
    "[" { return pair(2); }
    "]" { return pair(-2); }
    "{" { return pair(3); }
    "}" { return pair(-3); }
    "++"|"--" { return code(TokenType.OPERATOR, false); }
    "==="|"!=="|">>>="|"**="|"&&="|"||="|"??="|"..."
    |"=>"|"?."|"??"|"**"|"=="|"!="|"<="|">="|"&&"|"||"
    |">>>"|"<<"|">>"|"+="|"-="|"*="|"/="|"%="|"&="|"|="|"^="|"<<="|">>="
    |"+"|"-"|"*"|"/"|"%"|"&"|"|"|"^"|"<"|">"|"="|"!"|"~"|"."|","|";"|":"|"?"|"@"
        { return code(TokenType.OPERATOR, true); }
    [ \t\f]+|{LineTerminator} { }
    [^] { }
    <<EOF>> { return null; }
}

<STRING, SINGLE_STRING> {
    \\([^\r\n]|{LineTerminator}) { tokenLength += yylength(); }
    [^\\\"'\r\n]+ { tokenLength += yylength(); }
    "\"" { if (yystate() == STRING) return finish(TokenType.STRING); tokenLength += yylength(); }
    "'" { if (yystate() == SINGLE_STRING) return finish(TokenType.STRING); tokenLength += yylength(); }
    \\ { tokenLength += yylength(); }
    {LineTerminator} { return unfinished(TokenType.STRING); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<BLOCK_COMMENT> {
    "*/" { return finish(TokenType.COMMENT); }
    [^*]+|"*" { tokenLength += yylength(); }
    <<EOF>> { return unfinished(TokenType.COMMENT); }
}

<TEMPLATE> {
    "\\${" { tokenLength += yylength(); }
    "\${" { tokenLength += yylength(); expressionDepths.push(1); yybegin(EXPR); }
    \\([^\r\n]|{LineTerminator}) { tokenLength += yylength(); }
    "`" {
        tokenLength += yylength();
        if (expressionDepths.isEmpty()) {
            yybegin(YYINITIAL); regexAllowed = false;
            return token(TokenType.STRING, tokenStart, tokenLength);
        }
        yybegin(EXPR);
    }
    [^\\`$]+|"$"|\\ { tokenLength += yylength(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<EXPR> {
    "\"" { tokenLength += yylength(); yybegin(EXPR_STRING); }
    "'" { tokenLength += yylength(); yybegin(EXPR_SINGLE_STRING); }
    "`" { tokenLength += yylength(); yybegin(TEMPLATE); }
    "//" [^\r\n]* { tokenLength += yylength(); }
    "/*" { tokenLength += yylength(); yybegin(EXPR_COMMENT); }
    {RegexLiteral} { tokenLength += yylength(); }
    "{" { tokenLength += yylength(); expressionDepths.push(expressionDepths.pop() + 1); }
    "}" {
        tokenLength += yylength();
        int depth = expressionDepths.pop() - 1;
        if (depth == 0) yybegin(TEMPLATE);
        else expressionDepths.push(depth);
    }
    [^] { tokenLength += yylength(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<EXPR_STRING, EXPR_SINGLE_STRING> {
    \\([^\r\n]|{LineTerminator}) { tokenLength += yylength(); }
    "\"" { tokenLength += yylength(); if (yystate() == EXPR_STRING) yybegin(EXPR); }
    "'" { tokenLength += yylength(); if (yystate() == EXPR_SINGLE_STRING) yybegin(EXPR); }
    [^\\\"']+|\\ { tokenLength += yylength(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<EXPR_COMMENT> {
    "*/" { tokenLength += yylength(); yybegin(EXPR); }
    [^*]+|"*" { tokenLength += yylength(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}
