# The .syntax format

A language is one `.syntax` file. It has two parts, in this order:

1. a **header**: facts about the language (name, content types, file extensions, comment syntax, completions,
   snippets, actions, menu, outline and fold rules). Optional.
2. the **lexer**: `initial`, `kind`, `identchars` and `import` lines, then `state` blocks of rules that turn text
   into tokens. The only required part (at least one `state`).

How the lexer runs underneath is in [LEXER.md](LEXER.md). Bundled grammars are in
[src/main/resources/jsyntaxpane](../src/main/resources/jsyntaxpane); `java.syntax` and `python.syntax` are good models.

## A first grammar

Save this as `example.syntax`:

```text
language "Example"
type text/example
files ex
comment "#"

# Rules are tried in order at the current position; the first match wins.
state CODE:
  /[ \t]+/ -> skip
  "#" -> COMMENT, enter LINE_COMMENT
  "\"" -> STRING, enter STRING
  words "if else while return function" -> KEYWORD
  /[A-Za-z_]\w*/ -> IDENTIFIER
  /[0-9]+(?:\.[0-9]+)?/ -> NUMBER
  "{" -> OPERATOR, pair 1
  "}" -> OPERATOR, pair -1
  otherwise -> OPERATOR

state LINE_COMMENT:
  otherwise -> COMMENT
  eol -> pop

state STRING:
  "\"" -> STRING, pop
  /\\./ -> STRING2
  otherwise -> STRING
```

Put the file in the `grammars` folder of a [config folder](CONFIG-FOLDER.md) and call
`DefaultSyntaxKit.initKit(folder)`; then `editor.setContentType("text/example")` works, and Workspace opens
`*.ex` files with it. Other ways to register it are at the end of this page.

## Part 1: the header
### Header rules

- One directive per line, `keyword args`, before the first `state`. Blocks (`abbreviations`, `completions`, `action`, `popup`, `config`) are
  `keyword ...:` followed by indented lines, like `state`.
- Only the main grammar's header applies. Headers of `import`ed grammars are ignored (as `identchars` is today
  for kit purposes).
- Unknown directive, bad argument or duplicate singleton directive: error with file and line number.
- Everything is optional. The default kit config supplies the rest.

### How it is applied

Directives compile down to the same `Action.*` / `Components` / `PopupMenu` properties the kits use today, as
one more `Configuration` layer. No action or kit machinery changes. Layer order, lowest first:

1. `defaultsyntaxkit/config.properties`
2. the `extends` parent's header layer
3. this file's directives
4. this file's `config:` block
5. translations (`jsyntaxpane/<name>_<locale>.properties`)

### Directives

| Directive | Meaning | Replaces |
|---|---|---|
| `language "Rust"` | display name; also the language submenu title | (parsed and dropped today) |
| `extends c` | inherit the parent's header layer (cpp→c, groovy→java). Kit config only; `import` stays lexer composition | `Extends` |
| `type text/rust text/x-rust` | content types served by this grammar; several per line, several lines allowed | `kitsfortypes.properties` (removed) |
| `files rs` | file extensions (without a dot) or complete names, used by Workspace | `extensions.properties` |
| `comment "//"` | line comment for toggle-comments | `Action.toggle-comments.LineComments` |
| `comment "<!--" "-->"` | block comment; selection required | `TemplateAction` + `Template` + `MustHaveSelection` |
| `autoclose "()" "[]" "\"\""` | the pairs auto-closed on typing. Candidates: `()` `[]` `''` `""`. Omitted = all four; `autoclose none` = none | `Action.parenthesis/brackets/quotes/double-quotes =` (empty) |
| `dedent` | a typed `}` unindents its line | `Action.close-curly` |
| `outline <strategy>:` block | how declarations are found and nested for the outline (`Ctrl+F12`, `OutlinePanel`); see [OUTLINE.md](OUTLINE.md) | `show-outline`, `toggle-outline` actions |
| `fold:` block | what can be folded (`braces`, `brackets`, `comments`, `outline`, `indent`, `imports words`), each optionally `collapsed`; see [FOLDING.md](FOLDING.md) | `toggle-fold`, `fold-all`, `unfold-all` actions, fold lane in the ruler |
| `blocks indent ["opener" ...]` | blocks are set by indentation (Python, YAML): Enter after a line ending in an opener (default `":"`) indents one level | `Action.jindent` (`IndentBlockAction`) |
| `semicolon` | Ctrl+; adds the missing `;` (action and menu entry) | `Action.semicolon*` |
| `mark IDENTIFIER FUNCTION CONSTANT TYPE` | highlight other occurrences of the caret token, for these kinds | `Components` + `TokenMarker.TokenTypes` (java) |
| `completions res:path` or `completions https://...` | keyword list for `KeywordCompletionProvider` | `Completion.Providers` + `ItemsURL` (lua) |
| `completions class com.x.Provider` | explicit provider class, overrides autodetect | `Completion.Providers` |
| `completions:` block | inline completion words and quoted phrases | bundled keyword files |
| `abbreviations:` block | abbreviations and snippet templates offered by Tab, F8 and completion | separate abbreviation files |

