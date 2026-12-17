/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.lexers;

import jsyntaxpane.Token;
import jsyntaxpane.TokenType;
import java.util.List;
import javax.swing.text.Segment;

%%

%public
%class YamlLexer
%extends LineStartJFlexLexer
%final
%unicode
%char
%type Token
%state BLOCK

%{
    private int lineIndent;
    private int blockIndent;

    public YamlLexer() { super(); }

    @Override
    public long yychar() { return yychar; }

    @Override
    protected void setAtLineStart(boolean atLineStart) { zzAtBOL = atLineStart; }

    // lineIndent is the only state kept outside JFlex at a safe point (blockIndent is only read in BLOCK)
    @Override
    protected int hiddenState() { return lineIndent; }

    @Override
    protected void restoreHiddenState(int hidden) {
        lineIndent = hidden;
        blockIndent = 0;
    }
%}

LineTerminator = \r\n|\r|\n
PlainPart = [^ \t\r\n,:\[\]{}#\"'&*!|>%@`]+
Plain = {PlainPart} ((":"|"#") {PlainPart})*
Number = [-+]? (0[xX][0-9a-fA-F_]+ | 0[oO][0-7_]+ | [0-9][0-9_]* ("."[0-9_]*)? ([eE][-+]?[0-9]+)?)

%%

<YYINITIAL> {
    ^[ ]+ { lineIndent = yylength(); }
    {LineTerminator} { lineIndent = 0; }
    [ \t]+ { }
    "#" [^\r\n]* { return token(TokenType.COMMENT); }
    ("|"|">") (([+-][1-9]?)|([1-9][+-]?))? [ \t]* ("#" [^\r\n]*)? {LineTerminator} {
        blockIndent = lineIndent;
        lineIndent = 0;
        yybegin(BLOCK);
        return token(TokenType.STRING);
    }
    "\"" ([^\"\\\r\n] | \\[^\r\n])* "\""? { return token(TokenType.STRING); }
    "'" ([^'\r\n] | "''")* "'"? { return token(TokenType.STRING); }
    "&" {Plain} | "*" {Plain} | "!" {Plain} { return token(TokenType.TYPE2); }
    "---"|"..." { return token(TokenType.KEYWORD); }
    "true"|"false"|"True"|"False"|"TRUE"|"FALSE"|
    "null"|"Null"|"NULL"|"~" { return token(TokenType.KEYWORD); }
    {Number} { return token(TokenType.NUMBER); }
    {Plain} / ":" { return token(TokenType.TYPE); }
    "[" { return token(TokenType.OPERATOR, 1); }
    "]" { return token(TokenType.OPERATOR, -1); }
    "{" { return token(TokenType.OPERATOR, 2); }
    "}" { return token(TokenType.OPERATOR, -2); }
    ":"|","|"?"|"-" { return token(TokenType.OPERATOR); }
    "|"|">" { return token(TokenType.STRING); }
    {Plain} { return token(TokenType.IDENTIFIER); }
    [^] { }
    <<EOF>> { return null; }
}

<BLOCK> {
    ^[ ]* {LineTerminator} { return token(TokenType.STRING); }
    ^[ ]* [^\r\n]+ {LineTerminator}? {
        int indentation = 0;
        while (indentation < yylength() && yycharat(indentation) == ' ') indentation++;
        if (indentation <= blockIndent) {
            yybegin(YYINITIAL);
            yypushback(yylength());
        } else {
            return token(TokenType.STRING);
        }
    }
    <<EOF>> { yybegin(YYINITIAL); return null; }
}
