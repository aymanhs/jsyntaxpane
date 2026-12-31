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
    public void traceShowsRealRulesStatesAndTokens() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  /[ ]+/ -> skip
                  "\\"" -> STRING, enter STRING
                  pairs OPERATOR:
                    "(" ")"
                  name -> IDENTIFIER
                  otherwise -> skip
                state STRING:
                  exits:
                    "\\"" -> STRING
                    eol
                  otherwise -> STRING
                """);
        String text = "x ( \"hi\"\n\"open\nz";
        RuleLexer.TraceResult trace = definition.trace(text);
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, text, null);
        assertEquals(doc.tokens, trace.tokens());
        assertEquals(doc.tokens.get(1).pairValue(), trace.tokens().get(1).pairValue());
        assertTrue(trace.steps().stream().anyMatch(step -> step.rule().contains("-> skip")
                && text.substring(step.start(), step.start() + step.length()).equals(" ")));
        assertTrue(trace.steps().stream().anyMatch(step -> step.rule().contains("enter STRING")
                && step.before().equals("CODE") && step.after().equals("CODE > STRING") && step.line() == 3));
        assertTrue(trace.steps().stream().anyMatch(step -> step.rule().equals("eol")
                && step.length() == 0 && step.before().equals("CODE > STRING") && step.after().equals("CODE")
                && step.beforeState().equals("STRING") && step.afterState().equals("CODE")));
        assertFalse(trace.truncated());
    }

    @Test
    public void traceActiveStatesAreIndependentOfCapturedStackArguments() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  /<([^:]+):/ -> STRING, enter RAW(1)
                  otherwise -> skip
                state RAW:
                  "!" -> STRING, pop
                  otherwise -> STRING
                """);
        RuleLexer.TraceResult trace = definition.trace("<x > WRONG:body!");
        RuleLexer.TraceStep opening = trace.steps().get(0);
        RuleLexer.TraceStep closing = trace.steps().get(trace.steps().size() - 1);
        assertEquals("CODE", opening.beforeState());
        assertEquals("RAW", opening.afterState());
        assertTrue(closing.before().contains("x > WRONG"));
        assertEquals("RAW", closing.beforeState());
        assertEquals("CODE", closing.afterState());
    }

    @Test
    public void traceShowsRetryAndImportedRuleOrigins() throws Exception {
        RuleLexer.Definition definition = RuleLexer.read(new StringReader("""
                import "inner" as shared
                state CODE:
                  "@" -> DEFAULT, enter TEMP
                  include shared
                  otherwise -> skip
                state TEMP:
                  exits:
                    unmatched -> retry
                  "x" -> IDENTIFIER
                """), grammars(java.util.Map.of("inner", """
                state CODE:
                  word "done" -> KEYWORD
                """)));
        RuleLexer.TraceResult trace = definition.trace("@done");
        assertTrue(trace.steps().stream().anyMatch(step -> step.rule().equals("unmatched -> retry")
                && step.length() == 0 && step.before().equals("CODE > TEMP") && step.after().equals("CODE")));
        assertTrue(trace.steps().stream().anyMatch(step -> step.grammar().equals("shared.")
                && step.line() == 2 && step.rule().equals("word \"done\" -> KEYWORD")));
    }

    @Test
    public void traceLimitsStepsWithoutLosingTokens() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  "x" -> IDENTIFIER
                  otherwise -> skip
                """);
        RuleLexer.TraceResult trace = definition.trace("x ".repeat(26000));
        assertTrue(trace.truncated());
        assertEquals(50000, trace.steps().size());
        assertEquals(26000, trace.tokens().size());
    }

    @Test
    public void selectionTraceKeepsContextAndWholeIntersectingMatches() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  "\\"" -> STRING, enter STRING
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> skip
                state STRING:
                  exits:
                    "\\"" -> STRING
                  /[a-z]+/ -> STRING
                  otherwise -> STRING
                """);
        String text = "prefix\n\"hello world\"\nsuffix";
        int from = text.indexOf("hello") + 1;
        int to = from + 3;
        RuleLexer.TraceResult selected = definition.trace(text, from, to);
        RuleLexer.TraceResult whole = definition.trace(text);
        assertEquals(whole.steps().stream()
                .filter(step -> step.start() < to && step.start() + step.length() > from).toList(),
                selected.steps());
        assertEquals(whole.tokens().stream().filter(token -> token.start() < to && token.end() > from).toList(),
                selected.tokens());
        assertEquals("hello", text.substring(selected.steps().get(0).start(),
                selected.steps().get(0).start() + selected.steps().get(0).length()));
        assertEquals("CODE > STRING", selected.steps().get(0).before());
        assertTrue(definition.trace(text, from, from).steps().isEmpty());
        assertThrows(IndexOutOfBoundsException.class, () -> definition.trace(text, -1, to));
    }

    @Test
    public void selectionTraceLimitsOnlySelectedStepsAndKeepsBoundaryEvents() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  "\\"" -> STRING, enter STRING
                  "x" -> IDENTIFIER
                  otherwise -> skip
                state STRING:
                  exits:
                    eol
                  /[a-z]+/ -> STRING
                  otherwise -> STRING
                """);
        String text = "x ".repeat(26000) + "\"hello\nx";
        int start = text.indexOf("hello");
        int end = start + "hello".length();
        assertTrue(definition.trace(text).truncated());
        RuleLexer.TraceResult selected = definition.trace(text, start, end);
        assertFalse(selected.truncated());
        assertEquals(1, selected.steps().size());
        assertEquals("CODE > STRING", selected.steps().get(0).before());
        assertEquals(start, selected.steps().get(0).start());
        assertFalse(selected.steps().stream().anyMatch(step -> step.rule().equals("eol")));
        assertTrue(definition.trace(text, start, end + 1).steps().stream()
                .anyMatch(step -> step.rule().equals("eol") && step.start() == end));

        String atEnd = "\"hello";
        assertTrue(definition.trace(atEnd, 1, atEnd.length()).steps().stream()
                .anyMatch(step -> step.rule().equals("eol") && step.start() == atEnd.length()));
    }

    @Test
    public void builderValidationReportsGrammarLines() {
        IllegalArgumentException initial = assertThrows(IllegalArgumentException.class,
                () -> read("initial MISSING\nstate CODE:\n  otherwise -> skip\n"));
        assertTrue(initial.getMessage().contains("Line 1: Unknown initial state: MISSING"));
        IllegalArgumentException unknownState = assertThrows(IllegalArgumentException.class,
                () -> read("state CODE:\n  \"x\" -> STRING, enter MISSING\n"));
        assertTrue(unknownState.getMessage().contains("Line 2: Unknown state: MISSING"));
        IllegalArgumentException empty = assertThrows(IllegalArgumentException.class,
                () -> read("state CODE:\n  /a*/ -> STRING\n"));
        assertTrue(empty.getMessage().contains("Line 2: Rule can match empty text"));
        IllegalArgumentException token = assertThrows(IllegalArgumentException.class,
                () -> read("state CODE:\n  \"x\" -> DOES_NOT_EXIST\n"));
        assertTrue(token.getMessage().contains("Line 2: Unknown token type: DOES_NOT_EXIST"));
        IllegalArgumentException circular = assertThrows(IllegalArgumentException.class, () -> read("""
                state CODE:
                  include OTHER
                state OTHER:
                  include CODE
                """));
        assertTrue(circular.getMessage().contains("Line 4: Circular include: CODE -> OTHER -> CODE"));
        IllegalArgumentException imported = assertThrows(IllegalArgumentException.class, () -> RuleLexer.read(
                new StringReader("import \"inner\" as shared\nstate CODE:\n  otherwise -> skip\n"),
                grammars(java.util.Map.of("inner", "state CODE:\n  \"x\" -> NO_SUCH_TYPE\n"))));
        assertTrue(imported.getMessage().contains("Import inner: Line 2: Unknown token type: NO_SUCH_TYPE"));
    }

    @Test
    public void pairSectionsShareIdentitiesAcrossStatesAndRespectExistingPairs() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  pairs OPERATOR:
                    "(" ")"
                    "{" "}"
                  "<" -> OPERATOR, pair 1
                  ">" -> OPERATOR, pair -1
                  "@" -> DEFAULT, enter INNER
                  "\\"" -> STRING, enter STRING
                  otherwise -> skip
                state INNER:
                  "!" -> DEFAULT, pop
                  pairs OPERATOR:
                    "{" "}"
                  otherwise -> skip
                state STRING:
                  "\\"" -> STRING, pop
                  otherwise -> STRING
                """);
        String text = "{ @ { } ! \"}\" } <>";
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, text, null);
        Token outer = doc.getTokenAt(0);
        Token inner = doc.getTokenAt(text.indexOf('{', 1));
        Token innerClose = doc.getTokenAt(text.indexOf('}'));
        Token outerClose = doc.getTokenAt(text.lastIndexOf('}'));
        assertEquals(inner.pairValue(), outer.pairValue());
        assertEquals(innerClose, doc.getPairFor(inner));
        assertEquals(outerClose, doc.getPairFor(outer));
        assertEquals(TokenType.STRING, doc.getTokenAt(text.indexOf("\"}\"") + 1).type());
        assertNotEquals(Math.abs(outer.pairValue()), Math.abs(doc.getTokenAt(text.indexOf('<')).pairValue()));
        assertEquals(doc.getTokenAt(text.indexOf('>')), doc.getPairFor(doc.getTokenAt(text.indexOf('<'))));

        doc.insertString(text.indexOf('!'), "{ } ", null);
        assertEquals(doc.getTokenAt(doc.getText(0, doc.getLength()).lastIndexOf('}')), doc.getPairFor(doc.getTokenAt(0)));
    }

    @Test
    public void pairSectionsPreserveRuleOrderAndShareAcrossImports() throws Exception {
        var imports = grammars(java.util.Map.of("inner", """
                state CODE:
                  pairs OPERATOR:
                    "{" "}"
                """));
        RuleLexer.Definition definition = RuleLexer.read(new StringReader("""
                import "inner" as inner
                state CODE:
                  "{{" -> KEYWORD
                  pairs OPERATOR:
                    "(" ")"
                    "{" "}"
                  "@" -> DEFAULT, enter INNER
                  otherwise -> skip
                state INNER:
                  "!" -> DEFAULT, pop
                  include inner
                  otherwise -> skip
                """), imports);
        String text = "{{ { @ { } ! }";
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, text, null);
        assertEquals(TokenType.KEYWORD, doc.getTokenAt(0).type());
        Token outer = doc.getTokenAt(text.indexOf('{', 2));
        Token inner = doc.getTokenAt(text.indexOf('{', outer.end()));
        assertEquals(outer.pairValue(), inner.pairValue());
        assertEquals(doc.getTokenAt(text.lastIndexOf('}')), doc.getPairFor(outer));
    }

    @Test
    public void pairSectionsRejectInvalidDeclarationsAndExhaustion() {
        for (String section : List.of(
                "  pairs OPERATOR:\n",
                "  pairs OPERATOR:\n    \"\" \"}\"\n",
                "  pairs OPERATOR:\n    \"x\" \"x\"\n",
                "  pairs OPERATOR:\n    \"x\"\n",
                "  pairs OPERATOR:\n    \"x\" \"y\" extra\n")) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> read("state CODE:\n" + section));
            assertTrue(error.getMessage().contains("Line "), error.getMessage());
        }
        StringBuilder grammar = new StringBuilder("state CODE:\n  pairs OPERATOR:\n");
        for (int i = 0; i < 128; i++) {
            grammar.append("    \"open").append(i).append("\" \"close").append(i).append("\"\n");
        }
        assertTrue(assertThrows(IllegalArgumentException.class, () -> read(grammar.toString()))
                .getMessage().contains("Too many distinct pairs"));
    }

    @Test
    public void namedPatternsComposeWithoutChangingCapturesOrStateArguments() throws Exception {
        RuleLexer.Definition definition = read("""
                patterns:
                  word /{{letter}}+/
                  letter /a|b/i
                state CODE:
                  /({{word}})(#*)"/ -> STRING, enter RAW(2)
                  otherwise -> skip
                state RAW:
                  "\\"${1}" -> STRING, pop
                  otherwise -> STRING
                """);
        assertEquals(List.of("STRING:aB#\"x\"#"), lex(definition, "aB#\"x\"#"));
        assertEquals(List.of("STRING:b\"x\""), lex(definition, "b\"x\""));
        assertTrue(lex(definition, "A#\"x\"#").contains("STRING:A#\"x\"#"));
        RuleLexer.Definition dynamic = read("""
                patterns:
                  body /[a-z]+/
                state CODE:
                  /r(#*)"/ -> STRING, enter RAW(1)
                state RAW:
                  /{{body}}"${1}/ -> STRING, pop
                  otherwise -> STRING
                """);
        assertEquals(List.of("STRING:r#\"word\"#"), lex(dynamic, "r#\"word\"#"));
    }

    @Test
    public void namedPatternsRespectQuotedRegexTextAndCharacterClasses() throws Exception {
        RuleLexer.Definition definition = read("""
                patterns:
                  name /x/
                state CODE:
                  /\\Q{{missing}}\\E/ -> KEYWORD
                  /[{{missing}}]+/ -> TYPE
                  /{{name}}/ -> IDENTIFIER
                  otherwise -> skip
                """);
        assertEquals(List.of("KEYWORD:{{missing}}", "TYPE:{missing}", "IDENTIFIER:x"),
                lex(definition, "{{missing}} {missing} x"));
    }

    @Test
    public void namedPatternsKeepAlternationQuantifiersAndFlagsScoped() throws Exception {
        RuleLexer.Definition definition = read("""
                patterns:
                  choice /a|b/
                  letters /[ab]+/
                  insensitive /x/i
                state CODE:
                  /{{choice}}+/ -> KEYWORD
                  /{{letters}}+/ -> TYPE
                  /{{insensitive}}Y/ -> STRING
                  otherwise -> skip
                """);
        assertEquals(List.of("KEYWORD:abba", "STRING:xY", "STRING:XY"), lex(definition, "abba xY XY Xy"));

        RuleLexer.Definition repeated = read("""
                patterns:
                  letters /[ab]+/
                state CODE:
                  /{{letters}}+/ -> IDENTIFIER
                """);
        assertEquals(List.of("IDENTIFIER:abba"), lex(repeated, "abba"));
    }

    @Test
    public void importsSharePatternsFromPatternOnlyFiles() throws Exception {
        var imports = grammars(java.util.Map.of(
                "base", "patterns:\n  letter /[a-z]/\n",
                "shared", "import \"base\" as b\npatterns:\n  name /{{b.letter}}+/\n"));
        RuleLexer.Definition definition = RuleLexer.read(new StringReader("""
                import "shared" as common
                patterns:
                  tag /@{{common.name}}/
                state CODE:
                  /{{tag}}/ -> ANNOTATION
                  /{{common.name}}/ -> IDENTIFIER
                  otherwise -> skip
                """), imports);
        assertEquals(List.of("ANNOTATION:@hello", "IDENTIFIER:world"), lex(definition, "@hello world"));
        assertTrue(read("patterns:\n  word /[a-z]+/\n").isPatternLibrary());
        assertThrows(IllegalArgumentException.class,
                () -> read("type text/x-no-state\npatterns:\n  word /[a-z]+/\n"));
        IllegalArgumentException noStates = assertThrows(IllegalArgumentException.class,
                () -> RuleLexer.read(new StringReader("import \"base\" as b\nstate CODE:\n  include b\n"), imports));
        assertTrue(noStates.getMessage().contains("Import has no states"), noStates.getMessage());
    }

    @Test
    public void invalidNamedPatternsReportErrors() {
        for (String grammar : List.of(
                "patterns:\nstate CODE:\n",
                "patterns:\n  a /x/\n  a /y/\nstate CODE:\n",
                "patterns:\n  a /{{missing}}/\nstate CODE:\n",
                "patterns:\n  a /{{b}}/\n  b /{{a}}/\nstate CODE:\n",
                "patterns:\n  a /([a-z])/\nstate CODE:\n",
                "patterns:\n  a /\\1/\nstate CODE:\n",
                "patterns:\n  a /${1}/\nstate CODE:\n",
                "state CODE:\n  /{{missing}}/ -> IDENTIFIER\n")) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> read(grammar));
            assertTrue(error.getMessage().startsWith("Line "), error.getMessage());
        }
    }

    @Test
    public void sharedIdentifierPatternsPreserveBundledLexerOutput() throws Exception {
        String text = """
                @pkg.Éclair class Café {
                  String $value = "hello";
                  void méthode() { item.call(1); }
                }
                async foo => foo.bar()
                const A_2 = 42; // comment
                """;
        for (String name : List.of("java", "javascript")) {
            String source;
            try (var input = RuleLexer.class.getResourceAsStream("/jsyntaxpane/" + name + ".syntax")) {
                assertNotNull(input);
                source = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            // the same grammar with the identifier patterns written out instead of shared
            String expanded = source
                    .replace("{{common.javaIdentifier}}", "[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*")
                    .replace("{{common.javaIdentifierStart}}", "[\\p{javaJavaIdentifierStart}]")
                    .replace("{{common.javaIdentifierPart}}", "[\\p{javaJavaIdentifierPart}]");
            assertEquals(lex(read(expanded), text), lex(read(source), text), name);
        }
    }

    @Test
    public void exitSectionsHandleStringsCommentsAndEdits() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  /[a-z]+/ -> IDENTIFIER
                  "\\"" -> STRING, enter STRING
                  "/*" -> COMMENT, enter COMMENT
                  otherwise -> skip
                state STRING:
                  exits:
                    "\\"" -> STRING
                    eol
                  /\\\\./ -> STRING
                  otherwise -> STRING
                state COMMENT:
                  exits:
                    "*/" -> COMMENT
                  otherwise -> COMMENT
                """);
        String text = "a \"one \\\"still\\\" two\" b /* line\n note */ c";
        assertEquals(List.of("IDENTIFIER:a", "STRING:\"one \\\"still\\\" two\"", "IDENTIFIER:b",
                "COMMENT:/* line", "COMMENT: note */", "IDENTIFIER:c"), lex(definition, text));
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, text, null);
        int closer = text.indexOf("*/");
        doc.remove(closer, 2);
        assertEquals(TokenType.COMMENT, doc.getTokenAt(doc.getLength() - 1).type());
        doc.insertString(closer, "*/", null);
        assertEquals(TokenType.IDENTIFIER, doc.getTokenAt(doc.getLength() - 1).type());
    }

    @Test
    public void exitSectionsMatchExistingExplicitTransitions() throws Exception {
        String code = """
                state CODE:
                  /[a-z]+/ -> IDENTIFIER
                  "\\"" -> STRING, enter STRING
                  "/**" -> COMMENT, enter DOC
                  "/*" -> COMMENT, enter COMMENT
                  otherwise -> skip
                """;
        RuleLexer.Definition explicit = read(code + """
                state STRING:
                  /\\\\./ -> STRING
                  "\\"" -> STRING, pop
                  otherwise -> STRING
                  eol -> pop
                state DOC:
                  "*/" -> COMMENT, pop
                  /@[a-z]+/ -> COMMENT2
                  otherwise -> COMMENT
                state COMMENT:
                  "*/" -> COMMENT, pop
                  otherwise -> COMMENT
                """);
        RuleLexer.Definition exits = read(code + """
                state STRING:
                  exits:
                    "\\"" -> STRING
                    eol
                  /\\\\./ -> STRING
                  otherwise -> STRING
                state DOC:
                  exits:
                    "*/" -> COMMENT
                  /@[a-z]+/ -> COMMENT2
                  otherwise -> COMMENT
                state COMMENT:
                  exits:
                    "*/" -> COMMENT
                  otherwise -> COMMENT
                """);
        for (String text : List.of("abc \"hi\" tail", "a \"h\\\"i\" b", "a \"unclosed\nnext",
                "a /* text\nmore */ b", "a /** @tag */ b", "a /* unfinished\nmore")) {
            assertEquals(lex(explicit, text), lex(exits, text), text);
        }
    }

    @Test
    public void exitSectionsSupportConditionalEndOfLine() throws Exception {
        RuleLexer.Definition definition = read("""
                kind "cont" = 1
                state CODE:
                  "\\"" -> STRING, enter STRING
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> skip
                state STRING:
                  exits:
                    "\\"" -> STRING
                    eol, unless after kind "cont"
                  /\\\\$/ -> STRING, kind "cont"
                  /\\\\./ -> STRING
                  otherwise -> STRING
                """);
        String text = "\"hello\\\nworld\" word\n\"bad\nnext";
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, text, null);
        assertEquals(TokenType.STRING, doc.getTokenAt(text.indexOf("world")).type());
        assertEquals(TokenType.IDENTIFIER, doc.getTokenAt(text.indexOf("word\n")).type());
        assertEquals(TokenType.IDENTIFIER, doc.getTokenAt(text.indexOf("next")).type());
    }

    @Test
    public void unmatchedExitRetriesAfterOrdinaryRules() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  "@" -> OPERATOR, enter NAME
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> OPERATOR
                state NAME:
                  exits:
                    word "done" -> TYPE
                    unmatched -> retry
                  /[ \\t]+/ -> skip
                  "!" -> COMMENT
                """);
        assertEquals(List.of("OPERATOR:@", "COMMENT:!", "TYPE:done", "OPERATOR:? @", "OPERATOR:? ",
                "IDENTIFIER:tail"), lex(definition, "@ ! done? @ ? tail"));
    }

    @Test
    public void exitRulesSupportMetadataAndCaseInsensitivePatterns() throws Exception {
        RuleLexer.Definition definition = read("""
                kind "end" = 1
                state CODE:
                  "@" -> OPERATOR, enter NAME
                state NAME:
                  exits:
                    /end/i -> TYPE, kind "end", symbol DEFINITION CLASS, pair -4
                  otherwise -> skip
                """);
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, "@END", null);
        Token token = doc.getTokenAt(1);
        assertEquals(TokenType.TYPE, token.type());
        assertEquals(definition.kind("end"), token.kind());
        assertEquals(Token.SYMBOL_DEFINITION | Token.SYMBOL_CLASS, token.symbolFlags());
        assertEquals(-4, token.pairValue());
    }

    @Test
    public void invalidExitSectionsReportErrors() {
        for (String grammar : List.of(
                "state A:\n  exits:\n",
                "state A:\n  exits:\nstate B:\n",
                "state A:\n  \"x\" -> TYPE\n  exits:\n    \"y\" -> TYPE\n",
                "state A:\n  exits:\n    \"x\" -> TYPE\n  exits:\n    \"y\" -> TYPE\n",
                "state A:\n  exits:\n    unmatched -> retry\n    unmatched -> retry\n",
                "state A:\n  exits:\n    unmatched -> retry\n  otherwise -> skip\n",
                "state A:\n  exits:\n    \"x\" -> TYPE, pop\n",
                "state A:\n  exits:\n    eol -> pop\n",
                "state A:\n  exits:\n    state B:\n")) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> read(grammar));
            assertTrue(error.getMessage().startsWith("Line "), error.getMessage());
        }
    }

    @Test
    public void includeSharesRulesInPlace() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  /[ \\t]+/ -> skip
                  "(" -> OPERATOR, enter INNER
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
              /r(#*)"/ -> STRING, enter RAW(1)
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
        assertEquals(List.of("IDENTIFIER:a", "STRING:r##\"x\"# y\"# z\"##", "IDENTIFIER:b",
                "STRING:r\"p\"", "IDENTIFIER:c"), lex(definition, text));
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
                  /<<-?(["']?)([A-Za-z_]+)\\1/ -> OPERATOR, enter HEREDOC(2)
                  /[a-z]+/ -> IDENTIFIER
                  otherwise -> skip
                state HEREDOC:
                  /^[ \\t]*${1}$/ -> OPERATOR, pop
                  otherwise -> STRING
                """);
        assertEquals(List.of("IDENTIFIER:cat", "OPERATOR:<<'EOS'", "STRING:body EOS stays", "STRING:EOSX",
                "OPERATOR:  EOS", "IDENTIFIER:after"), lex(definition, "cat <<'EOS'\nbody EOS stays\nEOSX\n  EOS\nafter"));
        assertThrows(IllegalArgumentException.class, () -> read("state A:\n /x/ -> KEYWORD, enter A(2)\n"));
        assertThrows(IllegalArgumentException.class, () -> read("state A:\n \"x\" -> KEYWORD, enter A(1)\n"));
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
                  "\\"" -> STRING, enter STR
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
                  "<script>" -> KEYWORD2, kind "tag", enter SCRIPT
                  /[a-z]+/ -> DEFAULT
                  otherwise -> skip
                state SCRIPT:
                  "</script>" -> KEYWORD2, pop
                  include js
                """), grammars(files));
        String text = "ab <script>var x = \"s\n</script>\"; y</script> cd";
        // the string state of the embedded grammar spans the (fake) closing tag, like any string would
        assertEquals(List.of("DEFAULT:ab", "KEYWORD2:<script>", "KEYWORD:var", "IDENTIFIER:x", "STRING:\"s",
                "STRING:</script>\"", "IDENTIFIER:y", "KEYWORD2:</script>", "DEFAULT:cd"),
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
                  "\\"" -> STRING, enter STR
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
        assertEquals(List.of("IDENTIFIER:a", "STRING:\"open", "IDENTIFIER:b", "STRING:\"cont",
                "STRING:\\", "STRING:more\"", "IDENTIFIER:c", "STRING:\"x", "STRING:\\",
                "IDENTIFIER:d"), lex(definition, text));
        assertThrows(IllegalArgumentException.class, () -> read("state A:\n eol -> skip\n"));
        assertThrows(IllegalArgumentException.class, () -> read("state A:\n eol\n"));
    }

    @Test
    public void pythonFStringsHighlightTheirExpressions() throws Exception {
        RuleLexer.Definition python = RuleLexer.bundled("python");
        assertEquals(List.of("IDENTIFIER:y", "OPERATOR:=", "STRING:f\"a", "STRING2:{", "IDENTIFIER:x",
                "OPERATOR:+", "NUMBER:1", "STRING2:}", "STRING:b{{c}}\""),
                lex(python, "y = f\"a{x+1}b{{c}}\""));
        // a dict literal and a nested string inside the expression; the string ends at the final quote
        assertEquals(List.of("STRING:f'", "STRING2:{", "OPERATOR:{", "STRING:\"k\"", "OPERATOR::",
                "NUMBER:1", "OPERATOR:}", "OPERATOR:[", "STRING:\"k\"", "OPERATOR:]", "STRING2:}",
                "STRING:'", "IDENTIFIER:after"), lex(python, "f'{ {\"k\": 1}[\"k\"] }' after"));
        // an unterminated one-line f-string ends with its line, even inside an expression
        assertEquals(List.of("STRING:f\"abc", "STRING2:{", "IDENTIFIER:x", "IDENTIFIER:next"),
                lex(python, "f\"abc{x\nnext"));
        // a triple-quoted f-string keeps its expression state across lines
        assertEquals(List.of("STRING:f\"\"\"head", "STRING2:{", "IDENTIFIER:a", "OPERATOR:+",
                "IDENTIFIER:b", "STRING2:}", "STRING:tail\"\"\"", "IDENTIFIER:done"),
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

    @Test
    public void nameIsPredefinedAndFollowedByLooksAhead() throws Exception {
        RuleLexer.Definition definition = read("""
                identchars "$"
                state CODE:
                  /[ \\t]+/ -> skip
                  words "record var" followed by name -> KEYWORD
                  words "sealed" followed by words "class interface" -> KEYWORD
                  word "open" followed by word "module" -> KEYWORD
                  name followed by "(" -> FUNCTION
                  name -> IDENTIFIER
                  /[0-9]+/ followed by /[ \\t]*;/ -> NUMBER
                  otherwise -> OPERATOR
                """);
        assertEquals(List.of("KEYWORD:record", "IDENTIFIER:Point", "OPERATOR:=", "IDENTIFIER:record", "OPERATOR:;"),
                lex(definition, "record Point = record;"));
        assertEquals(List.of("KEYWORD:var", "IDENTIFIER:$x", "OPERATOR:=", "NUMBER:1", "OPERATOR:;"),
                lex(definition, "var $x = 1;"));
        assertEquals(List.of("KEYWORD:sealed", "IDENTIFIER:class"), lex(definition, "sealed class"));
        assertEquals(List.of("IDENTIFIER:sealed", "IDENTIFIER:x"), lex(definition, "sealed x"));
        assertEquals(List.of("KEYWORD:open", "IDENTIFIER:module"), lex(definition, "open module"));
        assertEquals(List.of("IDENTIFIER:open", "IDENTIFIER:x"), lex(definition, "open x"));
        assertEquals(List.of("IDENTIFIER:with", "OPERATOR:="), lex(definition, "with ="));
        assertEquals(List.of("FUNCTION:foo", "OPERATOR:()"), lex(definition, "foo ()"));
    }

    @Test
    public void followedByRejectsRulesWithoutAMatch() {
        assertThrows(IllegalArgumentException.class, () -> read("state CODE:\n  otherwise followed by name -> skip\n"));
        assertThrows(IllegalArgumentException.class, () -> read("state CODE:\n  name followed by -> IDENTIFIER\n"));
        assertThrows(IllegalArgumentException.class,
                () -> read("state CODE:\n  word \"type\" followed by name generics \"=\" -> KEYWORD\n"));
        assertThrows(IllegalArgumentException.class, () -> read("""
                outline braces:
                  alias keyword type followed by generics "="
                state CODE:
                  name -> IDENTIFIER
                """));
    }

    @Test
    public void followedByUsesNamedPatternsWithoutConsumingThem() throws Exception {
        RuleLexer.Definition definition = read("""
                patterns:
                  typeParams /(?:\\[[^\\]\\r\\n]*\\])?/
                state CODE:
                  /[ \\t]+/ -> skip
                  word "type" followed by name /{{typeParams}}/ word "struct" -> KEYWORD
                  name -> IDENTIFIER
                  otherwise -> OPERATOR
                """);
        assertEquals(List.of("KEYWORD:type", "IDENTIFIER:Box", "OPERATOR:[", "IDENTIFIER:T",
                "IDENTIFIER:any", "OPERATOR:]", "IDENTIFIER:struct"), lex(definition, "type Box[T any] struct"));
        assertEquals(List.of("KEYWORD:type", "IDENTIFIER:Box", "IDENTIFIER:struct"),
                lex(definition, "type Box struct"));
        assertEquals(List.of("IDENTIFIER:type", "IDENTIFIER:Box", "OPERATOR:[", "IDENTIFIER:T",
                "OPERATOR:]", "IDENTIFIER:interface"), lex(definition, "type Box[T] interface"));
    }

    @Test
    public void javaNumbersAndEscapesAreOneTokenEach() throws Exception {
        RuleLexer.Definition java = RuleLexer.bundled("java");
        for (String number : List.of("0", "42", "1_000L", "0x1F", "0xFFL", "0b1010_1010", "017L", "1.5", ".5", "1e10",
                "1.5e-3f", "2D", "0x1.8p3", "0x.8p-1f")) {
            assertEquals(List.of("NUMBER:" + number), lex(java, number), number);
        }
        assertEquals(List.of("CONSTANT:MAX_VALUE", "OPERATOR:+", "CONSTANT:PI", "OPERATOR:;"), lex(java, "MAX_VALUE + PI;"));
        assertEquals(List.of("IDENTIFIER:URL", "IDENTIFIER:url", "IDENTIFIER:FOOBar"), lex(java, "URL url FOOBar"));
        assertEquals(List.of("STRING:\"a ", "STRING2:\\u000f", "STRING: b ", "STRING2:\\n\\101", "STRING:\""),
                lex(java, "\"a \\u000f b \\n\\101\""));
    }

    @Test
    public void notFollowedByIsTheOppositeLookahead() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  /[ \\t]+/ -> skip
                  /[A-Z]+/ not followed by name -> KEYWORD
                  name -> IDENTIFIER
                  otherwise -> OPERATOR
                """);
        assertEquals(List.of("KEYWORD:MAX", "OPERATOR:=", "KEYWORD:PI"), lex(definition, "MAX = PI"));
        assertEquals(List.of("IDENTIFIER:URL", "IDENTIFIER:url"), lex(definition, "URL url"));
    }

    @Test
    public void symbolsMatchTheLongestListedSymbol() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  /[ \\t]+/ -> skip
                  symbols "> >= >>= . ... + ++ ||" -> OPERATOR
                  name -> IDENTIFIER
                  otherwise -> skip
                """);
        assertEquals(List.of("OPERATOR:>>=", "IDENTIFIER:a", "OPERATOR:...", "OPERATOR:||", "OPERATOR:+++"),
                lex(definition, ">>= a ... || +++").subList(0, 5));
    }

    @Test
    public void toEolTakesTheRestOfTheLine() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  /[ \\t]+/ -> skip
                  "//" to eol -> COMMENT
                  name -> IDENTIFIER
                  otherwise -> skip
                """);
        assertEquals(List.of("IDENTIFIER:a", "COMMENT:// b c", "IDENTIFIER:d"), lex(definition, "a // b c\nd"));
        assertThrows(IllegalArgumentException.class, () -> read("state S:\n  name to eol -> COMMENT\n"));
    }

    @Test
    public void enterAndUnmatchedWork() throws Exception {
        RuleLexer.Definition definition = read("""
                state CODE:
                  /[ \\t]+/ -> skip
                  "(" -> OPERATOR, enter ARGS
                  name -> IDENTIFIER
                  otherwise -> skip
                state ARGS:
                  exits:
                    ")" -> OPERATOR
                    unmatched -> retry
                  /[0-9]+/ -> NUMBER
                """);
        assertEquals(List.of("OPERATOR:(", "NUMBER:12", "OPERATOR:)", "IDENTIFIER:x"), lex(definition, "(12) x"));
        // push was renamed to enter
        assertThrows(IllegalArgumentException.class, () -> read(
                "state CODE:\n  \"(\" -> OPERATOR, push A\nstate A:\n  otherwise -> skip\n"));
    }
}
