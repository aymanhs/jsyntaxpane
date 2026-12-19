package jsyntaxpane;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Tests of the rule-lexer language features: include, captured state, conditions, ignorecase, import. */
public class RuleLexerFeaturesTest {
    static RuleLexer.Definition read(String grammar) throws Exception {
        return RuleLexer.read(new StringReader(grammar));
    }

    /** Lexes text and returns "TYPE:text" for each token, in order. */
    static List<String> lex(RuleLexer.Definition definition, String text) throws Exception {
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, text, null);
        List<String> seen = new ArrayList<>();
        for (Token token : doc.tokens) {
            seen.add(token.type() + ":" + text.substring(token.start(), token.end()));
        }
        return seen;
    }

    @Test
    public void includeSharesRulesInPlace() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  /[ \\t]+/ -> skip
                  "(" -> OPERATOR, push INNER
                  include COMMON
                  otherwise -> skip
                state INNER:
                  ")" -> OPERATOR, pop
                  "x" -> KEYWORD
                  include COMMON
                  /[a-z]+/ -> TYPE
                  otherwise -> skip
                state COMMON:
                  /[0-9]+/ -> NUMBER
                  "x" -> IDENTIFIER
                """);
        // In INNER the own "x" rule wins; after include, /[a-z]+/ only sees what COMMON did not take.
        assertEquals(List.of("OPERATOR:(", "KEYWORD:x", "NUMBER:12", "TYPE:abc", "OPERATOR:)", "IDENTIFIER:x"),
                lex(definition, "(x 12 abc) x"));
    }

    @Test
    public void includeRejectsCyclesUnknownStatesAndUnreachableRules() {
        assertThrows(IllegalArgumentException.class, () -> read("""
                state A:
                  include B
                state B:
                  include A
                """));
        assertThrows(IllegalArgumentException.class, () -> read("state A:\n include NOPE\n"));
        // COMMON ends in otherwise, so a rule after the include can never match
        assertThrows(IllegalArgumentException.class, () -> read("""
                state A:
                  include B
                  "x" -> KEYWORD
                state B:
                  otherwise -> skip
                """));
    }

    private static final String RAW = """
            state CODE:
              /r(#*)"/ -> STRING, push RAW(1)
              /[a-z]+/ -> IDENTIFIER
              otherwise -> skip
            state RAW:
              "\\"${1}" -> STRING, pop
              otherwise -> STRING
            """;

    @Test
    public void capturedArgumentsCloseOnlyWithTheSameDelimiter() throws Exception {
        RuleLexer.Definition definition = read(RAW);
        String text = "a r##\"x\"# y\"# z\"## b r\"p\" c";
        assertEquals(List.of("IDENTIFIER:a", "STRING:r##\"", "STRING:x\"# y\"# z", "STRING:\"##", "IDENTIFIER:b",
                "STRING:r\"", "STRING:p", "STRING:\"", "IDENTIFIER:c"), lex(definition, text));
        // the argument survives line breaks, and incremental edits agree with a full lex
        String multi = "r#\"one\ntwo \"quoted\"\nthree\"# done";
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, multi, null);
        doc.insertString(1, "#", null);   // r## : now "# no longer closes
        doc.remove(1, 1);
        doc.insertString(multi.length(), " r\"q\"", null);
        List<String> incremental = new ArrayList<>();
        String now = doc.getText(0, doc.getLength());
        for (Token token : doc.tokens) {
            incremental.add(token.type() + ":" + now.substring(token.start(), token.end()));
        }
        assertEquals(lex(definition, now), incremental);
        assertTrue(incremental.contains("IDENTIFIER:done"));
    }

    @Test
    public void capturedArgumentsWorkForHeredocsAndLiterals() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  /<<-?(["']?)([A-Za-z_]+)\\1/ -> OPERATOR, push HEREDOC(2)
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> skip
                state HEREDOC:
                  /^[ \\t]*${1}$/ -> OPERATOR, pop
                  otherwise -> STRING
                """);
        assertEquals(List.of("IDENTIFIER:cat", "OPERATOR:<<'EOS'", "STRING:body EOS stays", "STRING:EOSX",
                "OPERATOR:  EOS", "IDENTIFIER:after"), lex(definition, "cat <<'EOS'\nbody EOS stays\nEOSX\n  EOS\nafter"));
        assertThrows(IllegalArgumentException.class, () -> read("state A:\n /x/ -> KEYWORD, push A(2)\n"));
        assertThrows(IllegalArgumentException.class, () -> read("state A:\n \"x\" -> KEYWORD, push A(1)\n"));
    }

    @Test
    public void conditionsLookAtThePreviousSignificantToken() throws Exception {
        RuleLexer.Definition definition = read("""
                kind "close" = 1
                state CODE:
                  /[ \\t]+/ -> skip
                  /\\/\\*.*?\\*\\// -> COMMENT
                  /[0-9]+|[a-z]+/ -> IDENTIFIER
                  ")" -> OPERATOR, kind "close"
                  "(" -> OPERATOR
                  /\\/[a-z]+\\// -> REGEX, unless after IDENTIFIER kind "close"
                  "/" -> OPERATOR
                  otherwise -> skip
                """);
        // regex is allowed at the start, after '(' and after an operator; not after a name or ')',
        // and a comment in between does not count
        assertEquals(List.of("REGEX:/ab/", "IDENTIFIER:x", "OPERATOR:/", "IDENTIFIER:y", "OPERATOR:/",
                "OPERATOR:(", "REGEX:/cd/", "OPERATOR:)", "OPERATOR:/", "IDENTIFIER:z", "COMMENT:/* c */", "OPERATOR:/",
                "IDENTIFIER:q", "OPERATOR:/"),
                lex(definition, "/ab/ x /y/ (/cd/) /z/* c */ /q/"));
        assertThrows(IllegalArgumentException.class, () -> read("state A:\n \"x\" -> KEYWORD, after STRING\n"
                + " \"y\" -> KEYWORD, unless after kind \"nope\"\n"));
    }

    @Test
    public void ignorecaseForWordsAndRegexes() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  words ignorecase "select from Where" -> KEYWORD
                  /(?:begin|end)\\b/i -> KEYWORD2
                  /n'[a-z]*'/i -> STRING
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> skip
                """);
        assertEquals(List.of("KEYWORD:SELECT", "KEYWORD:From", "KEYWORD:wHeRe", "IDENTIFIER:selects", "KEYWORD2:BEGIN",
                "KEYWORD2:End", "STRING:N'abC'", "KEYWORD:select"),
                lex(definition, "SELECT From wHeRe selects BEGIN End N'abC' select"));
    }

    private static RuleLexer.Imports grammars(java.util.Map<String, String> files) {
        return name -> files.containsKey(name) ? new StringReader(files.get(name)) : null;
    }

    @Test
    public void importedGrammarsEmbedAndKeepTheirOwnStates() throws Exception {
        java.util.Map<String, String> files = java.util.Map.of("script", """
                kind "fn" = 7
                initial CODE
                state CODE:
                  /[ \\t]+/ -> skip
                  words "var function" -> KEYWORD, kind "fn"
                  "\\"" -> STRING, push STR
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> skip
                state STR:
                  "\\"" -> STRING, pop
                  otherwise -> STRING
                """);
        RuleLexer.Definition definition = RuleLexer.read(new StringReader("""
                import "script" as js
                kind "tag" = 1
                state HTML:
                  "<script>" -> KEYWORD2, kind "tag", push SCRIPT
                  /[a-z]+/ -> DEFAULT
                  otherwise -> skip
                state SCRIPT:
                  "</script>" -> KEYWORD2, pop
                  include js
                """), grammars(files));
        String text = "ab <script>var x = \"s\n</script>\"; y</script> cd";
        // the string state of the embedded grammar spans the (fake) closing tag, like any string would
        assertEquals(List.of("DEFAULT:ab", "KEYWORD2:<script>", "KEYWORD:var", "IDENTIFIER:x", "STRING:\"", "STRING:s",
                "STRING:</script>", "STRING:\"", "IDENTIFIER:y", "KEYWORD2:</script>", "DEFAULT:cd"),
                lex(definition, text));
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, "<script>var", null);
        assertEquals(7, doc.tokens.get(1).kind());
        assertEquals(1, doc.tokens.get(0).kind());
    }

    @Test
    public void importsRejectUnknownCircularAndBadReferences() {
        assertThrows(IllegalArgumentException.class, () -> RuleLexer.read(
                new StringReader("import \"nope\" as n\nstate A:\n otherwise -> skip\n"), grammars(java.util.Map.of())));
        java.util.Map<String, String> cycle = java.util.Map.of(
                "a", "import \"b\" as b\nstate A:\n otherwise -> skip\n",
                "b", "import \"a\" as a\nstate B:\n otherwise -> skip\n");
        assertThrows(IllegalArgumentException.class, () -> RuleLexer.read(
                new StringReader("import \"a\" as a\nstate M:\n include a\n"), grammars(cycle)));
        assertThrows(IllegalArgumentException.class, () -> RuleLexer.read(
                new StringReader("state M:\n include zz.Q\n"), grammars(java.util.Map.of())));
    }

    /** A kit with no lexer of its own: its grammar is jsyntaxpane/demo.syntax. */
    public static class DemoSyntaxKit extends DefaultSyntaxKit {
        public DemoSyntaxKit() {
            super();
        }
    }

    public static class MissingSyntaxKit extends DefaultSyntaxKit {
        public MissingSyntaxKit() {
            super();
        }
    }

    @Test
    public void kitsFindTheirGrammarByNameConvention() throws Exception {
        assertEquals("demo", DefaultSyntaxKit.syntaxName(DemoSyntaxKit.class));
        assertEquals("dosbatch", DefaultSyntaxKit.syntaxName(jsyntaxpane.syntaxkits.DOSBatchSyntaxKit.class));
        assertEquals("cpp", DefaultSyntaxKit.syntaxName(jsyntaxpane.syntaxkits.CppSyntaxKit.class));
        SyntaxDocument doc = (SyntaxDocument) new DemoSyntaxKit().createDefaultDocument();
        doc.insertString(0, "let x", null);
        assertEquals(TokenType.KEYWORD, doc.getTokenAt(0).type());
        assertEquals(TokenType.IDENTIFIER, doc.getTokenAt(4).type());
        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class, MissingSyntaxKit::new);
        assertTrue(missing.getMessage().contains("missing"), missing.getMessage());
        assertSame(RuleLexer.bundled("demo"), RuleLexer.bundled("demo"));
    }

    @Test
    public void eolRulesEndConstructsThatContinueOnlyWithABackslash() throws Exception {
        RuleLexer.Definition definition = read("""
                kind "cont" = 1
                state CODE:
                  /[ \\t]+/ -> skip
                  "\\"" -> STRING, push STR
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> skip
                state STR:
                  /\\\\./ -> STRING
                  /\\\\$/ -> STRING, kind "cont"
                  "\\"" -> STRING, pop
                  otherwise -> STRING
                  eol -> pop, unless after kind "cont"
                """);
        // an unterminated string ends with its line; a trailing backslash continues it onto the next line,
        // and an empty continuation line ends it again
        String text = "a \"open\nb \"cont\\\nmore\"\nc \"x\\\n\nd";
        assertEquals(List.of("IDENTIFIER:a", "STRING:\"", "STRING:open", "IDENTIFIER:b", "STRING:\"", "STRING:cont",
                "STRING:\\", "STRING:more", "STRING:\"", "IDENTIFIER:c", "STRING:\"", "STRING:x", "STRING:\\",
                "IDENTIFIER:d"), lex(definition, text));
        assertThrows(IllegalArgumentException.class, () -> read("state A:\n eol -> skip\n"));
        assertThrows(IllegalArgumentException.class, () -> read("state A:\n eol\n"));
    }

    @Test
    public void pythonFStringsHighlightTheirExpressions() throws Exception {
        RuleLexer.Definition python = RuleLexer.bundled("python");
        assertEquals(List.of("IDENTIFIER:y", "OPERATOR:=", "STRING:f\"", "STRING:a", "STRING2:{", "IDENTIFIER:x",
                "OPERATOR:+", "NUMBER:1", "STRING2:}", "STRING:b", "STRING:{{", "STRING:c", "STRING:}}", "STRING:\""),
                lex(python, "y = f\"a{x+1}b{{c}}\""));
        // a dict literal and a nested string inside the expression; the string ends at the final quote
        assertEquals(List.of("STRING:f'", "STRING2:{", "OPERATOR:{", "STRING:\"", "STRING:k", "STRING:\"", "OPERATOR::",
                "NUMBER:1", "OPERATOR:}", "OPERATOR:[", "STRING:\"", "STRING:k", "STRING:\"", "OPERATOR:]", "STRING2:}",
                "STRING:'", "IDENTIFIER:after"), lex(python, "f'{ {\"k\": 1}[\"k\"] }' after"));
        // an unterminated one-line f-string ends with its line, even inside an expression
        assertEquals(List.of("STRING:f\"", "STRING:abc", "STRING2:{", "IDENTIFIER:x", "IDENTIFIER:next"),
                lex(python, "f\"abc{x\nnext"));
        // a triple-quoted f-string keeps its expression state across lines
        assertEquals(List.of("STRING:f\"\"\"", "STRING:head", "STRING2:{", "IDENTIFIER:a", "OPERATOR:+",
                "IDENTIFIER:b", "STRING2:}", "STRING:tail", "STRING:\"\"\"", "IDENTIFIER:done"),
                lex(python, "f\"\"\"head{a +\n b}tail\"\"\" done"));
    }

    @Test
    public void bashHeredocsAreStringsUntilTheirDelimiter() throws Exception {
        RuleLexer.Definition bash = RuleLexer.bundled("bash");
        // unquoted: expansions are highlighted; the delimiter must be alone on its line
        assertEquals(List.of("IDENTIFIER:x", "OPERATOR:<<EOF", "STRING:hi ", "STRING2:$USER", "STRING: 'q' EOF",
                "OPERATOR:EOF", "IDENTIFIER:y"), lex(bash, "x <<EOF\nhi $USER 'q' EOF\nEOF\ny"));
        // quoted delimiter: no expansions; <<- allows tabs before the delimiter
        assertEquals(List.of("IDENTIFIER:x", "OPERATOR:<<-'END'", "STRING:cost $5 and $X", "OPERATOR:\tEND",
                "IDENTIFIER:y"), lex(bash, "x <<-'END'\ncost $5 and $X\n\tEND\ny"));
        // here-strings and shifts are not here-documents
        assertEquals(List.of("IDENTIFIER:x", "IDENTIFIER:y"), lex(bash, "x <<< \"s\"\ny").stream()
                .filter(t -> t.startsWith("IDENTIFIER")).toList());
        // the here-document survives an edit that does not touch it
        SyntaxDocument doc = new SyntaxDocument(bash.newLexer());
        doc.insertString(0, "cat <<EOF\nbody\nEOF\nafter", null);
        doc.insertString(0, "# c\n", null);
        assertEquals(TokenType.STRING, doc.getTokenAt(doc.getText(0, doc.getLength()).indexOf("body")).type());
    }
}
