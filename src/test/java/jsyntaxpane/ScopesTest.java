/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import jsyntaxpane.lexers.RuleLexer;
import jsyntaxpane.outline.Symbols;
import org.junit.jupiter.api.Test;

/** Local scopes: which tokens mean the same local variable. */
public class ScopesTest {
    private static SyntaxDocument doc(String grammar, String text) throws Exception {
        SyntaxDocument doc = new SyntaxDocument(RuleLexer.bundled(grammar).newLexer());
        doc.insertString(0, text, null);
        return doc;
    }

    /** The lines (1-based) of the usages of the n-th occurrence (0-based) of the word. */
    private static List<Integer> usageLines(SyntaxDocument doc, String word, int nth) throws Exception {
        String text = doc.getText(0, doc.getLength());
        int at = -1;
        for (int i = 0; i <= nth; i++) {
            at = text.indexOf(word, at + 1);
        }
        Symbols.Target target = Symbols.resolve(doc, at);
        List<Integer> lines = new ArrayList<>();
        for (int offset : Symbols.usages(doc, target)) {
            lines.add(doc.getDefaultRootElement().getElementIndex(offset) + 1);
        }
        return lines;
    }

    private static final String JAVA = """
            class A {
                int x;
                void m(String s, List<String> xs) {
                    int x = 1;
                    for (String t : xs) {
                        x += t.length() + s.length();
                    }
                    { int s2 = x; }
                    this.x = x;
                    foo.x = 3;
                }
                void n() {
                    x = 2;
                }
            }
            """;

    @Test
    public void javaLocalIsNotTheField() throws Exception {
        SyntaxDocument doc = doc("java", JAVA);
        // local x on line 4: declaration, x += (6), s2 = x (8), = x (9); not the field, this.x or foo.x
        assertEquals(List.of(4, 6, 8, 9), usageLines(doc, "x = 1", 0));
    }

    @Test
    public void javaParametersAndLoopVariables() throws Exception {
        SyntaxDocument doc = doc("java", JAVA);
        assertEquals(List.of(3, 6), usageLines(doc, "s,", 0));
        assertEquals(List.of(3, 5), usageLines(doc, "xs", 0));
        assertEquals(List.of(5, 6), usageLines(doc, "t :", 0));
    }

    @Test
    public void fieldIsNotLocal() throws Exception {
        SyntaxDocument doc = doc("java", JAVA);
        Symbols.Target field = Symbols.resolve(doc, JAVA.indexOf("x;"));
        assertNull(field.local());
        Symbols.Target use = Symbols.resolve(doc, JAVA.indexOf("x = 2"));
        assertNull(use.local());
    }

    @Test
    public void goShortDeclarations() throws Exception {
        SyntaxDocument doc = doc("go", """
                package main

                var g = 1

                func f() {
                    a, b := 1, 2
                    if a > 0 {
                        b := a
                        _ = b
                    }
                    _ = b
                }
                """);
        assertEquals(List.of(6, 7, 8), usageLines(doc, "a,", 0));
        assertEquals(List.of(6, 11), usageLines(doc, "b :=", 0));
        assertEquals(List.of(8, 9), usageLines(doc, "b := a", 0));
        assertTrue(Symbols.resolve(doc, doc.getText(0, doc.getLength()).indexOf("g =")).local() == null);
    }

    @Test
    public void otherGrammars() throws Exception {
        assertEquals(List.of(2, 3), usageLines(doc("javascript", "function f(a) {\n  let v = a;\n  v++;\n  { let v = 2;\n    v++; }\n}\n"), "v = a", 0));
        assertEquals(List.of(2, 3), usageLines(doc("rust", "fn f() {\n    let mut n = 1;\n    n += 1;\n}\n"), "n =", 0));
        assertEquals(List.of(2, 3), usageLines(doc("kotlin", "fun f() {\n    val n = 1\n    n + 1\n}\n"), "n =", 0));
        assertEquals(List.of(1, 2, 3), usageLines(doc("c", "int f(int a) {\n  int b = a;\n  return a + b;\n}\n"), "a)", 0));
    }
}
