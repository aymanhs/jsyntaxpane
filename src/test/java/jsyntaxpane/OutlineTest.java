/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import javax.swing.text.BadLocationException;
import jsyntaxpane.lexers.RuleLexer;
import jsyntaxpane.outline.Outline;
import jsyntaxpane.outline.OutlineKind;
import jsyntaxpane.outline.OutlineNode;
import org.junit.jupiter.api.Test;

/** The outline: flags in tokens, the builder's strategies, and the Java grammar's marks. */
public class OutlineTest {
    private static SyntaxDocument doc(RuleLexer.Definition definition, String text) throws BadLocationException {
        SyntaxDocument doc = new SyntaxDocument(definition.newLexer());
        doc.insertString(0, text, null);
        return doc;
    }

    private static SyntaxDocument bundled(String grammar, String text) throws BadLocationException {
        return doc(RuleLexer.bundled(grammar), text);
    }

    /** One line per entry, indented by depth: {@code kind name}. */
    static String render(Outline outline) {
        StringBuilder out = new StringBuilder();
        render(outline.roots(), 0, out);
        return out.toString().stripTrailing();
    }

    private static void render(List<OutlineNode> nodes, int depth, StringBuilder out) {
        for (OutlineNode node : nodes) {
            out.append("  ".repeat(depth)).append(node.kind().grammarName()).append(' ').append(node.name()).append('\n');
            render(node.children(), depth + 1, out);
        }
    }

    private static String java(String text) throws BadLocationException {
        return render(bundled("java", text).getOutline());
    }

    @Test
    public void kindsParseTheirGrammarNames() {
        for (OutlineKind kind : OutlineKind.values()) {
            assertEquals(kind, OutlineKind.parse(kind.grammarName()));
        }
        assertEquals(OutlineKind.ENUM_CONSTANT, OutlineKind.parse("enum-constant"));
        assertTrue(OutlineKind.CLASS.container() && !OutlineKind.METHOD.container() && OutlineKind.METHOD.function());
    }

    @Test
    public void javaClassMembersAndNestedTypes() throws Exception {
        assertEquals("""
                class Outer
                  field count
                  constructor Outer
                  method run
                  method items
                  method make
                  class Inner
                    method deep
                  interface Shape
                    method area
                  enum Color
                    field s
                    constructor Color
                    method label
                  record Point
                    method norm
                  annotation Marker
                    method value""", java("""
                package p;
                import java.util.*;
                @Deprecated
                public class Outer<T extends Comparable<T>> extends Base implements Runnable {
                    private int count = 0;
                    public Outer(int n) { count = n; }
                    @Override public void run() { helper(count); }
                    public List<String> items() { return null; }
                    public <T> T make(Class<T> c) throws Exception { return c.newInstance(); }
                    static class Inner { void deep() {} }
                    interface Shape { double area(); }
                    enum Color { RED("r"), GREEN("g"); final String s; Color(String s) { this.s = s; } String label() { return s; } }
                    record Point(int x, int y) { double norm() { return x * y; } }
                    @interface Marker { String value() default ""; }
                }
                """));
    }

    @Test
    public void javaFieldNamesStartingWithSealedAreNotSplit() throws Exception {
        assertEquals("class Example\n  field sealedclass", java("class Example { int sealedclass; }"));
    }

    @Test
    public void javaClassNamesCanFollowCommentsAndNewlines() throws Exception {
        assertEquals("class Commented\nclass Multiline\nclass LineComment", java("""
                class /* blah */ Commented {}
                class
                Multiline {}
                class // note
                LineComment {}
                """));
    }

    @Test
    public void javaInterfaceAndEnumNamesCanFollowCommentsAndNewlines() throws Exception {
        assertEquals("""
                interface CommentedInterface
                interface MultilineInterface
                enum CommentedEnum
                enum MultilineEnum""", java("""
                interface /* note */ CommentedInterface {}
                interface
                MultilineInterface {}
                enum /* note */ CommentedEnum {}
                enum
                MultilineEnum {}
                """));
    }

    @Test
    public void javaRecordNamesCanFollowCommentsAndNewlines() throws Exception {
        assertEquals("""
                record Plain
                record Commented
                record Multiline
                class Holder
                  field record
                  method record""", java("""
                record Plain(int x) {}
                record /* note */ Commented(int x) {}
                record
                Multiline(int x) {}
                class Holder {
                    int record;
                    void record() {}
                }
                """));
    }