Examples with lines like `comment "//"` expand as the table says. `comment` and `semicolon` are shorthand for
`action` blocks and take part in the popup like any other action.

#### Completion provider autodetect

If `completions` is absent, the kit looks for a provider named
`jsyntaxpane.completion.<Language>CompletionProvider`. Explicitly registered providers remain available.
Inline completion entries are separated by whitespace; quote phrases and entries starting with `#`.

### files directive

```
type text/example text/x-example
files ex example.conf
```

Workspace maps extensions and complete file names to the first content type. Names are case-insensitive;
a complete name takes precedence over an extension. A custom grammar's associations are registered with
`DefaultSyntaxKit.registerSyntax`, using its explicit content type. `ContentTypes.register` overrides them.

### abbreviations block

```
abbreviations:
  pr "print(#{p:})"
  def "def #{p:name}(#{p:args}):\n    #{p:pass}"
  main """
    if __name__ == "__main__":
        #{p:main()}
  """
```

Each line has an abbreviation followed by a quoted template. Use `\n`, `\t`, `\"` and `\\` for newlines,
tabs, quotes and backslashes; `#{p:default}` marks an editable tab stop. Duplicate names are errors.
For multiline templates, put `"""` after the abbreviation and on a closing line at the same indentation.
The common indentation of nonblank content lines is removed; blank lines are preserved. Quotes and
backslashes in the body are literal, and no newline is added after the last content line. Use the quoted
one-line form if a template needs a line consisting solely of `"""` or spaces on a blank line.
The grammar's content types and aliases use these snippets automatically. `extends` inherits kit configuration,
not abbreviations; declare the abbreviations each grammar needs. Imported grammar headers are ignored.
Registered `AbbreviationProvider`s remain supported and can override a grammar abbreviation.

### action block

```
action prettify:
  class jsyntaxpane.actions.XmlPrettifyAction
  key control P                  # or: key typed >
  text "Reformat XML"
  tooltip "Reformat XML"
  icon comment.png
  set IndentAmount 2             # -> Action.prettify.IndentAmount
```

- Defines a new action, or overrides fields of an existing one by name (`action unindent:` with just `text`).
- Field names map 1:1: `class`/`key` → `Action.<name> = <class>, <key>`, `text` → `.MenuText`,
  `tooltip` → `.ToolTip`, `icon` → `.SmallIcon`, `set X v` → `.X = v`.
- A new action must have `class`. `key` is optional.

### popup block

```
popup:
  @default-edit
  -
  toggle-comments
  submenu xml "XML":
    prettify
    tag-close
  -
  @edit-tools
```

Items: action name, `-` separator, `@default-edit`, `@edit-tools` (today's `${DEFAULT_EDIT_MENU}` and
`${EDIT_TOOLS_MENU}`), `submenu id "Title":` with indented items (`id` optional, used by translations). An explicit `popup:` replaces the menu
entirely.

Without `popup:` the menu is derived: `@default-edit`, `-`, the language actions, `-`, `@edit-tools`. Language
actions are the `action` blocks plus those implied by `comment`/`semicolon`. **Two or more** go into a submenu
titled by `language`; exactly one goes directly into the main menu; none, no section and no extra separator.

### config block

```
config:
  Style.KEYWORD = 0x3333ee, 0
  PairMarker.Color = 0xffeeaa
```

Raw `.properties` lines, indented, layered above the directives. The escape hatch for anything without a
directive (styles, `Components`, anything rare). Never needed for the common cases.

### Translations

Optional sidecar bundles beside the grammar: `<grammar>_<locale>.properties`, standard `ResourceBundle`
fallback (`de_CH` → `de` → root). The English text lives in the `.syntax` file; a bundle only overrides.

