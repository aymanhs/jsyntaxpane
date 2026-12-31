/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

/**
 * What the bundled grammars should produce for small snippets of their language. Unlike the
 * parity samples these do not compare with the old JFlex lexers, they state what is right.
 */
public class GrammarTest {
    /** Non-default tokens as "TYPE:text", adjacent tokens of one type merged. */
    static List<String> tokens(String lang, String text) {
        List<Token> tokens = new ArrayList<>();
        RuleLexer.bundled(lang).newLexer().parse(new Segment(text.toCharArray(), 0, text.length()), 0, tokens);
        List<String> out = new ArrayList<>();
        TokenType last = null;
        int lastEnd = -1;
        for (Token token : tokens) {
            String part = text.substring(token.start(), Math.min(token.end(), text.length()));
            if (token.type() == TokenType.DEFAULT || part.isBlank()) {
                last = null;
                continue;
            }
            if (token.type() == last && token.start() == lastEnd) {
                out.set(out.size() - 1, out.get(out.size() - 1) + part);
            } else {
                out.add(token.type() + ":" + part);
            }
            last = token.type();
            lastEnd = token.end();
        }
        return out;
    }

    /** The expected tokens must appear in this order (other tokens may sit between them). */
    static void check(String lang, String text, String... expected) {
        List<String> actual = tokens(lang, text);
        int at = 0;
        for (String want : expected) {
            int found = actual.subList(at, actual.size()).indexOf(want);
            assertTrue(found >= 0, lang + ": expected " + want + " after " + at + " in " + actual);
            at += found + 1;
        }
    }

    /** The token list must be exactly this. */
    static void exact(String lang, String text, String... expected) {
        assertEquals(List.of(expected), tokens(lang, text), lang + ": " + text);
    }

    @Test
    public void javaKeywordsAndIdentifierBoundaries() {
        exact("java", "assert ready;", "KEYWORD:assert", "IDENTIFIER:ready", "OPERATOR:;");
        exact("java", "int sealedclass = 0;", "KEYWORD:int", "IDENTIFIER:sealedclass", "OPERATOR:=",
                "NUMBER:0", "OPERATOR:;");
        exact("java", "int record = 1;", "KEYWORD:int", "IDENTIFIER:record", "OPERATOR:=",
                "NUMBER:1", "OPERATOR:;");
        exact("java", "@interfaceFoo", "ANNOTATION:@interfaceFoo");
        exact("java", "@interface$Foo", "ANNOTATION:@interface$Foo");
        check("java", "sealed class A {}", "KEYWORD:sealed", "KEYWORD:class", "IDENTIFIER:A");
        check("java", "non-sealed class A {}", "KEYWORD:non-sealed", "KEYWORD:class", "IDENTIFIER:A");
    }

    @Test
    public void javaWarningAndErrorNamesAreConstants() {
        exact("java", "Level.WARNING", "IDENTIFIER:Level", "OPERATOR:.", "CONSTANT:WARNING");
        exact("java", "Level.ERROR", "IDENTIFIER:Level", "OPERATOR:.", "CONSTANT:ERROR");
    }

    @Test
    public void languageSpecificTypeParametersKeepSeparateTokens() {
        exact("go", "type Box[T any] struct {}", "KEYWORD:type", "IDENTIFIER:Box", "OPERATOR:[",
                "IDENTIFIER:T", "TYPE:any", "OPERATOR:]", "KEYWORD:struct", "OPERATOR:{}");
        check("typescript", "type Box<T> = T;", "KEYWORD2:type", "TYPE:Box", "OPERATOR:<",
                "TYPE:T", "OPERATOR:>", "OPERATOR:=", "TYPE:T");
        check("typescript", "function f<T>(x: T): T {}", "KEYWORD:function", "FUNCTION:f",
                "OPERATOR:<", "TYPE:T", "OPERATOR:>(", "IDENTIFIER:x", "TYPE:T");
        check("typescript", "function f(x: Value): Value {}", "KEYWORD:function", "IDENTIFIER:x", "TYPE:Value");
        check("rust", "union Box<T> where T: Copy { x: T }", "KEYWORD:union", "IDENTIFIER:Box");
        check("rust", "union Box { x: i32 }", "KEYWORD:union", "IDENTIFIER:Box");
        check("rust", "let union = 1;", "IDENTIFIER:union");
    }

