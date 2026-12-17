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
%class RustLexer
%extends DefaultJFlexLexer
%final
%unicode
%char
%type Token
%state STRING, RAW, BLOCK_COMMENT

%{
    private int rawHashes;
    private int commentDepth;

    public RustLexer() { super(); }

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
Digits = [0-9] [0-9_]*
HexDigits = [0-9a-fA-F] [0-9a-fA-F_]*
Exponent = [eE] [+-]? {Digits}
Suffix = "u8"|"u16"|"u32"|"u64"|"u128"|"usize"|"i8"|"i16"|"i32"|"i64"|"i128"|"isize"|"f32"|"f64"
Number = (0[xX] {HexDigits} | 0[oO] [0-7][0-7_]* | 0[bB] [01][01_]* |
          {Digits} ("." {Digits})? {Exponent}?) {Suffix}?
Escape = \\ ("u{" [0-9a-fA-F_]+ "}" | "x" [0-9a-fA-F]{2} | [^\r\n])
Character = "b"? "'" ([^\\'\r\n] | {Escape}) "'"

%%

<YYINITIAL> {
    "as"|"async"|"await"|"break"|"const"|"continue"|"crate"|"dyn"|"else"|
    "enum"|"extern"|"false"|"fn"|"for"|"if"|"impl"|"in"|"let"|"loop"|
    "match"|"mod"|"move"|"mut"|"pub"|"ref"|"return"|"self"|"Self"|"static"|
    "struct"|"super"|"trait"|"true"|"type"|"unsafe"|"use"|"where"|"while"
        { return token(TokenType.KEYWORD); }
    "bool"|"char"|"str"|"u8"|"u16"|"u32"|"u64"|"u128"|"usize"|
    "i8"|"i16"|"i32"|"i64"|"i128"|"isize"|"f32"|"f64"
        { return token(TokenType.TYPE); }
    ("r"|"br"|"cr") "#"* "\"" {
        String opening = yytext();
        rawHashes = 0;
        for (int i = 0; i < opening.length(); i++) if (opening.charAt(i) == '#') rawHashes++;
        tokenStart = yychar; tokenLength = yylength(); yybegin(RAW);
    }
    "r#" {Identifier} { return token(TokenType.IDENTIFIER); }
    {Character} { return token(TokenType.STRING); }
    "'" {Identifier} { return token(TokenType.TYPE2); }
    "b"? "\""|"c" "\"" { tokenStart = yychar; tokenLength = yylength(); yybegin(STRING); }
    {Identifier} "!" { return token(TokenType.KEYWORD2); }
    {Identifier} { return token(TokenType.IDENTIFIER); }
    {Number} { return token(TokenType.NUMBER); }
    "//" [^\r\n]* { return token(TokenType.COMMENT); }
    "/*" { tokenStart = yychar; tokenLength = yylength(); commentDepth = 1; yybegin(BLOCK_COMMENT); }
    "(" { return token(TokenType.OPERATOR, 1); }
    ")" { return token(TokenType.OPERATOR, -1); }
    "[" { return token(TokenType.OPERATOR, 2); }
    "]" { return token(TokenType.OPERATOR, -2); }
    "{" { return token(TokenType.OPERATOR, 3); }
    "}" { return token(TokenType.OPERATOR, -3); }
    "..="|"..."|".."|"::"|"->"|"=>"|"=="|"!="|"<="|">="|"&&"|"||"|
    "<<="|">>="|"+="|"-="|"*="|"/="|"%="|"&="|"|="|"^="|"<<"|">>"|
    "+"|"-"|"*"|"/"|"%"|"&"|"|"|"^"|"<"|">"|"="|"!"|"."|","|";"|":"|"?"|"@"|"#"
        { return token(TokenType.OPERATOR); }
    [ \t\f]+|{LineTerminator} { }
    [^] { }
    <<EOF>> { return null; }
}

<STRING> {
    "\"" { return finish(TokenType.STRING); }
    \\([^\r\n]|{LineTerminator}) { tokenLength += yylength(); }
    [^\\\"]+|\\ { tokenLength += yylength(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<RAW> {
    "\"" "#"* {
        int hashes = yylength() - 1;
        if (hashes >= rawHashes) {
            yypushback(hashes - rawHashes);
            return finish(TokenType.STRING);
        }
        tokenLength += yylength();
    }
    [^\"]+ { tokenLength += yylength(); }
    <<EOF>> { return unfinished(TokenType.STRING); }
}

<BLOCK_COMMENT> {
    "/*" { commentDepth++; tokenLength += yylength(); }
    "*/" {
        if (--commentDepth == 0) return finish(TokenType.COMMENT);
        tokenLength += yylength();
    }
    [^*/]+|"*"|"/" { tokenLength += yylength(); }
    <<EOF>> { return unfinished(TokenType.COMMENT); }
}