```
action.surround-try.text    = Try-Catch-Block
action.surround-try.tooltip = Auswahl mit einem Try-Catch-Block umgeben
submenu.SURROUND_WITH       = Umschließen mit
```

User-supplied grammars get the same treatment by adding a bundle next to their `.syntax`. The seven
`javasyntaxkit/config_xx.properties` files convert mechanically (`Action.X.MenuText` → `action.X.text`,
`.ToolTip` → `.tooltip`).

### Examples

```
# rust
language "Rust"
type text/rust
comment "//"
autoclose "()" "[]" "\"\""          # no ' pairing: it is a lifetime marker
dedent "}"
semicolon

# python
language "Python"
type text/python text/x-python
comment "#"
blocks indent ":"

# xml
language "XML"
type text/xml
comment "<!--" "-->"
autoclose none
action prettify:
  class jsyntaxpane.actions.XmlPrettifyAction
  key control P
  text "Reformat XML"
  set IndentAmount 2
action tag-close:
  class jsyntaxpane.actions.XmlTagCompleteAction
  key typed >
```

### Notes

- No `wordchars` directive: `Action.indent.WordRegex` and `Action.complete-word.WordsRegexp` are plain action
  parameters, so `action indent:` with `set WordRegex "..."` does it.
- An `action` block with `key` and no `class` adjusts an existing action and keeps its class (`action
  toggle-comments:` / `key control NUMBER_SIGN`). `off` removes an action (empty `Action.<name>`).
- A submenu `id` must be a plain identifier (`submenu surround "Surround with":`); its title is stored as
  `Submenu_<id>` because `${...}` substitution only accepts word characters. Translation key: `submenu.<id>`.
- The derived menu works through `${LANGUAGE_MENU}` in the default `PopupMenu`; it is empty unless the header
  defines language actions. Only actions with a `class` and a `text` count (typed-key helpers like `tag-close`
  stay out of menus), plus `semicolon` and the token marker implied by `mark`.
- Translations are found by grammar name on the class path (`jsyntaxpane/<name>_<lang>[_<country>].properties`,
  UTF-8), so they work for grammars you register yourself as well.
- `completions https://...` and `res:` feed `KeywordCompletionProvider`; with no `completions` line the kit
  uses `jsyntaxpane.completion.<Language>CompletionProvider` if that class exists.
- `extends` names a bundled grammar. A grammar you register yourself can use it, but cannot be the parent.
- `new DefaultSyntaxKit(name, definition)` builds an uncached kit from a grammar in memory, header included;
  `GrammarPlayground` uses it, so header edits show live.

## Part 2: the lexer

Everything below comes after the header. Put `initial`, `kind`, `identchars`, `import` and the optional
`patterns` section before the states. `#` starts a line comment outside quoted literals and regexes.

```text
language "Example"
kind "doc.tag" = 1
initial CODE

# Rules are tried in order.
state CODE:
  word "function" -> KEYWORD, enter FUNCTION_NAME
  word "if" -> KEYWORD
  "/*" -> COMMENT, enter DOC_COMMENT
  "\"" -> STRING, enter STRING
  "{" -> OPERATOR, pair 3, balanceOpen
  "}" -> OPERATOR, pair -3, balanceClose
  /[A-Za-z_]\w*/ -> IDENTIFIER
  /[0-9]+/ -> NUMBER
  otherwise -> DEFAULT

state FUNCTION_NAME:
  /[ \t]+/ -> DEFAULT
  /[A-Za-z_]\w*/ -> IDENTIFIER, symbol DEFINITION FUNCTION, pop
  otherwise -> pop, retry

state DOC_COMMENT: # Highlight tags inside comments.
  "*/" -> COMMENT, pop
  /@[A-Za-z_]\w*/ -> COMMENT, kind "doc.tag"
  otherwise -> COMMENT

state STRING: # Interpolations temporarily return to CODE.
  "\"" -> STRING, pop
  /\\./ -> STRING2
  "${" -> STRING2, enter CODE balanced
  otherwise -> STRING
```

The first state is initial if `initial` is omitted. Quoted literals use `\\`, `\"`, `\n`, `\r` and `\t` escapes. Regexes
use Java `Pattern` syntax between `/` delimiters; escape a delimiter as `\/`.

