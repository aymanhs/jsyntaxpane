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
%class MarkdownLexer
%extends LineStartJFlexLexer
%final
%unicode
%char
%type Token
%state FENCE, HTML_COMMENT

%{
    private char fenceCharacter;
    private int fenceLength;

    public MarkdownLexer() { super(); }

    @Override
    public long yychar() { return yychar; }

    @Override
    protected void setAtLineStart(boolean atLineStart) { zzAtBOL = atLineStart; }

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
Fence = ("```" "`"* | "~~~" "~"*)

%%

<YYINITIAL> {
    ^[ ]{0,3} {Fence} [^\r\n]* {
        String opening = yytext().stripLeading();
        fenceCharacter = opening.charAt(0);
        fenceLength = 0;
        while (fenceLength < opening.length() && opening.charAt(fenceLength) == fenceCharacter) fenceLength++;
        startToken(FENCE);
    }
    ^[ ]{0,3} "#"{1,6} [ \t]+ [^\r\n]* { return token(TokenType.KEYWORD); }
    ^[ ]{0,3} ">" { return token(TokenType.KEYWORD2); }
    ^[ ]{0,3} ([-+*] | [0-9]{1,9} [.)]) [ \t]+ { return token(TokenType.OPERATOR); }
    "<!--" { startToken(HTML_COMMENT); }
    "`" [^`\r\n]+ "`" { return token(TokenType.STRING); }
    "![" [^\]\r\n]* "](" [^)\r\n]* ")" { return token(TokenType.STRING2); }
    "[" [^\]\r\n]+ "](" [^)\r\n]* ")" { return token(TokenType.STRING2); }
    "**" [^*\r\n]+ "**" | "__" [^_\r\n]+ "__" { return token(TokenType.KEYWORD2); }
    "*" [^* \t\r\n] [^*\r\n]* "*" | "_" [^_ \t\r\n] [^_\r\n]* "_"
        { return token(TokenType.KEYWORD2); }
    [^] { }
    <<EOF>> { return null; }
}

<FENCE> {
    ^[ ]{0,3} {Fence} [ \t]* {LineTerminator}? {
        String closing = yytext().stripLeading();
        int count = 0;
        while (count < closing.length() && closing.charAt(count) == fenceCharacter) count++;
        if (count >= fenceLength) return finish(TokenType.STRING);
        extendToken();
    }
    [^\r\n]+|{LineTerminator} { extendToken(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<HTML_COMMENT> {
    "-->" { return finish(TokenType.COMMENT); }
    [^-]+|"-" { extendToken(); }
    <<EOF>> { return unfinished(TokenType.COMMENT); }
}