    @Test
    public void groovy() {
        check("groovy", "def x = \"hi $name and ${a + 1} end\"",
                "KEYWORD:def", "IDENTIFIER:x", "STRING:\"hi ", "STRING2:$name", "STRING: and ", "STRING2:${",
                "IDENTIFIER:a", "NUMBER:1", "STRING2:}", "STRING: end\"");
        check("groovy", "def r = ~/ab+c/; y = a / b / c", "REGEX:/ab+c/", "IDENTIFIER:a", "OPERATOR:/", "IDENTIFIER:b",
                "OPERATOR:/", "IDENTIFIER:c");
        check("groovy", "x = '''multi\nline''' + 12G + 0x1F", "STRING:'''multi", "STRING:line'''", "NUMBER:12G", "NUMBER:0x1F");
        check("groovy", "a?.b ?: c <=> d", "OPERATOR:?.", "OPERATOR:?:", "OPERATOR:<=>");
        check("groovy", "@Field int n // c", "ANNOTATION:@Field", "KEYWORD:int", "COMMENT:// c");
    }

    @Test
    public void scala() {
        check("scala", "val s = s\"hi $name and ${a + 1}\"", "KEYWORD:val", "STRING:s\"hi ", "STRING2:$name", "STRING: and ",
                "STRING2:${", "IDENTIFIER:a", "NUMBER:1", "STRING2:}", "STRING:\"");
        check("scala", "/* a /* nested */ still */ def f = x => x", "COMMENT:/* a /* nested */ still */", "KEYWORD:def");
        check("scala", "case class P(c: Char = 'a', s: Symbol = 'sym)", "KEYWORD:case", "KEYWORD:class", "STRING:'a'",
                "STRING2:'sym");
        check("scala", "xs.map(_ + 1) :+ 2L // end", "KEYWORD:_", "OPERATOR:+", "NUMBER:1", "OPERATOR::+", "NUMBER:2L");
        check("scala", "given Ordering[Int] = ???", "KEYWORD2:given");
    }

    @Test
    public void ruby() {
        check("ruby", "def save!(x) puts \"a #{x + 1} b\" end", "KEYWORD:def", "IDENTIFIER:save!", "KEYWORD:puts".replace("KEYWORD", "IDENTIFIER"),
                "STRING:\"a ", "STRING2:#{", "IDENTIFIER:x", "NUMBER:1", "STRING2:}", "STRING: b\"", "KEYWORD:end");
        check("ruby", "h = {a: 1, :b => 2, 'c' => /x+/i}; y = a / b / c", "STRING2:a", "STRING2::b", "REGEX:/x+/i",
                "IDENTIFIER:a", "OPERATOR:/", "IDENTIFIER:b", "OPERATOR:/", "IDENTIFIER:c");
        check("ruby", "puts /ab/ =~ s", "IDENTIFIER:puts", "REGEX:/ab/", "OPERATOR:=~");
        check("ruby", "x = <<~EOS\n  text #{1}\n  EOS\nafter", "STRING:<<~EOS", "STRING:  text ", "STRING2:#{", "STRING:  EOS", "IDENTIFIER:after");
        check("ruby", "w = %w[a b] + %r{x/y}i + %(p)", "STRING:%w[a b]", "REGEX:%r{x/y}i", "OPERATOR:+", "STRING:%(p)");
        check("ruby", "=begin\nnote\n=end\nclass Foo < Bar; @x = $g; end", "COMMENT:=begin", "COMMENT:=end", "KEYWORD:class", "TYPE:Foo", "TYPE:Bar", "TYPE2:@x", "TYPE2:$g");
        check("ruby", "a = 1 # c\n__END__\nignored", "COMMENT:# c", "COMMENT:__END__", "COMMENT:ignored");
    }

    @Test
    public void lua() {
        check("lua", "local s = [==[long ]] text]==] -- c\nx = 0x1F + 1.5e3 .. 'a\\n' ~= y", "KEYWORD:local", "STRING:[==[long ]] text]==]",
                "COMMENT:-- c", "NUMBER:0x1F", "NUMBER:1.5e3", "OPERATOR:..", "STRING:'a", "OPERATOR:~=", "IDENTIFIER:y");
        check("lua", "--[[ multi\nline ]] return nil", "COMMENT:--[[ multi", "COMMENT:line ]]", "KEYWORD:return", "KEYWORD:nil");
    }