### Rules and matching

**Named patterns.** Define reusable regex fragments before the states and refer to them inside regex rules
with `{{name}}`:

```text
patterns:
  letter /[a-z]/i
  name /{{letter}}[a-z0-9_]*/i

state CODE:
  /{{name}}(?=[ \t]*\()/ -> FUNCTION
  /{{name}}/ -> IDENTIFIER
```

Fragments may refer to other fragments, including ones declared later. Each is scoped as a noncapturing
group, so alternation and repetition compose without changing a rule's capture numbers. Fragments must be
complete regexes without capturing groups, backreferences or `${1}` state arguments; those remain available
in the surrounding rule. `/i` on a fragment applies only to that fragment. References are not expanded in
character classes, escaped text or `\Q...\E` quoted text. Unknown names, duplicate names, invalid regexes
and circular references are errors.

An imported `.syntax` file can provide patterns as well as states. Use its import alias:

```text
import "common" as common
state CODE:
  /{{common.javaIdentifier}}/ -> IDENTIFIER
```

The bundled [common.syntax](../src/main/resources/jsyntaxpane/common.syntax) provides shared patterns.
A file containing just `patterns:` (and optional imports) is a pattern library; it need not define a
state or a content type. Each file exports its own patterns; imported patterns are accessed through their
alias. Expansion happens when the grammar is loaded, not while lexing.

Rules are tried in order **at the current position**; the first match wins.
`word` requires identifier boundaries (see `identchars`). `words "if else for"` matches any of the
listed whole words with one identifier scan and a hash lookup; prefer it to a regex
alternation for keyword lists. Use `-> skip` instead of a token type (for example `otherwise -> skip` or
`/[ \t]+/ -> skip`) to consume text without emitting a token, leaving a gap as other lexers do
for whitespace; it can be combined with actions such as `pop`. `otherwise` consumes one character,
and text with no matching rule is left unstyled. Rules match within one line;
use pushed states for multiline constructs. An unclosed state remains active
across lines and incremental edits. Empty matches are rejected, including
zero-width matches detected at runtime. Avoid pathological regexes: Java regex
backtracking has no built-in execution timeout.

**Outline entries.** A rule can also make a document-outline entry with `outline KIND`
(`class`, `interface`, `enum`, `function`, ...). The grammar needs an `outline braces|indent|levels|flat:`
block in its header; see [OUTLINE.md](OUTLINE.md):

```text
word "class" followed by name -> KEYWORD, outline class
word "def" -> KEYWORD, outline function
```

`enter` moves into a state and a state is left by its `exits:` section (or an explicit `pop`);
`unmatched -> retry` inside `exits:` leaves without consuming the current character (the explicit form is
`otherwise -> pop, retry`). Popping the initial state is an error.
A balanced `enter` counts braces using rules
explicitly marked `balanceOpen` and `balanceClose`: the close at depth zero
pops the balanced state. Strings and comments pushed inside it keep their own
state, so their braces don't alter its depth. Mark paired delimiters separately
with `pair` for the editor's matching-bracket actions.

**Names and `followed by`.** `{{ws}}` is predefined too: blanks within a line (`/{{ws}}/ -> skip`).
`name` is predefined: an identifier, as the grammar's `identchars` define
it. It is a rule on its own (`name -> IDENTIFIER`) and a pattern (`{{name}}`); define a pattern called `name`
to replace it. Any rule except `otherwise` and `eol` can end its match side with `followed by`, a check on
what comes next on the same line (blanks skipped, comments not):

```text
name followed by "(" -> FUNCTION
words "record var to with" followed by name -> KEYWORD     # a keyword only before a name: `int record = 1` is not
word "open" followed by word "module" -> KEYWORD
word "sealed" followed by words "class interface" -> KEYWORD
```

What follows is one or more alternatives separated by `or`. An alternative is a sequence (blanks allowed
between its parts) of: a quoted literal, `word "x"`, `words "x y"`, `name`, `end` (end of line) or a
`/regex/`. Regexes in state rules can use named patterns:

```text
patterns:
  typeParams /(?:\[[^\]\r\n]*\])?/

state CODE:
  word "type" followed by name /{{typeParams}}/ word "struct" -> KEYWORD
  name followed by "(" -> FUNCTION
  /\b(?:if|while)\b/ followed by "(" or "{" or end -> KEYWORD
```