    @Test
    public void javaAnnotationNamesCanFollowCommentsAndNewlines() throws Exception {
        assertEquals("""
                annotation Plain
                annotation Commented
                annotation Multiline
                class C""", java("""
                @interface Plain {}
                @interface /* note */ Commented {}
                @interface
                Multiline {}
                @interfaceFoo class C {}
                """));
    }

    @Test
    public void bodiesSwallowWhatIsInsideThem() throws Exception {
        assertEquals("""
                class A
                  method m
                  field handler
                  method after""", java("""
                class A {
                    void m() {
                        int local = 1;
                        class Local { void hidden() {} }
                        Runnable r = () -> { int x = 2; };
                        foo(local);
                        new Thread() { public void run() {} }.start();
                    }
                    Object handler = new Object() { void anon() {} public String toString() { return "x"; } };
                    static { init(); }
                    void after() {}
                }
                """));
    }

    @Test
    public void callsAndAnnotationArgumentsAreNotDeclarations() throws Exception {
        assertEquals("""
                class A
                  field x
                  field y
                  method m""", java("""
                class A {
                    @SuppressWarnings(value = "x") int x = compute(1);
                    int y = Math.max(1, 2);
                    @Deprecated(since = "1", forRemoval = true) void m(int a, int b) { other(a = 1); }
                }
                """));
    }

    @Test
    public void enumConstantsAreIgnoredButMembersAfterTheSemicolonAreKept() throws Exception {
        assertEquals("""
                enum E
                  method f
                enum Plain""", java("""
                enum E { A(1), B(2) { void x() {} }, C(3); void f() {} }
                enum Plain { ONE, TWO }
                """));
    }

    @Test
    public void commentsStringsAndCharsAreNotDeclarations() throws Exception {
        assertEquals("class A\n  field s\n  field c", java("""
                // class Fake { void c() {} }
                /* class Fake2 { } */
                class A { String s = "class B { void d() {} } ;"; char c = ';' ; }
                """));
    }

    @Test
    public void offsetsNamesAndPaths() throws Exception {
        String text = "class A {\n  void m() {\n    x();\n  }\n}\n";
        Outline outline = bundled("java", text).getOutline();
        OutlineNode a = outline.roots().get(0);
        assertEquals("A", text.substring(a.nameStart(), a.nameEnd()));
        assertEquals(text.length() - 1, a.end());
        OutlineNode m = a.children().get(0);
        assertEquals("m", text.substring(m.nameStart(), m.nameEnd()));
        assertEquals(text.indexOf("}\n}") + 1, m.end());
        assertEquals(List.of("A", "m"), outline.pathAt(text.indexOf("x()")).stream().map(OutlineNode::name).toList());
        assertEquals(List.of("A"), outline.pathAt(text.indexOf("{\n  void")).stream().map(OutlineNode::name).toList());
        assertTrue(outline.pathAt(text.length() + 5).isEmpty());
    }

    @Test
    public void theOutlineFollowsEdits() throws Exception {
        SyntaxDocument doc = bundled("java", "class A {\n  void a() {}\n}\n");
        assertEquals("class A\n  method a", render(doc.getOutline()));
        assertTrue(doc.getOutline() == doc.getOutline(), "cached until the next edit");
        doc.insertString(doc.getText(0, doc.getLength()).indexOf("}\n}") + 2, "  void b() {}\n", null);
        assertEquals("class A\n  method a\n  method b", render(doc.getOutline()));
        doc.insertString(doc.getLength(), "class B { int f; }\n", null);
        assertEquals("class A\n  method a\n  method b\nclass B\n  field f", render(doc.getOutline()));
        doc.remove(0, doc.getText(0, doc.getLength()).indexOf("class B"));
        assertEquals("class B\n  field f", render(doc.getOutline()));
    }

