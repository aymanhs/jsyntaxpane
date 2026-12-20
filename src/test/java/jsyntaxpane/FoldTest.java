/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.stream.Collectors;
import javax.swing.text.BadLocationException;
import jsyntaxpane.fold.Fold;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

/** The foldable regions found from each grammar's fold block. */
public class FoldTest {
    /** One entry per fold: {@code header-last KIND placeholder}, lines 1 based. */
    private static String folds(String grammar, String text) throws BadLocationException {
        SyntaxDocument doc = new SyntaxDocument(RuleLexer.bundled(grammar).newLexer());
        doc.insertString(0, text, null);
        return doc.getFolds().stream()
                .map(f -> (f.headerLine() + 1) + "-" + (f.lastHidden() + 1) + " " + f.kind() + " " + f.placeholder())
                .collect(Collectors.joining("\n"));
    }

    @Test
    public void javaBlocksCommentsAndImports() throws Exception {
        String text = """
                package p;
                import a.A;
                import a.B;

                import a.C;
                /**
                 * doc
                 */
                class K {
                  void m() {
                    if (x) {
                      y();
                    } else {
                      z();
                    }
                  }
                  int[] a = {
                    1, 2
                  };
                }
                """;
        assertEquals("""
                2-5 IMPORTS …
                6-8 COMMENT …
                9-20 BRACES …}
                10-16 BRACES …}
                11-12 BRACES …
                13-15 BRACES …}
                17-19 BRACES …};""", folds("java", text));
    }

    @Test
    public void pythonIndentAndImports() throws Exception {
        String text = "import os\nimport sys\n\ndef f():\n    x = 1\n\n    if x:\n        pass\n\nclass C:\n    def m(self):\n        return 1\n";
        assertEquals("""
                1-2 IMPORTS …
                4-8 INDENT …
                7-8 INDENT …
                10-12 INDENT …
                11-12 INDENT …""", folds("python", text));
    }

    @Test
    public void goParenImportAndMarkdownSections() throws Exception {
        assertEquals("3-6 IMPORTS …)\n7-9 BRACES …}", folds("go",
                "package p\n\nimport (\n\t\"a\"\n\t\"b\"\n)\nfunc f() {\n\tx()\n}\n"));
        assertEquals("1-4 OUTLINE …\n3-4 OUTLINE …", folds("markdown", "# A\ntext\n## B\nmore\n"));
    }

    @Test
    public void jsonFoldsBracesAndBrackets() throws Exception {
        assertEquals("1-5 BRACES …}\n2-4 BRACKETS …]", folds("json", "{\n \"a\": [\n  1\n ]\n}\n"));
    }

    @Test
    public void collapsedKindsAndLanguagesWithoutFolding() throws Exception {
        assertEquals(java.util.Set.of(Fold.Kind.IMPORTS), RuleLexer.bundled("java").newLexer().fold().collapsed());
        assertTrue(RuleLexer.bundled("c").newLexer().fold().collapsed().isEmpty());
        assertNull(RuleLexer.bundled("plain").newLexer().fold());
        assertEquals("", folds("plain", "a\nb\n"));
    }

    @Test
    public void editsRefreshTheFolds() throws Exception {
        SyntaxDocument doc = new SyntaxDocument(RuleLexer.bundled("java").newLexer());
        doc.insertString(0, "class A {\n}\n", null);
        assertEquals(1, doc.getFolds().size());
        doc.insertString(doc.getLength(), "class B {\n  int x;\n}\n", null);
        assertEquals(2, doc.getFolds().size());
    }

    @Test
    public void headerErrors() {
        String tail = "initial CODE\nstate CODE:\n  otherwise -> skip\n";
        assertError("Expected braces", "fold:\n  gadget\n" + tail);
        assertError("Duplicate fold", "fold:\n  braces\nfold:\n  indent\n" + tail);
        assertError("needs the words", "fold:\n  imports\n" + tail);
    }

    private static void assertError(String message, String grammar) {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> RuleLexer.read(new StringReader(grammar)));
        assertTrue(ex.getMessage().contains(message), ex.getMessage());
    }
}