`not followed by` is the opposite: the rule applies only if that text does not come next
(`/[A-Z]+/ not followed by name -> CONSTANT`). The text checked is not part of the token. It compiles to a regex lookahead, so a `words` match keeps its
identifier boundaries.

**Symbols.** `symbols "<= >= == = < >" -> OPERATOR` matches any of the listed punctuation. Write them in any
order: the longest one that fits wins (`>>=` before `>`). The symbols are literal text, not regexes.

**To the end of the line.** `"//" to eol -> COMMENT` matches the literal and everything after it on the line
(the regex `//.*`). It follows a quoted literal only.

**State exits.** Put an `exits:` section first in a state to collect the rules that return to its
parent:

```text
state STRING:
  exits:
    "\"" -> STRING
    eol, unless after kind "cont"
  /\\$/ -> STRING, kind "cont"
  /\\./ -> STRING
  otherwise -> STRING

state NAME:
  exits:
    /[A-Za-z_]\w*/ -> IDENTIFIER
    unmatched -> retry
  /[ \t]+/ -> skip
```

Literal, `word`, `words` and regex exits consume and emit their match (or `skip` it), then pop.
They are tried in section order before the state's ordinary rules and accept the same metadata and
conditions, but not another transition. Ensure ordinary rules do not consume past a closing delimiter.
`eol` pops at the end of the line and can have `after` or `unless after` conditions.
`unmatched -> retry` pops without consuming when none of the ordinary rules matches, so the parent can
retry that character; it cannot be combined with an `otherwise` rule in the same state. The section
compiles to ordinary rules and transitions; explicit `pop` and `otherwise -> pop, retry` remain available.

**Pairs.** Declare ordinary literal pairs together at the point where their rules should be tried:

```text
state CODE:
  pairs OPERATOR:
    "(" ")"
    "[" "]"
    "{" "}"
  otherwise -> skip
```

The compiler makes an opening and closing rule for each line and assigns their matching identities.
The same pair declared in multiple states or imported grammars shares an identity. Explicit numeric
`pair` rules use separate identities and remain available for special cases such as regex delimiters
or rules with different actions; use one form consistently for delimiters that must match each other. A pair's
delimiters must be distinct, nonempty, single-line literals. Pair declarations do not change state
or enable brace balancing; use the existing balanced-state actions when needed.

**Kits and file names.** A custom kit class that calls the no-argument `super()` of `DefaultSyntaxKit`
gets its lexer from the bundled grammar named after the class (`PythonSyntaxKit` reads
`jsyntaxpane/python.syntax`; `DefaultSyntaxKit.syntaxName(Class)` gives the name). `RuleLexer.bundled("python")` returns the shared definition. Imports use the same files.

**Identifier characters.** `word` and `words` match whole identifiers: Unicode letters, digits,
combining marks and `_`. A grammar adds more with `identchars "$"` (Java, JavaScript) or
`identchars "-"` (Lisp-like and shell-like names); imported grammars add theirs.

**Sharing rules.** `include NAME` inserts every rule of another state at that point, so
states can share rules instead of copying them; rules after the include are tried after
the included ones. Circular includes and rules that follow an included `otherwise` are errors.

```text
state EXPR:                 # a ${...} interpolation: all of CODE, plus its own end
  "}" -> OPERATOR, pop
  include CODE
```

**Remembering text in a state.** `enter NAME(1, 2)` stores regex groups of the rule as the
state's arguments, and rules of that state use them as `${1}`, `${2}` in literals and regexes
(a regex argument is quoted). The arguments are part of the saved lexer state, so incremental
edits and multi-line constructs work.

```text
state CODE:
  /r(#*)"/ -> STRING, enter RAW(1)          # Rust raw string: r##"..."##
state RAW:
  "\"${1}" -> STRING, pop                  # closes only with the same number of #
  otherwise -> STRING
```

`enter NAME(^1)` hands on the current state's own argument instead of a group, and
`switch NAME(...)` replaces the current state rather than stacking on it. Together they let a
line-level state pass its context along (YAML block scalars carry the indentation of the line that
opened them).

**End of line.** An `eol` rule fires once at the end of every line in its state, after the other
rules, and may carry conditions against the last token on that line. A single-line string pops
itself back to code this way unless the line ended in a continuation:

```text
state STRING:
  /\\$/ -> STRING, kind "cont"
  eol -> pop, unless after kind "cont"
```

