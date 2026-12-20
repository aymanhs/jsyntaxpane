# JSyntaxPane

A small Java Swing library that adds syntax highlighting and basic code-editing
features to a plain `JEditorPane`. No framework, no required dependencies: one
JAR, two lines of code.

```java
DefaultSyntaxKit.initKit();
editor.setContentType("text/java");
```

That's the whole integration. Everything below is optional.

## Quick start

Requires Java 21 or later.

Download the JAR from the
[Releases page](https://github.com/aymanhs/jsyntaxpane/releases) and add it to
your classpath or module path. It has no required dependencies. The release also
has `jsyntaxpane-demo.zip`: the JAR plus FlatLaf, to run the `SyntaxTester` demo
with `java -jar` and the included JAR.

Maven Central publishing is pending namespace verification. Until then, use
the release JAR, or install it into your local repository from a checkout with
`mvn install` and depend on:

```xml
<dependency>
  <groupId>io.github.aymanhs</groupId>
  <artifactId>jsyntaxpane</artifactId>
  <version>3.1.1</version>
</dependency>
```

```java
import javax.swing.*;
import jsyntaxpane.DefaultSyntaxKit;

DefaultSyntaxKit.initKit();                  // once, before creating editors
JEditorPane editor = new JEditorPane();
JScrollPane scroll = new JScrollPane(editor); // line numbers appear in the scroll pane
editor.setContentType("text/java");
editor.setText("public class Hello {}");
```

Use the editor like any other `JEditorPane`. To try everything interactively,
build the project and run the demo (`SyntaxTester`); see
[docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

### Completion and workspace

Completion is pluggable: write a `jsyntaxpane.CompletionProvider` (text in,
candidates out) and register it for a content type, and every editor of that
type offers it on Ctrl+Space (and after `.` in Java). Keywords, snippets
(with tab-stops) and Java member completion for the bundled languages are
registered by `initKit()`; replace or extend them with `CompletionProviders`.

Snippets and abbreviations (`psvm`, `fori`, ...) use `#{p:default}` tab-stops and expand with Tab, F8 or the
popup. Add or edit them in each language's `.syntax` file. Everything is documented, with copy-paste examples,
in the **[guide](docs/GUIDE.md)**.

For a folder-and-tabs editor, use the ready-made component:

```java
frame.add(new jsyntaxpane.workspace.Workspace(Path.of("/my/project")));
```

A file tree on the left, a tab per open file on the right (close button, `*`
on changed files, Ctrl+S to save), a clickable status bar per tab, Quick Open (Ctrl+P), Find in Files
(Ctrl+Shift+F), reload of files changed on disk. Try it with
`java -cp jsyntaxpane.jar jsyntaxpane.workspace.WorkspaceDemo [folder]`.
Its Help menu lists workspace shortcuts; **Keys** lists the selected editor's shortcuts.
The toolbar toggles the outline, breadcrumbs, and minimap for the selected tab; outline and breadcrumbs
are available when the language supports an outline. Tooltips show the corresponding keyboard shortcuts.
Theme and language changes keep the selection and undo/redo history. The wrap, rainbow, and indentation
toolbar buttons apply to all open files and set defaults for new ones; per-file shortcut and status-bar
changes are reflected when that tab is selected. Switching to an incompatible editor kit is refused rather
than discarding the history.

## What you get

**Languages** (content type `text/<name>`): Java, Groovy, Scala, Kotlin, C, C++,
Go, Rust, JavaScript (`text/javascript`, `text/js`), TypeScript, JSON, Python, Ruby, Lua, Bash, DOS
batch, SQL, XML, XHTML, XPath, YAML, TOML, Markdown, Properties, Clojure, .syntax grammars,
TAL and plain text. Each grammar names its content types on a `type` line in its own
[`.syntax` file](src/main/resources/jsyntaxpane); the grammars are indexed in
[`grammars`](src/main/resources/META-INF/services/jsyntaxpane/grammars).
The highlighters cover common syntax, not every construct of every language; none
of them is a parser.

**Editing**
- Line numbers, current-line shading, matching-pair highlighting, and
  highlighting of other occurrences of the token under the caret.
- Quick Find, Find and Replace (plain or regular expression), Go to Line.
- Auto-indent, block indent/unindent (spaces by default, tabs optional),
  comment toggling, duplicate and delete lines, jump to matching bracket,
  word completion and abbreviations, smart Home, undo/redo.
- **Zoom**: Ctrl + mouse wheel, Ctrl `+` / `-`, Ctrl `0` to reset.
- **Multiple carets and block selection**: Alt+click adds a caret, Alt+drag
  selects a rectangle. Typing, Backspace, Delete, copy and cut apply to all
  carets; anything else returns to a single caret.
- Gutter markers (bookmarks, breakpoints) beside the line numbers.

**Looks**: light and dark palettes, chosen from the editor's background, so it
follows your look and feel (FlatLaf works well). Text is always anti-aliased.

**Fast on large files**: after an edit only the affected part of the document
is lexed again, for every bundled lexer. See [Writing your own lexer](#writing-your-own-lexer).

**Localized** in English, German, Czech, French, Spanish, Portuguese and Russian.

## Keys

| Action | Key |
| --- | --- |
| Quick find / Find and replace / Find next | Ctrl+F / Ctrl+H / F3 |
| Go to line | Ctrl+G |
| Indent / unindent | Tab / Shift+Tab |
| Toggle comment | Ctrl+/ |
| Delete line / duplicate line up, down | Ctrl+E / Ctrl+Shift+Up, Down |
| Jump to matching bracket | Ctrl+[ |
| Complete / complete word / show abbreviations | Ctrl+Space / Ctrl+K / F8 |
| Move lines up, down / join lines | Alt+Up, Alt+Down / Ctrl+J |
| Add missing `;` (C-like languages) | Ctrl+; |
| Show all key bindings | F1 |
| Toggle line numbers | Ctrl+F2 |
| Undo / redo | Ctrl+Z / Ctrl+Y |
| Zoom in / out / reset | Ctrl+= / Ctrl+- / Ctrl+0, or Ctrl+wheel |
| Add caret / block select | Alt+click / Alt+drag (Esc returns to one caret) |

Sort lines, trim trailing whitespace, tabs/spaces conversion and final newline are in the right-click menu
("Lines and Whitespace"). More in the [guide](docs/GUIDE.md#actions-and-keys).

(On macOS the menu shortcut key replaces Ctrl.)

## Configuration

Per-language settings (comment syntax, auto-close pairs, actions, popup menu, completions, translations)
are declared in the header of the language's `.syntax` file, see
[docs/SYNTAX-HEADER.md](docs/SYNTAX-HEADER.md). Everything else, and the defaults, is in
`META-INF/services/jsyntaxpane/defaultsyntaxkit/config.properties`. Change settings in code before the
editors are created:

```java
DefaultSyntaxKit.initKit();
Configuration all = DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class); // every kit
all.put("Zoom.Enabled", "false");
all.put("DefaultFont", "Consolas-PLAIN-14");
DefaultSyntaxKit.getConfig("java").put("RightMarginColumn", "100");
```

| Key | Default | |
| --- | --- | --- |
| `DefaultFont` | first of Cascadia Mono, Consolas, JetBrains Mono, DejaVu Sans Mono, Menlo, else `Monospaced` | editor font |
| `Zoom.Enabled`, `Zoom.MinSize`, `Zoom.MaxSize` | `true`, 6, 72 | zoom |
| `MultiCaret.Enabled` | `true` | multiple carets and block selection |
| `RightMarginColumn`, `RightMarginColor` | off | vertical guide line at a column |
| `WordWrap` | `false` | wrap long lines at word boundaries; `DefaultSyntaxKit.setWordWrap(pane, bool)` toggles at runtime (Java kit: Alt+Z) |
| `RainbowBrackets`, `RainbowBrackets.Colors`, `RainbowBrackets.DarkColors` | `true` | color brackets by nesting depth (comma separated colors, cycled) |
| `Components` | current line, pairs, line numbers | comma separated component classes; remove one to disable it |
| `Action.<name>` | | key bindings, see the config file |
| `Style.*`, `DarkStyle.*` | | token colors and font styles |

### Colors and themes

Token colors come from the `Style.*` keys (light editors) and `DarkStyle.*` keys
(dark editors); the palette is chosen from the editor's background. Each value
is `color, style` where style is 0 plain, 1 bold, 2 italic, 3 bold italic, for
every [`TokenType`](src/main/java/jsyntaxpane/TokenType.java). A theme is just
a properties file with those keys. Two examples are in
[`docs/themes`](docs/themes): `monokai.properties` (dark) and
`solarized-light.properties` (light).

```java
Properties theme = new Properties();
try (Reader in = Files.newBufferedReader(Path.of("monokai.properties"))) {
    theme.load(in);
}
DefaultSyntaxKit.initKit();
DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class).putAll(theme); // before creating editors
editor.setBackground(new Color(0x272822));   // the editor colors are yours to set
editor.setForeground(new Color(0xf8f8f2));
```

`CaretColor`, `SelectionColor` and their `Dark` versions (`DarkCaretColor`,
`DarkSelectionColor`) can go in the same file. A kit that defines its own
`Style.*` keys wins over the default ones. There is no theme registry on
purpose: keep a file per theme and load the one you want.

### Gutter markers

Put the editor in a `JScrollPane` before installing its syntax kit. An
application can then opt in to a marker lane beside the line numbers:

```java
GutterMarkers markers = GutterMarkers.get(editor);
markers.setMarker(1, new GutterMarkers.Marker(GutterMarkers.Shape.CIRCLE, Color.RED));
markers.addClickListener((line, event) -> {
    // Handle a click on the marker lane.
});
```

Import `jsyntaxpane.components.GutterMarkers` and `java.awt.Color`. Lines are
one-based; `SQUARE` is also available. The app can replace or remove a marker
with `setMarker`, `removeMarker`, or `clear`, inspect `getMarkers`, and listen
for changes with `addChangeListener`. Clicks on line numbers still open Go to
Line.

Markers follow edits. Deleting a marked line removes its marker; merging two
marked lines keeps the first marker. Replacing the document clears markers.
Removing a marker is not undone when a text edit is undone. If an app adjusts
markers in response to a document event, use `SwingUtilities.invokeLater` so
automatic tracking finishes first.

Quick Find displays the current and total match counts. Find and Replace shares
the case, regular-expression, and wrap settings with Quick Find. Applications
can also open Quick Find with preset options using
`DocumentSearchData.showQuickFindDialog(editor, ignoreCase, regularExpression)`.

### Indentation

Indentation uses spaces by default. To use tab characters instead, set the
preference on the document:

```java
editor.getDocument().putProperty(SyntaxDocument.USE_TABS_PROPERTY, Boolean.TRUE);
```

Import `jsyntaxpane.SyntaxDocument`. The existing
`PlainDocument.tabSizeAttribute` still controls tab width (four by default;
supported values are 1 through 16).
The preference applies to Tab, block indentation, and automatic indentation;
it belongs to the document, so set it again if the document is replaced. The
tester also has a **Use tabs** toggle.

## Writing your own lexer

Any `jsyntaxpane.Lexer` works: `parse(Segment, int, List<Token>)` adds the
tokens of the whole text, and the document runs it again after each edit. That is
fine for documents up to a few thousand lines. For larger ones, extend
`jsyntaxpane.LineLexer` instead: lex one line at a time and return a small state
object (a `Boolean`, an enum, a record) for whatever must carry over to the next
line, for example "inside a block comment". The document then re-lexes only the
lines an edit can affect (`IncrementalLexingTest` is where to check the conditions).
Most languages need no Java at all, see *Rule-based lexers* below. To make a kit a content type,
call `DefaultSyntaxKit.registerContentType(type, className)`.

There is no class per language. A grammar names its content types with a `type text/java` line in its
header. `new DefaultSyntaxKit("python")`
is a kit for the bundled `python.syntax`. To add a content type:
`DefaultSyntaxKit.registerSyntax("text/mine", "mine", RuleLexer.read(reader))`, then
`editor.setContentType("text/mine")`. (`JEditorPane` creates kits from a class name and tells them
nothing else, so each type gets its own copy of the tiny `GrammarKit` class from its own class loader,
which carries the grammar.) Per-language settings are in the grammar's header
([docs/SYNTAX-HEADER.md](docs/SYNTAX-HEADER.md)); `extends java` there makes another language's settings the
parent (C++ extends C).
hints. Existing constructors set both to zero. A lexer can combine the
`Token.SYMBOL_DEFINITION`, `SYMBOL_REFERENCE`, `SYMBOL_FUNCTION`, and
`SYMBOL_CLASS` flags (bits 4-7 are free for your own use).
These are hints, not resolved symbols. For example:

```java
Token name = new Token(TokenType.IDENTIFIER, start, length, (byte) 0,
        (short) 1, (byte) (Token.SYMBOL_DEFINITION | Token.SYMBOL_FUNCTION));
```

Nonzero kinds distinguish subtypes within a `TokenType`; their meaning belongs
to the language. Set `Style.IDENTIFIER.1` and optionally
`DarkStyle.IDENTIFIER.1` in the kit's configuration to style kind 1. Kinds
without a specific style use their base token type's style. Kind zero always
uses the base style. Dark styles overlay light styles, including kind styles.
Equality and ordering include kind but ignore the pair value and symbol hints.
Definition navigation is not provided yet.

**Outline.** A grammar header can declare how declarations are found and nest (an `outline braces:` block with
lines like `class keyword class`); `SyntaxDocument.getOutline()` then returns a tree of classes, methods,
fields, headings and so on, built from the tokens without a parser. It is optional per language (`supported()`
is false without it); Java, Go, Python, Markdown, JavaScript, TypeScript, Kotlin, Scala, Rust, C, C++, Groovy, Ruby, Lua, Bash, SQL, YAML, TOML and Properties have it. Ctrl+F12 opens the outline as a filterable popup, and `jsyntaxpane.components.OutlinePanel` is a dockable tree for your own layout. F12 (or Ctrl+click) jumps to the definition of the name under the caret, Shift+F12 lists its usages, Alt+Left goes back, Ctrl+Alt+M toggles a minimap, and Ctrl+Shift+- folds the block at the caret (click the triangles in the gutter; imports start folded; not with word wrap). See [docs/OUTLINE.md](docs/OUTLINE.md).

### Adding a language

No Java class is needed, just a grammar. Save this as `example.syntax` and adapt it:

```text
language "Example"
initial CODE

# Rules are tried in order at the current position; the first match wins.
state CODE:
  /[ \t]+/ -> skip
  "#" -> COMMENT, push LINE_COMMENT
  "\"" -> STRING, push STRING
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

Register it and use it as a content type:

```java
DefaultSyntaxKit.initKit();
try (Reader reader = Files.newBufferedReader(Path.of("example.syntax"), StandardCharsets.UTF_8)) {
    DefaultSyntaxKit.registerSyntax("text/example", "example", RuleLexer.read(reader));
}
editor.setContentType("text/example");
```

To ship it in your own JAR instead, put the file at `jsyntaxpane/<name>.syntax` with a `type text/example`
line in its header, and call `DefaultSyntaxKit.registerSyntax("text/example", "example")` once at startup: it
reads `jsyntaxpane/example.syntax` from the class path and registers every `type` the header names. (The
`grammars` index is only for the grammars bundled with this library.) Add `files ex example.conf` to the
header to associate extensions or whole file names with the registered type in Workspace.

To see changes live, run the `SyntaxTester` demo and press **Grammar**: it opens the grammar of the
current language (or a template) in an editor, re-highlights the main editor as you type, and shows
syntax errors under the text; click a line number to jump to it. **Open...** and **Save...** load and store `.syntax` files.

### Rule-based lexers

For custom languages, `jsyntaxpane.lexers.RuleLexer` can read an ordered
definition without a code-generation step:

```text
language "Example"
kind "doc.tag" = 1
initial CODE

# Rules are tried in order.
state CODE:
  word "function" -> KEYWORD, push FUNCTION_NAME
  word "if" -> KEYWORD
  "/*" -> COMMENT, push DOC_COMMENT
  "\"" -> STRING, push STRING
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
  "${" -> STRING2, push CODE balanced
  otherwise -> STRING
```

Load a UTF-8 resource or file with a `Reader`:

```java
try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
    RuleLexer.Definition language = RuleLexer.read(reader);
    editor.setEditorKit(new DefaultSyntaxKit(language.newLexer()));
}
```

Import `RuleLexer`, `DefaultSyntaxKit`, `Reader`, `Files`, and `StandardCharsets`.
A definition is immutable and shareable; create a lexer for each editor. The first
state is initial if `initial` is omitted. `#` starts a line comment outside
quoted literals and regexes.
Quoted literals use `\\`, `\"`, `\n`, `\r`, and `\t` escapes. Regexes use Java
`Pattern` syntax between `/` delimiters; escape a delimiter as `\/`.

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

`push` and `pop` manage states; `otherwise -> pop, retry` returns without
consuming the current character. Popping the initial state is an error.
A balanced push counts braces using rules
explicitly marked `balanceOpen` and `balanceClose`: the close at depth zero
pops the balanced state. Strings and comments pushed inside it keep their own
state, so their braces don't alter its depth. Mark paired delimiters separately
with `pair` for the editor's matching-bracket actions.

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

**Remembering text in a state.** `push NAME(1, 2)` stores regex groups of the rule as the
state's arguments, and rules of that state use them as `${1}`, `${2}` in literals and regexes
(a regex argument is quoted). The arguments are part of the saved lexer state, so incremental
edits and multi-line constructs work.

```text
state CODE:
  /r(#*)"/ -> STRING, push RAW(1)          # Rust raw string: r##"..."##
state RAW:
  "\"${1}" -> STRING, pop                  # closes only with the same number of #
  otherwise -> STRING
```

`push NAME(^1)` hands on the current state's own argument instead of a group, and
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
under the alias. Refer to them as `js.STATE`, or just `js` for its initial state, in `push` and
`include`. Each grammar keeps its own kinds and states, so a host can push into an embedded
language and leave it with its own closing rule:

```text
import "javascript" as js
state HTML:
  "<script>" -> KEYWORD2, push SCRIPT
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
The same engine can be defined in Java, for example:

```java
RuleLexer.Builder language = RuleLexer.builder("CODE");
RuleLexer.StateBuilder code = language.state("CODE");
code.word("if", TokenType.KEYWORD);
code.regex("[A-Za-z_]\\w*", TokenType.IDENTIFIER);
code.otherwise(TokenType.DEFAULT);
editor.setEditorKit(new DefaultSyntaxKit(language.build().newLexer()));
```

A larger [Java-like definition](src/main/resources/jsyntaxpane/java-like.syntax)
demonstrates Javadoc tags, text blocks, and best-effort class and method
definition hints. It is an example, not a complete Java parser or a replacement
for the bundled Java lexer; method hints recognize only certain same-line
declarations. Select **Java (RuleLexer)** in the tester to try it against the
same text as the bundled `text/java` lexer.

## Localization

The interface follows the Java default locale at startup. English, German,
Czech (`cs`), French (`fr`), Spanish (`es`), Portuguese (`pt`, Brazilian
wording), and Russian (`ru`) resources are included. Missing translations
fall back to English. Set the locale before initializing the editor kits;
existing editors and dialogs do not update when the locale changes.

To try a language in the tester, for example:

```sh
java -Duser.language=fr -jar target/jsyntaxpane-3.1.1.jar
```

Translations use `src/main/resources/jsyntaxpane/Bundle_<language>.properties`
for dialogs and `config_<language>.properties` beside the editor kit's
configuration for menus and tooltips. Bundle files use Unicode escapes;
configuration files use UTF-8.

## Upgrading from 1.x

- Java 21 or later is required.
- `Token` is a record: replace field access such as `token.start` with
  `token.start()` (likewise `type`, `length`, `pairValue`, `kind`). It is final.
  Equality and ordering still ignore `pairValue`.
- The `text/json` kit no longer extends the JavaScript kit or exposes its
  script-execution action; the sample script action was removed.
- JFlex is gone: every bundled language is a `.syntax` grammar (see *Rule-based lexers*). The
  generated `XxxLexer` classes, `DefaultJFlexLexer`, `IncrementalJFlexLexer` and
  `LineStartJFlexLexer` no longer exist; use `RuleLexer.bundled("java").newLexer()` for the
  lexer of a bundled language, or a `.syntax` file of your own. A custom JFlex lexer keeps
  working if you copy the three base classes from the 2.2.0 sources into your project.
- The per-language kit classes (`JavaSyntaxKit`, `PythonSyntaxKit`, ...) are gone. Keep using
  content types (`editor.setContentType("text/java")`), or `new DefaultSyntaxKit("java")`.
  Configuration is per grammar: `DefaultSyntaxKit.getConfig("java")` replaces
  `getConfig(JavaSyntaxKit.class)`. `text/js` now reports itself as `text/js`.
- Highlighting of several languages changed to follow the language more closely: interpolated
  strings show their expressions as code (Groovy, Scala, Kotlin, Python f-strings, Ruby), Ruby
  constants are types, XML tags and attributes may span lines. A string or comment is one token
  per line, not one token across lines.
- On the module path use `requires io.github.aymanhs.jsyntaxpane;`. FlatLaf is
  optional; only the demo needs it. If you use `CaretMonitor` for a status label,
  call its `close()` method on the event-dispatch thread when done.

See [CHANGELOG.txt](CHANGELOG.txt) for everything else.

## History and related work

JSyntaxPane started as a hobby project on
[Google Code](https://code.google.com/archive/p/jsyntaxpane/) and was moved to
GitHub after Google Code shut down. Other commitments left little time to
maintain it, but the project has continued in other hands.

Some related work includes:

- [nordfalk/jsyntaxpane](https://github.com/nordfalk/jsyntaxpane), based on
  the later 0.9.6 branch and incorporating work by Hanns Holger Rutz.
- [dlavor/jsyntaxpane](https://github.com/dlavor/jsyntaxpane), a later fork
  with build and Java compatibility updates.
- [JSyntaxPaneTTx](https://github.com/yoda-vid/jsyntaxpanettx), a fork used by
  the Text Trix editor.
- [JPEXS Free Flash Decompiler](https://github.com/jindrapetrik/jpexs-decompiler),
  which maintains an adapted copy for its application.

## Contributing and feedback

Bug reports and ideas are welcome: [open an issue](https://github.com/aymanhs/jsyntaxpane/issues).
Build, test and benchmark instructions are in [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).
The goal stays the same as ever: small, simple to embed, efficient.

## License

JSyntaxPane is licensed under the
[Apache License, Version 2.0](https://www.apache.org/licenses/LICENSE-2.0).
