# Document outline (design)

An outline is a tree of the declarations in a document (classes, their methods and fields, Go structs and
funcs, Markdown headings, ...). It is built from what the lexer already knows, without a parser. It is
**optional**: a grammar that declares no `outline` strategy has no outline, costs nothing, and
`SyntaxDocument.getOutline()` says so (`supported() == false`).

## 1. What the lexer marks

A declaration is marked on one **anchor token**, in `Token.symbolFlags`. There are three kinds of anchor:

- **Keyword** (`class`, `def`, `func`, `type`): the builder takes the name as the next identifier token. For
  function kinds it first skips one `( ... )` group (a Go receiver, which makes it a method) and requires the
  name to be followed by `(` or `[`, so function literals and `Foo.class` are not entries.
- **Whole line** (Markdown headings, sections): the name is the token text without `#`, `[`, `]` and blanks.
- **Name** (Java methods and fields, where no keyword exists): the token itself is the name.

The flags:

| Bits | Meaning |
|---|---|
| 0-3 | existing: `DEFINITION`, `REFERENCE`, `FUNCTION`, `CLASS` |
| 4-7 | outline detail, 1..15; 0 = not an outline entry (these four bits used to be free for applications) |

An outline entry is a token with `DEFINITION` set and a nonzero detail. The coarse bit selects the group, the
detail the entry kind (`OutlineKind`):

| Group | Kinds (detail 1, 2, 3, ...) |
|---|---|
| `CLASS` (containers) | class, interface, enum, struct, record, trait, module, annotation, impl |
| `FUNCTION` | function, method, constructor |
| neither | field, constant, variable, property, enum-constant, heading, section, key, alias |

`Token.outlineKind()` returns the `OutlineKind` or null.

In a grammar a rule says it with `outline <kind>` (it implies `symbol DEFINITION` and the group):

```
words "class" -> KEYWORD, outline class
```

The kind names are the lower-case enum names, `enum-constant` with a hyphen. For `levels` outlines the
token's `kind` is the level (1 = top).

## 2. Nesting

The header chooses how the tree is built: `outline braces | indent | levels | flat`. The builder makes one pass
over the token list (not `getPairFor` per token, which scans).

- **braces**: a stack of `{ }` frames (pair id 3). A declaration is *pending* until its next `{` (its body) or
  `;` (no body). An anchor is accepted only while nothing is pending and the innermost frame is the top
  level or a container body. So method and field bodies (initializers, lambdas, anonymous classes) swallow the
  anchors inside them, and locals never appear. Names inside parentheses (arguments, annotation arguments,
  parameters) are ignored too. Kinds that cannot have a body (aliases, headings, ...) are never pending, and
  a new type or function abandons a pending one (Go has no `;` to close a bodyless declaration). In an `enum` body the entries before the first `;` are constants
  and are ignored. A function directly in a container becomes a method; a method named like its container
  becomes a constructor.
- **indent**: a stack on the line indent of the name (tab stop 8). An entry ends before the next anchor at the
  same or a lower indent.
- **levels**: a stack on `kind` (the level). An entry ends before the next anchor of the same or a lower level.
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
4. UI: `jsyntaxpane.components.OutlinePanel` (a `JTree` that follows edits and the caret, navigates on click, has Fields/Constants/Variables toggles, hidden by default, and a name filter) and the `show-outline` action (Ctrl+F12, offered by every language with an outline) that shows it in a popup: type to filter, Up/Down, Enter or double click to go, Esc to close. Done.

## 5. Limits

It is a heuristic over tokens. Declarations the lexer cannot tell from statements at class level (for example
unusual formatting) are missed or, rarely, misread. Enum constants, local and anonymous classes and lambdas are
deliberately not in the tree.

Known gaps: C and C++ declarations inside `extern "C" { }` are skipped (an anonymous brace frame); Ruby, Lua and
SQL entries do not nest by `end`/`begin` (Ruby nests by indentation, Lua and SQL are flat lists); C/C++ function
definitions are recognized by `name (` at file or class level, so prototypes appear too; Kotlin and Scala
expression-bodied functions (`def f = ...`) have no body to close, so the next declaration ends them.