**Embedding another grammar.** `import "script" as js` (before the states) loads
`jsyntaxpane/script.syntax` (or whatever your `RuleLexer.Imports` returns) and adds its states
under the alias. Refer to them as `js.STATE`, or just `js` for its initial state, in `enter` and
`include`. Each grammar keeps its own kinds and states, so a host can enter an embedded
language and leave it with its own closing rule:

```text
import "javascript" as js
state HTML:
  "<script>" -> KEYWORD2, enter SCRIPT
state SCRIPT:
  "</script>" -> KEYWORD2, pop
  include js
```

**Conditions on the previous token.** `, after IDENTIFIER NUMBER kind "close"` applies a rule only
if the previous non-comment token had one of those types or kinds; `, unless after ...` is the
opposite. A typical use is a regex literal that is allowed only where a division is not:

```text
  /\/(?![*\/])([^\/\\\n]|\\.)+\// -> REGEX, unless after IDENTIFIER NUMBER STRING kind "close"
```

**Case-insensitive rules.** `words ignorecase "select from where"` and `/regex/i`.

Kinds can be numbers or declared names with stable nonzero `short` IDs.
`language.kind("doc.tag")` returns the ID for programmatic style configuration;
the example uses `Style.COMMENT.1` for the tag. Symbol flags are optional hints.
Custom flag bits can be combined with named flags, for example
`symbol DEFINITION FUNCTION 16`.

## Tokens: types, kinds, flags

A rule's `-> TYPE` is a [`TokenType`](../src/main/java/jsyntaxpane/TokenType.java) (`KEYWORD`, `STRING`, `COMMENT`,
`IDENTIFIER`, ...), which decides the colour through the `Style.*` keys ([themes](CONFIG-FOLDER.md#themes)).

- **kind**: a language-specific subtype of a type, a nonzero `short`. Declare names with `kind "doc.tag" = 1`
  (or let them be numbered) and use `kind "doc.tag"` on a rule. Style one with `Style.COMMENT.1` (and
  `DarkStyle.COMMENT.1`); a kind without a style uses its base type's style. Kinds also drive rules
  (`after kind "close"`), the outline and folding.
- **flags**: `symbol DEFINITION FUNCTION`, hints for navigation (`DEFINITION`, `REFERENCE`, `FUNCTION`, `CLASS`;
  bits 4-7 are free: `symbol DEFINITION FUNCTION 16`). They are hints, not resolved symbols.
- **pair**: `pair 1` on an opener and `pair -1` on its closer make bracket matching and rainbow brackets work.
  Use one number per kind of bracket.

Token equality and ordering include kind but ignore the pair value and symbol hints.

## Other ways to register a grammar

- **Config folder** (above): nothing to code. See [CONFIG-FOLDER.md](CONFIG-FOLDER.md).
- **From code:** `DefaultSyntaxKit.registerSyntax("text/example", "example", RuleLexer.read(reader))`, then
  `editor.setContentType("text/example")`. The name selects the kit configuration; the `type` lines of the
  header are registered too.
- **In your jar:** put the file at `jsyntaxpane/<name>.syntax` and call `DefaultSyntaxKit.registerSyntax("text/example", "example")`
  once at startup. (The `jsyntaxpane/grammars` index is only for the grammars bundled with this library.)
- **Without a kit:** `editor.setEditorKit(new DefaultSyntaxKit(RuleLexer.read(reader).newLexer()))`. The definition
  is immutable and shareable; make one lexer per editor.
- **In Java:** `RuleLexer.builder("CODE")` builds the same definitions without a file (see LEXER.md).

To see changes live, run the `SyntaxTester` demo and press **Grammar**: it opens the grammar of the current language
(or a template), re-highlights the main editor as you type, and shows syntax errors under the text; click a line number
to jump to it. **Open...** and **Save...** load and store `.syntax` files.

A larger example, [java-like.syntax](../src/main/resources/jsyntaxpane/java-like.syntax), shows Javadoc tags, text blocks
and best-effort definition hints. It is an example, not a Java parser; select **Java (RuleLexer)** in the tester to compare
it with the bundled lexer.

## See also

[OUTLINE.md](OUTLINE.md) (the `outline` block) · [FOLDING.md](FOLDING.md) (the `fold` block) ·
[CONFIG-FOLDER.md](CONFIG-FOLDER.md) · [LEXER.md](LEXER.md)