    @Test
    public void incrementalEditsGiveTheSameOutlineAsAFullLex() throws Exception {
        StringBuilder source = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            source.append("class C").append(i).append(" {\n  int f").append(i).append(";\n  void m").append(i)
                    .append("(int a) { call(a); }\n}\n");
        }
        SyntaxDocument doc = bundled("java", source.toString());
        doc.getOutline();
        java.util.Random random = new java.util.Random(7);
        for (int round = 0; round < 60; round++) {
            int at = random.nextInt(doc.getLength());
            if (random.nextBoolean()) {
                doc.insertString(at, random.nextBoolean() ? "\n  void x" + round + "() {}\n" : "// class Z {\n", null);
            } else {
                doc.remove(at, Math.min(random.nextInt(30), doc.getLength() - at));
            }
            String fresh = render(bundled("java", doc.getText(0, doc.getLength())).getOutline());
            assertEquals(fresh, render(doc.getOutline()), "after edit " + round);
        }
    }

    @Test
    public void languagesWithoutAStrategyHaveNoOutline() throws Exception {
        Outline outline = bundled("plain", "class A { void m() {} }").getOutline();
        assertFalse(outline.supported());
        assertTrue(outline.roots().isEmpty());
        assertEquals(Outline.UNSUPPORTED, outline);
    }

    // --- the other strategies, with small grammars of their own ---

    @Test
    public void indentStrategy() throws Exception {
        RuleLexer.Definition python = RuleLexer.read(new StringReader("""
                outline indent:
                  function keyword def class
                initial CODE
                state CODE:
                  /[ \\t]+/ -> skip
                  /(?:def|class)(?=[ \\t])/ -> KEYWORD
                  /[A-Za-z_]\\w*/ -> IDENTIFIER
                  otherwise -> skip
                """));
        // a function directly in a container is a method
        assertEquals("""
                function top
                  function inner
                function other""", render(doc(python, """
                def top():
                    def inner():
                        pass
                    x = 1
                def other():
                    pass
                """).getOutline()));
    }

    @Test
    public void levelsStrategy() throws Exception {
        RuleLexer.Definition markdown = RuleLexer.read(new StringReader("""
                outline levels:
                  heading token KEYWORD /^(#+) (.*)$/ level 1 name 2
                initial CODE
                state CODE:
                  /^#+ [^\\n]*/ -> KEYWORD
                  otherwise -> skip
                """));
        Outline outline = doc(markdown, "# One\ntext\n## Sub\n### Deep\n## Sub2\n# Two\n").getOutline();
        assertEquals("""
                heading One
                  heading Sub
                    heading Deep
                  heading Sub2
                heading Two""", render(outline));
        assertEquals(List.of("One", "Sub", "Deep"), outline.pathAt("# One\ntext\n## Sub\n### Deep".length() - 1).stream()
                .map(OutlineNode::name).toList());
    }

    @Test
    public void flatStrategyAndAfterClause() throws Exception {
        RuleLexer.Definition grammar = RuleLexer.read(new StringReader("""
                outline flat ignorecase:
                  key token IDENTIFIER /\\w+/ after make
                initial CODE
                state CODE:
                  /[ \\t\\n]+/ -> skip
                  /\\w+/ -> IDENTIFIER
                  otherwise -> skip
                """));
        assertEquals("key a\nkey b", render(doc(grammar, "MAKE a\nmake b\nc\n").getOutline()));
    }

    @Test
    public void memberRulesReadStatements() throws Exception {
        // functions need a body, so calls are not declarations; fields are not asked for
        RuleLexer.Definition js = RuleLexer.bundled("javascript");
        assertEquals("function f\nclass C\n  method m", render(doc(js,
                "function f() {}\nfoo(1);\nclass C { m(a) { bar(a); } }\n").getOutline()));
    }

    @Test
    public void bracesOutlineUsesDelimitersRatherThanPairNumbers() throws Exception {
        RuleLexer.Definition grammar = RuleLexer.read(new StringReader("""
                outline braces:
                  class keyword class
                  member
                state CODE:
                  /[ \\t]+/ -> skip
                  word "class" -> KEYWORD
                  pairs OPERATOR:
                    "[" "]"
                    "{" "}"
                    "(" ")"
                  /[a-zA-Z]+/ -> IDENTIFIER
                  otherwise -> OPERATOR
                """));
        assertEquals("class C\n  method run\n  class Inner\n    method work",
                render(doc(grammar, "class C { void run() { call(); } class Inner { void work() {} } }").getOutline()));
    }

    @Test
    public void headerAndRuleErrors() {
        String tail = "initial CODE\nstate CODE:\n  otherwise -> skip\n";
        assertError("Unknown outline strategy", "outline tree:\n  class keyword class\n" + tail);
        assertError("Duplicate outline", "outline flat:\n  class keyword class\noutline braces:\n  class keyword x\n" + tail);
        assertError("Unknown outline kind", "outline flat:\n  gadget keyword x\n" + tail);
        assertError("The outline has no rules", "outline flat:\n" + tail);
        assertError("Expected 'keyword' or 'token'", "outline flat:\n  class word x\n" + tail);
        assertError("Unknown token type", "outline flat:\n  class token NOPE\n" + tail);
        assertError("has only 0 groups", "outline flat:\n  class token IDENTIFIER /x/ name 2\n" + tail);
        assertError("Unclosed group", "outline flat:\n  class keyword x followed by /(/\n" + tail);
        assertError("only for 'outline levels'", "outline flat:\n  heading token KEYWORD /(a)/ level 1\n" + tail);
    }

    private static void assertError(String message, String grammar) {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> RuleLexer.read(new StringReader(grammar)));
        assertTrue(ex.getMessage().contains(message), ex.getMessage());
    }

    @Test
    public void bundledGrammarsDeclareTheirOutline() throws IOException {
        assertEquals(jsyntaxpane.outline.OutlineStrategy.BRACES, RuleLexer.bundled("java").newLexer().outline().strategy());
        assertNull(RuleLexer.bundled("plain").newLexer().outline());
    }

    private static String outline(String grammar, String text) throws BadLocationException {
        return render(bundled(grammar, text).getOutline());
    }

    @Test
    public void goTypesFunctionsAndMethods() throws Exception {
        assertEquals("""
                function main
                struct Stack
                interface Reader
                interface Stream
                alias ID
                struct Set
                method Push
                method Pop
                function Helper
                method Add
                function Last""", outline("go", """
                package main

                import "fmt"

                func main() {
                    x := 1
                    go func() { fmt.Println(x) }()
                    f := func(a int) int { return a }
                    fmt.Println(f(x))
                }

                type Stack struct {
                    items []int
                    mu    sync.Mutex
                }

                type Reader interface {
                    Read(p []byte) (n int, err error)
                }

                type Stream[T any] interface { Next() T }

                type ID int

                type Set[T comparable] struct{ m map[T]bool }

                func (s *Stack) Push(v int) { s.items = append(s.items, v) }
                func (s *Stack) Pop() (int, error) {
                    return 0, nil
                }

                func Helper(a, b int) int {
                    return a + b
                }

                func (s *Set[T]) Add(v T) { s.m[v] = true }

                func Last() // no body
                """));
    }

    @Test
    public void keywordAnchorsTakeTheNextIdentifierAsName() throws Exception {
        assertEquals("method M\nfunction F\nstruct G\nalias L", outline("go", """
                func (a *A) M(x int) {}
                var f = func(x int) int { return x }
                func F[T any](x T) {}
                type G[T any] struct{}
                type L int
                """));
        assertEquals("class A\n  field c\n  field o", outline("java", "class A { Class<?> c = A.class; Object o = Foo.class.getName(); }"));
    }

    @Test
    public void headingNamesDropTheMarkers() throws Exception {
        assertEquals("heading Title\n  heading Sub", outline("markdown", "# Title ##\n\n   ## Sub\n"));
    }

    @Test
    public void typeScriptAndJavaScript() throws Exception {
        assertEquals("interface Foo\nalias Id\nalias Box\nenum Color\nmodule NS\n  function inner\nclass Svc\n  constructor constructor\n"
                + "  method run\nfunction top", outline("typescript", """
                import type { A } from "a";
                export interface Foo { bar(x: number): void; }
                type Id = string;
                type Box<T> = T;
                export enum Color { Red, Green }
                namespace NS { export function inner() {} }
                export abstract class Svc<T> {
                  constructor(private a: string) { super(); }
                  async run(x: number): Promise<void> { console.log(x); }
                }
                function top<T>(a: T): T { return a; }
                describe("x", () => { it("y", () => {}); });
                foo(bar);
                """));
        assertEquals("class A\n  constructor constructor\n  method go\nfunction f", outline("javascript", """
                class A { constructor(x) { super(x); }
                  async go(a, b) { await a; } }
                function f(x) { if (x) { return 1; } }
                const o = { m() { return 1; } };
                app.get('/', (req) => { });
                """));
    }

    @Test
    public void rustKotlinScala() throws Exception {
        assertEquals("struct P\nstruct U\nenum E\ntrait Tr\n  method a\nimpl P\n  method a\nmodule tests\n  function t\n"
                + "function top\nalias R", outline("rust", """
                pub struct P { x: i32 }
                struct U;
                pub enum E { A, B(i32) }
                pub trait Tr { fn a(&self); }
                impl<T> Tr for P<T> { fn a(&self) {} }
                mod tests { fn t() {} }
                pub(crate) fn top<T: Clone>(a: T) -> T { a }
                type R = Result<(), ()>;
                let f: fn(i32) -> i32 = foo;
                """));
        assertEquals("interface I\n  method m\nclass K\n  method m\nfunction gen\nalias S", outline("kotlin", """
                interface I { fun m() }
                class K : I { override fun m() {} }
                fun <T> gen(x: T): T = x
                typealias S = String
                """));
        assertEquals("trait T\n  method m\nmodule O\n  function main", outline("scala", """
                trait T { def m: Int }
                object O { def main(args: Array[String]): Unit = { def local() = 1 } }
                """));
    }

    @Test
    public void cAndCpp() throws Exception {
        assertEquals("struct node\nstruct point\nenum color\nfunction dup\nfunction add\nfunction main", outline("c", """
                #include <stdio.h>
                #define sq(x) ((x)*(x))
                #if defined(FOO)
                #endif
                typedef struct node { int v; struct node *next; } node_t;
                struct point { int x, y; };
                struct point origin;
                enum color { RED, GREEN };
                static int counter = compute(3);
                char *dup(const char *s);
                static inline int add(int a,
                                      int b) { return a + b; }
                int main(int argc, char **argv) { printf("x"); return 0; }
                MODULE_LICENSE("GPL");
                """));
        assertEquals("module ns\n  class Box\n    constructor Box\n    method get\n    struct Inner\nfunction ns::Foo::bar", outline("cpp", """
                namespace ns {
                template <class T> class Box : public Base {
                public:
                  explicit Box(T v);
                  T get() const { return v; }
                  struct Inner { int a; };
                };
                }
                void ns::Foo::bar(int x) { }
                """));
    }

    @Test
    public void scriptingLanguages() throws Exception {
        assertEquals("module Foo\n  class Bar\n    method initialize\n    method make\n    method ok?", outline("ruby", """
                module Foo
                  class Bar < Base
                    def initialize(x)
                      @x = x
                    end
                    def self.make; new; end
                    def ok?
                      true
                    end
                  end
                end
                """));
        assertEquals("function M.foo\nfunction M:bar\nfunction helper", outline("lua", """
                local M = {}
                function M.foo(a) return a end
                function M:bar() end
                local function helper(x) return x end
                local f = function(x) print(x) end
                """));
        assertEquals("function greet\nfunction build\nfunction other", outline("bash", """
                greet() {
                  echo hi
                }
                function build {
                  echo b
                }
                function other() { echo o; }
                if true; then echo x; fi
                """));
        assertEquals("class G\n  method run\ntrait T\nfunction top", outline("groovy", """
                class G { def run(x) { x }
                  def v = 1 }
                trait T { }
                def top() { }
                """));
    }

    @Test
    public void sqlAndDataFormats() throws Exception {
        assertEquals("struct public.users\nfunction app.f\nalias idx_u\nalias v", outline("sql", """
                CREATE TABLE public.users (id int);
                create or replace function app.f(x int) returns int as $$ select 1 $$;
                DROP TABLE old;
                CREATE UNIQUE INDEX idx_u ON users(id);
                create view v as select * from users;
                select * from table(foo);
                """));
        assertEquals("key name\nkey services\n  key web\n    key image\n    key ports\n  key db\n    key image\nkey list\n  key id\n  key val\n  key id",
                outline("yaml", """
                name: x
                services:
                  web:
                    image: nginx
                    ports: [ {a: 1}, 2 ]
                  db:
                    image: pg
                list:
                  - id: 1
                    val: a
                  - id: 2
                """));
        assertEquals("section package\nsection bin\nsection a.b", outline("toml", "[package]\nname = \"x\"\n[[bin]]\n[a.b]\n"));
        assertEquals("key a.b\nkey c", outline("properties", "# c\na.b = 1\nc: 2\n"));
    }

    @Test
    public void goDeclarationWithoutABodyDoesNotHideTheNextOne() throws Exception {
        assertEquals("function a\nfunction b\nstruct S", outline("go", """
                func a(x int) int
                func b() {}
                type S struct {}
                """));
    }

    @Test
    public void markdownHeadingsNestByLevel() throws Exception {
        assertEquals("""
                heading Title
                  heading Intro
                  heading Details
                    heading Deeper
                      heading Also deeper
                  heading Wrap-up
                heading Appendix""", outline("markdown", """
                # Title
                text here
                ## Intro
                ```
                # not a heading, it is code
                ```
                ## Details
                ### Deeper
                ###### Also deeper
                ## Wrap-up
                #not a heading
                # Appendix
                """));
        Outline outline = bundled("markdown", "# One\ntext\n## Two\n").getOutline();
        assertEquals("One", outline.roots().get(0).name());
        assertEquals("# One\ntext\n".length(), outline.roots().get(0).children().get(0).start());
    }

    @Test
    public void pythonClassesFunctionsAndMethods() throws Exception {
        assertEquals("""
                function top
                  function inner
                class Account
                  method __init__
                  method deposit
                  class Meta
                    method check
                function last""", outline("python", """
                import os

                def top(a):
                    def inner(b):
                        return b
                    x = lambda y: y
                    return inner(a)

                @dataclass
                class Account(Base):
                    rate = 0.1

                    def __init__(self, owner):
                        self.owner = owner

                    async def deposit(self, amount):
                        print("def not_this():")  # def commented():
                        return amount

                    class Meta:
                        def check(self): pass

                def last(): pass
                """));
    }

    @Test
    public void followedByDescribesWhatComesAfterTheName() throws Exception {
        RuleLexer.Definition definition = RuleLexer.read(new StringReader("""
                outline braces:
                  struct keyword struct  followed by "{" or ":" or word "final" or end
                  alias keyword type  followed by /(?:<[^\\r\\n]*>)?/ "="
                  function token IDENTIFIER  followed by "(" ")"
                initial CODE
                state CODE:
                  /[ \\t]+/ -> skip
                  words "struct type" -> KEYWORD
                  name -> IDENTIFIER
                  otherwise -> OPERATOR
                """));
        assertEquals("struct A\nstruct B\nstruct C\nalias Id\nalias Pair\nfunction run",
                render(doc(definition, """
                        struct A {
                        struct B : base
                        struct C
                        struct D(int x)
                        type Id = int
                        type Pair<K, V> = Map
                        type NotAnAlias int
                        run ( )
                        call(1)
                        """).getOutline()));
    }

    @Test
    public void contextualKeywordsAsNamesMakeNoEntries() throws Exception {
        assertEquals("class A\n  field record\n  method with\n  record P",
                java("class A { int record = 5; void with() {} record P(int x) {} }"));
    }

    @Test
    public void outlineActionOnALexerRuleMakesTheEntry() throws Exception {
        RuleLexer.Definition definition = RuleLexer.read(new StringReader("""
                outline braces:
                  ignore statement import
                initial CODE
                state CODE:
                  /{{ws}}/ -> skip
                  word "class" followed by name -> KEYWORD, outline class
                  words "struct union" followed by name /[{:]|final|$/ -> KEYWORD, outline struct
                  word "fn" followed by name "(" -> KEYWORD, outline function
                  words "class struct union fn" -> KEYWORD
                  name -> IDENTIFIER
                  pairs OPERATOR:
                    "{" "}"
                    "(" ")"
                  otherwise -> OPERATOR
                """));
        assertEquals("class A\nstruct S\nstruct U\nfunction f\nclass B",
                render(doc(definition, """
                        class A { Object o = Foo.class; }
                        struct S { }
                        union U : base { }
                        struct Other x;
                        fn f() { }
                        fn (int x);
                        class B { }
                        """).getOutline()));
    }
}
