# Document outline (design)

An outline is a tree of the declarations in a document (classes, their methods and fields, Go structs and
funcs, Markdown headings, ...). It is built from what the lexer already knows, without a parser. It is
**optional**: a grammar without an `outline` block has no outline, costs nothing, and
`SyntaxDocument.getOutline()` says so (`supported() == false`).

## 1. The `outline` block

The outline is its own section of the grammar header. The lexer and the tokens are untouched: the builder
reads the token stream and the text, and the header says what to look for.

```
outline braces:                       # how entries nest: braces | indent | levels | flat
  class       keyword class           # the name is the next identifier
  struct      keyword type  followed by /(?:\[[^\]\r\n]*\])?/ word "struct"
  function    keyword func
  heading     token KEYWORD /^ {0,3}(#{1,6})[ \t]+(.*?)[ \t#]*$/  level 1  name 2
  member                              # methods and fields by the shape of the statement
  skip /^[ \t]*#/                     # lines that are not code
  ignore name /[A-Z][A-Z0-9_]*/       # names that are never members
  ignore statement package import     # statements that declare nothing
```

Lines of the block:

- **`<kind> keyword w1 w2 ...`** an entry when a token (a keyword, type or identifier) has one of these texts.
  The name is the next identifier. For function kinds one `( ... )` group may come first (a Go receiver, which
  makes it a method) and then the name must be followed by parameters, so function literals and `Foo.class`
  are not entries. A generic `<T>` list, Ruby's `self.` and qualified names (`a.b`, `A::B`, Lua `a:b`) are
  handled; `impl Trait for Type` is named after the type.
- **`<kind> token TYPE [/regex/]`** an entry when a token of that type matches. The name and level are groups
  of the regex (`name N`, `level N`; without a regex the whole token is the name). For `levels` the level is
  the length of the `level` group.
- Both forms accept **`followed by ...`**, what comes after the name (the same alternatives as in a state
  rule: literals, `word`, `words`, `end`, `/regex/`, joined by `or`). For a keyword rule the name is
  the identifier after the keyword; for a token rule the token is the name:
  `struct keyword struct union  followed by "{" or ":" or end`,
  `alias keyword type  followed by /(?:<[^\r\n]*>)?/ "="`.
  A name may contain `$`.
