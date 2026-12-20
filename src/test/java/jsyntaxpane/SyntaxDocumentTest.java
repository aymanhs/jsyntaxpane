package jsyntaxpane;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.List;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import jsyntaxpane.actions.ActionUtils;
import jsyntaxpane.actions.JumpToPairAction;
import jsyntaxpane.actions.XmlTagCompleteAction;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class SyntaxDocumentTest {

    @Test
    public void changingLexerRefreshesCachesAndFoldsWithoutUndoingText() throws Exception {
        String text = "import a.A;\nimport a.B;\nclass A {}\n# comment\n";
        SyntaxDocument doc = document(RuleLexer.bundled("java").newLexer(), text);
        doc.clearUndos();
        doc.insertString(doc.getLength(), "extra", null);
        var model = jsyntaxpane.fold.FoldModel.of(doc);
        assertTrue(model.isHidden(1));
        assertTrue(doc.getOutline().supported());
        int[] changes = {0};
        doc.addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { changes[0]++; }
        });

        new DefaultSyntaxKit("json").applyLexer(doc);
        assertFalse(model.isHidden(1));
        assertFalse(doc.getOutline().supported());
        assertTrue(doc.canUndo());
        doc.doUndo();
        assertEquals(text, doc.getText(0, doc.getLength()));
        assertTrue(doc.canRedo());

        new DefaultSyntaxKit("python").applyLexer(doc);
        assertEquals(TokenType.COMMENT, doc.getTokenAt(text.indexOf("#")).type());
        new DefaultSyntaxKit("java").applyLexer(doc);
        assertTrue(model.isHidden(1), "The new grammar's default folds are applied");
        assertTrue(doc.canRedo());
        new DefaultSyntaxKit((Lexer) null).applyLexer(doc);
        assertNull(doc.getTokenAt(0));
        assertFalse(doc.getOutline().supported());
        assertTrue(doc.getFolds().isEmpty());
        assertEquals(4, changes[0]);
        doc.doRedo();
        assertEquals(text + "extra", doc.getText(0, doc.getLength()));
    }

    @Test
    public void tokenNeighborsAndPairsHandleEquivalentAndAbsentTokens() throws Exception {
        SyntaxDocument doc = document(RuleLexer.bundled("java").newLexer(), "a (b)");
        Token opening = doc.getTokenAt(2);
        Token equivalent = new Token(opening.type(), opening.start(), opening.length(), (byte) 0);
        assertEquals(doc.getTokenAt(3), doc.getNextToken(equivalent));
        assertEquals(doc.getTokenAt(0), doc.getPrevToken(equivalent));
        assertNull(doc.getNextToken(null));
        assertNull(doc.getPrevToken(new Token(TokenType.IDENTIFIER, 100, 1)));
        assertEquals(doc.getTokenAt(4), doc.getPairFor(opening));

        SyntaxDocument unmatched = document(RuleLexer.bundled("java").newLexer(), ")");
        assertNull(unmatched.getPairFor(new Token(TokenType.OPERATOR, 100, 1, (byte) 1)));
    }

    @Test
    public void tokenLookupUsesFirstEqualTokenAtSameStart() {
        SyntaxDocument doc = new SyntaxDocument(null);
        Token first = new Token(TokenType.TYPE, 0, 3);
        Token duplicate = new Token(TokenType.TYPE, 0, 3, (byte) 1);
        Token sameStart = new Token(TokenType.IDENTIFIER, 0, 1);
        doc.tokens = List.of(sameStart, first, duplicate);
        assertSame(duplicate, doc.getNextToken(first));
        assertSame(sameStart, doc.getPrevToken(duplicate));
    }

    @Test
    public void tokenEqualityAndOrderingIgnorePairValue() {
        Token unpaired = new Token(TokenType.OPERATOR, 3, 1);
        Token paired = new Token(TokenType.OPERATOR, 3, 1, (byte) 2);

        assertEquals(unpaired, paired);
        assertEquals(unpaired.hashCode(), paired.hashCode());
        assertEquals(0, unpaired.compareTo(paired));
        assertNotEquals(unpaired, new Token(TokenType.OPERATOR, 3, 2));
    }

    @Test
    public void tokenEqualityAndComparatorsIncludeKindButIgnoreSymbolFlags() {
        Token token = new Token(TokenType.IDENTIFIER, 3, 1, (byte) 0, (short) 2, Token.SYMBOL_DEFINITION);
        Token otherFlags = new Token(TokenType.IDENTIFIER, 3, 1, (byte) 1, (short) 2, Token.SYMBOL_REFERENCE);
        Token otherKind = new Token(TokenType.IDENTIFIER, 3, 1, (byte) 0, (short) 3, Token.SYMBOL_DEFINITION);

        assertEquals(token, otherFlags);
        assertEquals(token.hashCode(), otherFlags.hashCode());
        assertNotEquals(token, otherKind);
        assertTrue(token.compareTo(otherKind) < 0);
        assertTrue(TokenComparators.LONGEST_FIRST.compare(token, otherKind) < 0);
        assertTrue(TokenComparators.SHORTEST_FIRST.compare(token, otherKind) < 0);
        assertEquals(0, token.compareTo(otherFlags));
        assertEquals(0, new Token(TokenType.IDENTIFIER, 0, 1).kind());
        assertEquals(0, new Token(TokenType.IDENTIFIER, 0, 1, (byte) 1).symbolFlags());
    }

    @Test
    public void serializedTokenRetainsPairValue() throws Exception {
        Token original = new Token(TokenType.OPERATOR, 3, 1, (byte) -2, (short) 12,
                (byte) (Token.SYMBOL_DEFINITION | Token.SYMBOL_FUNCTION));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(original);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            Token restored = (Token) in.readObject();
            assertEquals(original, restored);
            assertEquals(original.pairValue(), restored.pairValue());
            assertEquals(original.kind(), restored.kind());
            assertEquals(original.symbolFlags(), restored.symbolFlags());
        }
    }

    @Test
    public void tokenLookupUsesCharacterOffsets() throws Exception {
        SyntaxDocument empty = document(RuleLexer.bundled("java").newLexer(), "");
        assertNull(empty.getTokenAt(0));
        SyntaxDocument doc = document(RuleLexer.bundled("java").newLexer(), " public class Example{} ");
        assertNull(doc.getTokenAt(-1));
        assertNull(doc.getTokenAt(0));
        assertEquals(new Token(TokenType.KEYWORD, 1, 6), doc.getTokenAt(1));
        assertNull(doc.getTokenAt(13));
        assertEquals(new Token(TokenType.IDENTIFIER, 14, 7), doc.getTokenAt(14));
        assertEquals(new Token(TokenType.IDENTIFIER, 14, 7), doc.getTokenAt(20));
        assertEquals(TokenType.OPERATOR, doc.getTokenAt(21).type());
        assertEquals(TokenType.OPERATOR, doc.getTokenAt(22).type());
        assertNull(doc.getTokenAt(23));
        assertNull(doc.getTokenAt(doc.getLength()));
        assertNull(doc.getTokenAt(doc.getLength() + 1));
        assertEquals(TokenType.OPERATOR, ActionUtils.getTokenAtCaret(doc, 23).type());
        assertNull(ActionUtils.getTokenAtCaret(doc, 24));
        assertNull(ActionUtils.getTokenAtCaret(doc, -1));
    }

    @Test
    public void tokenLookupTracksIncompleteAndEditedCode() throws Exception {
        SyntaxDocument doc = document(RuleLexer.bundled("java").newLexer(), "class Nam");
        assertEquals(new Token(TokenType.IDENTIFIER, 6, 3), doc.getTokenAt(6));
        doc.insertString(doc.getLength(), "e", null);
        assertEquals(new Token(TokenType.IDENTIFIER, 6, 4), doc.getTokenAt(6));
        assertNull(doc.getTokenAt(doc.getLength()));
        doc.remove(6, 4);
        assertNull(doc.getTokenAt(6));

        SyntaxDocument string = document(RuleLexer.bundled("java").newLexer(), "String s = \"unfinished");
        string.getTokenAt(11);
        string.insertString(string.getLength(), "\"", null);
        assertEquals(new Token(TokenType.STRING, 11, 12), string.getTokenAt(11));
    }

    @Test
    public void caretActionsStillWorkAtTokenEnds() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea editor = new JTextArea();
            SyntaxDocument java = new SyntaxDocument(RuleLexer.bundled("java").newLexer());
            editor.setDocument(java);
            editor.setText("re");
            editor.setCaretPosition(2);
            editor.select(0, 2);
            ActionUtils.insertTemplate(editor, "return");
            assertEquals("return", editor.getText());

            editor.setText("( ) ");
            editor.setCaretPosition(3);
            new JumpToPairAction().actionPerformed(editor, java, 3, null);
            assertEquals(0, editor.getCaretPosition());

            SyntaxDocument xml = new SyntaxDocument(RuleLexer.bundled("xml").newLexer());
            editor.setDocument(xml);
            editor.setText("<tag");
            editor.setCaretPosition(4);
            new XmlTagCompleteAction().actionPerformed(editor, xml, 4, null);
            assertEquals("<tag></tag>", editor.getText());
        });
    }

    @Test
    public void highlightsRepresentativeLanguages() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                SyntaxDocument java = document(RuleLexer.bundled("java").newLexer(),
                        "public class Example { String name = \"hello\"; /* note */ }");
                assertToken(java, "public", TokenType.KEYWORD);
                assertToken(java, "Example", TokenType.IDENTIFIER);
                assertToken(java, "String", TokenType.TYPE);
                assertToken(java, "\"hello\"", TokenType.STRING);
                assertToken(java, "/* note */", TokenType.COMMENT);

                SyntaxDocument python = document(RuleLexer.bundled("python").newLexer(),
                        "def greet():\n    return \"hello\" # note");
                assertToken(python, "def", TokenType.KEYWORD);
                assertToken(python, "\"hello\"", TokenType.STRING);
                assertToken(python, "# note", TokenType.COMMENT);

                SyntaxDocument sql = document(RuleLexer.bundled("sql").newLexer(),
                        "SELECT name FROM users WHERE id = 42");
                assertToken(sql, "SELECT", TokenType.KEYWORD);
                assertToken(sql, "FROM", TokenType.KEYWORD);
                assertToken(sql, "42", TokenType.NUMBER);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    public void highlightsModernJavaAndMultilineTextBlocks() throws Exception {
        String text = "sealed interface Shape permits Circle {}\n"
                + "record Circle(int radius) implements Shape {}\n"
                + "var result = switch (value) { default -> 1; };\n"
                + "String block = \"\"\"\npublic class Fake { // text\n"
                + "\\\"\"\" still text\n\"\"\";\nclass Real {}";
        SyntaxDocument doc = document(RuleLexer.bundled("java").newLexer(), text);
        assertToken(doc, "sealed", TokenType.KEYWORD);
        assertToken(doc, "permits", TokenType.KEYWORD);
        assertToken(doc, "record", TokenType.KEYWORD);
        assertToken(doc, "var", TokenType.KEYWORD);
        assertToken(doc, "->", TokenType.OPERATOR);
        int start = text.indexOf("\"\"\"");
        int end = text.lastIndexOf("\"\"\"") + 3;
        Token block = doc.getTokenAt(text.indexOf("public"));
        // a text block is one token per line
        assertEquals(TokenType.STRING, block.type());
        assertEquals(TokenType.STRING, doc.getTokenAt(start).type());
        assertEquals(TokenType.STRING, doc.getTokenAt(end - 1).type());
        assertEquals(TokenType.STRING, doc.getTokenAt(text.indexOf("still text")).type());
        assertEquals(TokenType.KEYWORD, doc.getTokenAt(text.indexOf("class Real")).type());

        doc.remove(end - 3, 3);
        assertEquals(TokenType.STRING, doc.getTokenAt(text.indexOf("public")).type());
        assertEquals(TokenType.STRING, doc.getTokenAt(doc.getLength() - 1).type());
        doc.insertString(end - 3, "\"\"\"", null);
        assertEquals(TokenType.KEYWORD, doc.getTokenAt(text.indexOf("class Real")).type());

        SyntaxDocument identifiers = document(RuleLexer.bundled("java").newLexer(), "to.with(record, var, module);");
        assertToken(identifiers, "to", TokenType.IDENTIFIER);
        assertToken(identifiers, "with", TokenType.IDENTIFIER);
        assertToken(identifiers, "record", TokenType.IDENTIFIER);
        assertToken(identifiers, "var", TokenType.IDENTIFIER);
        assertToken(identifiers, "module", TokenType.IDENTIFIER);

        SyntaxDocument numbers = document(RuleLexer.bundled("java").newLexer(),
                "0b1010_0101 1_000L 0xCA_FE 0x1.fp3 1_2.3_4e1_0");
        for (String number : new String[]{"0b1010_0101", "1_000L", "0xCA_FE", "0x1.fp3", "1_2.3_4e1_0"}) {
            assertToken(numbers, number, TokenType.NUMBER);
        }
    }

    @Test
    public void editsUndoAndRedoUpdateTextAndTokens() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                SyntaxDocument doc = document(RuleLexer.bundled("java").newLexer(), "int value = 42;");
                doc.clearUndos();

                doc.insertString(0, "// ", null);
                assertToken(doc, "// int value = 42;", TokenType.COMMENT);
                assertTrue(doc.canUndo());

                doc.doUndo();
                assertEquals("int value = 42;", text(doc));
                assertToken(doc, "int", TokenType.KEYWORD);
                assertTrue(doc.canRedo());

                doc.doRedo();
                assertEquals("// int value = 42;", text(doc));
                assertToken(doc, "// int value = 42;", TokenType.COMMENT);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    public void matchesNestedBracketsAndHandlesUnmatchedBrackets() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                SyntaxDocument doc = document(RuleLexer.bundled("java").newLexer(), "call(one(two), three)");
                Token outer = doc.getTokenAt(4);
                Token inner = doc.getTokenAt(8);
                assertEquals(20, doc.getPairFor(outer).start());
                assertEquals(12, doc.getPairFor(inner).start());
                assertEquals(4, doc.getPairFor(doc.getTokenAt(20)).start());

                doc.remove(20, 1);
                assertNull(doc.getPairFor(doc.getTokenAt(4)));
                assertEquals(12, doc.getPairFor(doc.getTokenAt(8)).start());
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    public void preservesTokenOffsetsAfterUnicodeAndTabEdits() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                SyntaxDocument doc = document(RuleLexer.bundled("java").newLexer(), "String \u540d = \"caf\u00e9\";\nint count = 2;");
                assertToken(doc, "\u540d", TokenType.IDENTIFIER);
                assertToken(doc, "\"caf\u00e9\"", TokenType.STRING);
                assertToken(doc, "count", TokenType.IDENTIFIER);

                doc.insertString(0, "\t", null);
                assertToken(doc, "\u540d", TokenType.IDENTIFIER);
                assertToken(doc, "count", TokenType.IDENTIFIER);
                doc.remove(0, 1);
                assertToken(doc, "count", TokenType.IDENTIFIER);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    private static SyntaxDocument document(Lexer lexer, String text) throws Exception {
        SyntaxDocument doc = new SyntaxDocument(lexer);
        doc.insertString(0, text, null);
        return doc;
    }

    private static String text(SyntaxDocument doc) throws Exception {
        return doc.getText(0, doc.getLength());
    }

    private static void assertToken(SyntaxDocument doc, String value, TokenType type) throws Exception {
        int offset = text(doc).indexOf(value);
        assertTrue(offset >= 0, "Missing text: " + value);
        Token token = doc.getTokenAt(offset + value.length() / 2);
        assertNotNull(token, "Missing token: " + value);
        assertEquals(type, token.type(), value);
        assertEquals(offset, token.start(), value);
        assertEquals(value.length(), token.length(), value);
    }
}