    @Test
    public void clojure() {
        check("clojure", "(defn f [x] ; c\n  (if (> x 1) :yes \"no\" \\a #\"r+\" 1/2 2N))", "OPERATOR:(", "KEYWORD:defn", "IDENTIFIER:f",
                "COMMENT:; c", "KEYWORD:if", "STRING2::yes", "STRING:\"no\"", "STRING:\\a", "REGEX:#\"r+\"", "NUMBER:1/2", "NUMBER:2N");
        check("clojure", "#{1 2} #_ignored {:a 'b}", "OPERATOR:#{", "NUMBER:1", "OPERATOR:#_", "STRING2::a", "OPERATOR:'");
    }

    @Test
    public void dosbatch() {
        check("dosbatch", "@ECHO OFF\nREM comment\n:label\nSET X=%1 & echo Hi %X% !Y! >nul\nIF EXIST \"a b\" goto :eof",
                "KEYWORD:@ECHO", "STRING: OFF", "COMMENT:REM comment", "TYPE3::label", "KEYWORD:SET", "KEYWORD2:%1",
                "OPERATOR:&", "KEYWORD:echo", "STRING2:%X%", "STRING2:!Y!", "KEYWORD:IF", "KEYWORD:EXIST", "STRING:\"a b\"", "KEYWORD:goto");
    }

    @Test
    public void tal() {
        check("tal", "PROC p(x); INT x; BEGIN ! comment ! x := %H1F + 3; -- c\n END;", "KEYWORD:PROC", "TYPE:INT", "KEYWORD:BEGIN",
                "COMMENT:! comment !", "OPERATOR::=", "NUMBER:%H1F", "COMMENT:-- c", "KEYWORD:END");
    }

    @Test
    public void xml() {
        check("xml", "<?xml version=\"1.0\"?>\n<!DOCTYPE a [<!ENTITY e \"v\">]>\n<a x='1' y=\"&amp;\n2\"><b/>t &lt; <![CDATA[<c>]]><!-- k --></a>",
                "TYPE2:<?xml", "IDENTIFIER:version=", "STRING:\"1.0\"", "TYPE2:<!DOCTYPE", "TYPE2:<!ENTITY", "TYPE:<a",
                "IDENTIFIER:x=", "STRING:'1'", "KEYWORD2:&amp;", "STRING:2\"", "TYPE:><b/>", "KEYWORD2:&lt;",
                "COMMENT2:<![CDATA[", "COMMENT:<c>", "COMMENT2:]]><!--", "TYPE:</a>");
    }

    @Test
    public void xpath() {
        check("xpath", "/a/b[position() = 1 and @id != $v]//ancestor::c | count(d) div 2 (: note (: nested :) :)",
                "IDENTIFIER:a", "IDENTIFIER:b", "KEYWORD2:position", "KEYWORD:and", "OPERATOR:@", "IDENTIFIER:id", "IDENTIFIER:$v",
                "TYPE:ancestor", "KEYWORD2:count", "KEYWORD:div", "NUMBER:2", "COMMENT:(: note (: nested :) :)");
        check("xpath", "/and/or", "IDENTIFIER:and", "IDENTIFIER:or");
    }