- **Preferred for keywords: the `outline` action on a lexer rule.** The rule that highlights the keyword says
  it makes an entry (the header's `outline` block then only holds `member`, `skip`, `ignore`):
  ```text
  patterns:
    typeParams /(?:\[[^\]\r\n]*\])?/

  state CODE:
    word "class" followed by name -> KEYWORD, outline class
    word "type" followed by name /{{typeParams}}/ word "struct" -> KEYWORD, outline struct
    word "struct" followed by name /[{:<]/ or name word "final" or name end -> TYPE, outline struct
  ```
  In `followed by`, the leading `name` is the entry's own name and what follows is what must come after it.
  Without `followed by` any following identifier is the name. If the guard fails the rule is skipped and the
  plain keyword rule highlights the word, with no entry. Needs an `outline braces|indent|levels|flat:` block.
- Both forms also accept **`after w1 w2 ...`** (the token before must be one
  of these, like SQL's `create or replace function`). Rules are tried in order; `ignorecase` after the
  strategy compares keywords ignoring case.
- **`member [function] [field] [body]`** finds declarations that have no keyword. Statements start after
  `;`, `{` or `}`. The name before the first `(` is a function, the name before the first `=` or the `;` is a
  field. `body` means a function counts only if a `{` follows its parameters (so `foo(x);` is not one).
  Annotations and their arguments are skipped.
- **`skip`**, **`ignore name`**, **`ignore statement`**: C preprocessor lines, macro calls, `package` and
  `import`.

The kinds are the lower-case names of `OutlineKind`, `enum-constant` with a hyphen:

| Group | Kinds |
|---|---|
| containers | class, interface, enum, struct, record, trait, module, annotation, impl |
| functions | function, method, constructor |
| other | field, constant, variable, property, enum-constant, heading, section, key, alias |

## 2. Nesting

The strategy chooses how the tree is built. The builder makes one pass
over the token list (not `getPairFor` per token, which scans).

- **braces**: a stack of paired `{ }` frames. A declaration is *pending* until its next `{` (its body) or
  `;` (no body). An anchor is accepted only while nothing is pending and the innermost frame is the top
  level or a container body. So method and field bodies (initializers, lambdas, anonymous classes) swallow the
  anchors inside them, and locals never appear. Names inside parentheses (arguments, annotation arguments,
  parameters) are ignored too. Kinds that cannot have a body (aliases, headings, ...) are never pending, and
  a new type or function abandons a pending one (Go has no `;` to close a bodyless declaration). In an `enum` body the entries before the first `;` are constants
  and are ignored. A function directly in a container becomes a method; a method named like its container
  becomes a constructor.
- **indent**: a stack on the indent (tab stop 8): the line indent for a keyword, the column of the name for a token rule (YAML keys). An entry ends before the next anchor at the
  same or a lower indent.
- **levels**: a stack on the level. An entry ends before the next anchor of the same or a lower level.
- **flat**: a list.

Later: XML element nesting and `end`-keyword matching (Ruby, Lua).

Leaf entries (methods, fields) end at their body or their `;`, which is approximate; use it for folding and
"which entry is the caret in", not for exact ranges.

## 3. API (package `jsyntaxpane.outline`)

```java
Outline SyntaxDocument.getOutline()            // lazy, cached until the next edit
record Outline(boolean supported, List<OutlineNode> roots) { List<OutlineNode> pathAt(int offset); }
record OutlineNode(OutlineKind kind, String name, int start, int nameStart, int nameEnd, int end,
                   List<OutlineNode> children)
Lexer.outlineStrategy()                         // default NONE; RuleLexer reads it from the header
```

Offsets are those of the document at the time of the call. There is no incremental tree maintenance: building is
linear in the number of tokens, only when asked, and a UI should debounce on document changes.

## 4. Rollout

1. Core (flags, rule syntax, header directive, builder, `getOutline`) with Java. Done.
2. Go, Markdown, Python. Done.
3. Remaining grammars: JavaScript, TypeScript, Kotlin, Scala, Rust, C, C++, Groovy, Ruby (by indent), Lua (flat), Bash, SQL (flat, `CREATE ...` objects), YAML (keys by indent), TOML (flat tables), Properties (flat keys). Done. Not done: XML, JSON, Clojure.
4. UI: `jsyntaxpane.components.OutlinePanel` (a `JTree` that follows edits and the caret, navigates on click, has Fields/Constants/Variables toggles, hidden by default, and a name filter) and the `show-outline` action (Ctrl+F12, offered by every language with an outline) that shows it in a popup: type to filter, Up/Down, Enter or double click to go, Esc to close. Done. `OutlineComponent` docks the panel next to the editor in a split pane (`toggle-outline`, Ctrl+Shift+F12; `Outline.Side` left|right, `Outline.Width`); the tester's outline button toggles it. `BreadcrumbBar` / `BreadcrumbComponent` show the entries around the caret as one clickable line (`Class › method`) above or below the editor (`toggle-breadcrumbs`, Ctrl+Alt+B; `Breadcrumbs.Position` top|bottom).
5. Navigation, built on the outline: `Symbols` resolves the name under the caret to the entries that declare it (nearest scope first) and lists its uses. `goto-definition` (F12, or Ctrl+click, which underlines the name while Ctrl is held) jumps, or lists several definitions in a popup; `find-usages` (Shift+F12) lists every use in the document; `navigate-back` (Alt+Left) returns. It is by name, not scope analysis. Done.

### Local scopes (`local` lines, `braces` only)

```
outline braces:
  local typed                  # `Type name` then one of = ; , ) :  (Java, C, C#); generics and arrays ok
  local after var const        # the name right after one of these words
  local before :=              # `a, b := f()`: the names before this text
```

Every `{ }` block that is not the body of a type is a scope; the names these rules find are declared in it.
Parameters and the variables of `for (...)` / `catch (...)` belong to the block after the parentheses. A name
resolves to the nearest earlier declaration in its own or an enclosing scope (`jsyntaxpane.outline.Scopes`,
`SyntaxDocument.getScopes()`), so shadowing works, and `.x` / `->x` is never a local. `Symbols.resolve` fills
`Target.local()`; for a local, go-to-definition jumps to its declaration and `find-usages` lists only the
tokens that resolve to it (in this document, never the workspace). Members and anything outside a function stay
with the outline, by name. Limits: no types (`typed` misses Go's `a, b int` parameters, so Go declares only `var`
and `:=`); lambda parameters without a type are not found; an indent language (Python) has no scopes yet.

## 5. Limits

It is a heuristic over tokens. Declarations the lexer cannot tell from statements at class level (for example
unusual formatting) are missed or, rarely, misread. Enum constants, local and anonymous classes and lambdas are
deliberately not in the tree.

Known gaps: C and C++ declarations inside `extern "C" { }` are skipped (an anonymous brace frame); Ruby, Lua and
SQL entries do not nest by `end`/`begin` (Ruby nests by indentation, Lua and SQL are flat lists); C/C++ function
definitions are recognized by `name (` at file or class level, so prototypes appear too; Kotlin and Scala
expression-bodied functions (`def f = ...`) have no body to close, so the next declaration ends them.

The workspace index ([WORKSPACE-INDEX.md](WORKSPACE-INDEX.md)) collects these outlines from every file of a folder, for navigation across files.