    @Test
    public void syntaxFiles() {
        exact("syntax", "generics", "IDENTIFIER:generics");
        check("syntax", "# c\nlanguage \"X\"\nkind \"v\" = 1\nstate CODE:\n  words ignorecase \"a b\" -> KEYWORD, kind \"v\" # t\n"
                + "  /re+\\/x/i -> STRING, enter OTHER(1, ^2) balanced\n  include BASE\n  eol -> pop, unless after kind \"v\"",
                "COMMENT:# c", "KEYWORD:language", "STRING:\"X\"", "KEYWORD:kind", "NUMBER:1", "KEYWORD:state", "TYPE:CODE",
                "KEYWORD:words", "KEYWORD:ignorecase", "STRING:\"a b\"", "OPERATOR:->", "KEYWORD2:KEYWORD", "KEYWORD:kind",
                "COMMENT:# t", "REGEX:/re+\\/x/i", "KEYWORD2:STRING", "KEYWORD:enter", "TYPE:OTHER", "NUMBER:1", "NUMBER:^2",
                "KEYWORD:balanced", "KEYWORD:include", "TYPE:BASE", "KEYWORD:eol", "KEYWORD:pop", "KEYWORD:unless");
        check("syntax", "state CODE:\n  pairs OPERATOR:\n    \"(\" \")\"",
                "KEYWORD:state", "TYPE:CODE", "KEYWORD:pairs", "KEYWORD2:OPERATOR", "STRING:\"(\"", "STRING:\")\"");
        check("syntax", "patterns:\n  name /[a-z]+/\nstate CODE:\n  /{{name}}/ -> IDENTIFIER",
                "KEYWORD:patterns", "IDENTIFIER:name", "REGEX:/[a-z]+/", "REGEX:/{{name}}/");
        check("syntax", "state NAME:\n  exits:\n    /[a-z]+/ -> TYPE\n    unmatched -> retry\n    eol",
                "KEYWORD:exits", "REGEX:/[a-z]+/", "KEYWORD:unmatched", "KEYWORD:retry", "KEYWORD:eol");
    }

    @Test
    public void genericKitNeedsNoLanguageClass() {
        DefaultSyntaxKit kit = new DefaultSyntaxKit("python");
        javax.swing.text.Document doc = kit.createDefaultDocument();
        assertTrue(doc instanceof SyntaxDocument);
        assertThrows(IllegalArgumentException.class, () -> new DefaultSyntaxKit("no-such-grammar"));
    }

    @Test
    public void contentTypesMapToGrammarsWithoutKitClasses() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            javax.swing.JEditorPane editor = new javax.swing.JEditorPane();
            editor.setContentType("text/cpp");
            DefaultSyntaxKit cpp = (DefaultSyntaxKit) editor.getEditorKit();
            assertEquals("text/cpp", cpp.getContentType());
            assertEquals("jsyntaxpane.syntaxkits.GrammarKit", cpp.getClass().getName());
            // C++ inherits C's configuration through "Extends"
            assertEquals(DefaultSyntaxKit.getConfig("c").getString("Style.KEYWORD"),
                    cpp.getConfig().getString("Style.KEYWORD"));
            editor.setContentType("text/js");
            assertEquals("text/js", editor.getContentType());
            editor.setContentType("text/python");
            assertNotEquals(cpp.getClass(), editor.getEditorKit().getClass());
            editor.setText("def f(): pass");
            assertEquals(TokenType.KEYWORD, ((SyntaxDocument) editor.getDocument()).getTokenAt(0).type());
        });
    }

    @Test
    public void userGrammarRegistersByContentType() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        RuleLexer.Definition mine = RuleLexer.read(new java.io.StringReader(
                "state CODE:\n  word \"let\" -> KEYWORD\n  otherwise -> skip\n"));
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.registerSyntax("text/mine", "mine", mine);
            javax.swing.JEditorPane editor = new javax.swing.JEditorPane();
            editor.setContentType("text/mine");
            editor.setText("let");
            assertEquals(TokenType.KEYWORD, ((SyntaxDocument) editor.getDocument()).getTokenAt(0).type());
            assertTrue(java.util.Arrays.asList(DefaultSyntaxKit.getContentTypes()).contains("text/mine"));
        });
    }

    @Test
    public void playgroundTemplateIsAValidGrammar() throws Exception {
        RuleLexer.Definition definition = RuleLexer.read(new java.io.StringReader(GrammarPlayground.TEMPLATE));
        String text = "if x 1.5 # hi";
        List<Token> tokens = new ArrayList<>();
        definition.newLexer().parse(new Segment(text.toCharArray(), 0, text.length()), 0, tokens);
        assertEquals(TokenType.KEYWORD, tokens.get(0).type());
        assertTrue(tokens.stream().anyMatch(t -> t.type() == TokenType.NUMBER));
        assertEquals(TokenType.COMMENT, tokens.get(tokens.size() - 1).type());
    }
}
