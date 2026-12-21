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

Requires Java 21 or later. Download the JAR from the
[Releases page](https://github.com/aymanhs/jsyntaxpane/releases) and add it to your classpath or module path
(module name `io.github.aymanhs.jsyntaxpane`). The release also has `jsyntaxpane-demo.zip`: the JAR plus FlatLaf,
to run the `SyntaxTester` demo with `java -jar`.

Maven Central publishing is pending namespace verification. Until then, use the release JAR, or run
`mvn install` from a checkout and depend on:

```xml
<dependency>
  <groupId>io.github.aymanhs</groupId>
  <artifactId>jsyntaxpane</artifactId>
  <version>3.4.0</version>
</dependency>
```

```java
DefaultSyntaxKit.initKit();                   // once, before creating editors
JEditorPane editor = new JEditorPane();
JScrollPane scroll = new JScrollPane(editor); // line numbers appear in the scroll pane
editor.setContentType("text/java");
editor.setText("public class Hello {}");
```

Use the editor like any other `JEditorPane`. For a folder-and-tabs editor:

```java
frame.add(new jsyntaxpane.workspace.Workspace(Path.of("/my/project")));
```

## Make it yours

Point `initKit` at a folder for your own settings, themes and languages; nothing else to code:

```java
List<Problem> problems = DefaultSyntaxKit.initKit(Path.of("/home/me/.myapp/syntax"));  // never throws; you show the problems
```

```
config.properties         settings (fonts, margins, keys, Theme = monokai)
themes/<name>.properties  token colours
grammars/<name>.syntax    a new language, or a replacement for a bundled one
```

The folder and a commented settings template are created if missing; existing files are never overwritten.
Your settings override the defaults. The demos share `~/.jsyntaxpane`. See [docs/CONFIG-FOLDER.md](docs/CONFIG-FOLDER.md).

## What you get

**Languages** (content type `text/<name>`): Java, Groovy, Scala, Kotlin, C, C++, Go, Rust, JavaScript, TypeScript,
JSON, Python, Ruby, Lua, Bash, DOS batch, SQL, XML, XHTML, XPath, YAML, TOML, Markdown, Properties, Clojure,
`.syntax` grammars, TAL and plain text. Each is a [`.syntax` file](src/main/resources/jsyntaxpane); the
highlighters cover common syntax, not every construct, and none of them is a parser.

**Editing**
- Line numbers, current-line shading, matching-pair and rainbow brackets, highlighting of other occurrences of the
  token under the caret.
- Quick Find, Find and Replace (plain or regex), Go to Line.
- Auto-indent, block indent/unindent, comment toggling, duplicate/delete/move/join/sort lines, jump to matching
  bracket, word completion, abbreviations and snippets with tab-stops, smart Home, undo/redo.
- Pluggable completion (Ctrl+Space): keywords, snippets and Java member completion are bundled.
- **Outline, breadcrumbs, go to definition, find usages, folding and a minimap** for the languages with an
  [outline](docs/OUTLINE.md) or [fold](docs/FOLDING.md) block.
- **Zoom** (Ctrl+wheel), **multiple carets and block selection** (Alt+click, Alt+drag), gutter markers.
- **Workspace**: file tree, tabs, Quick Open (Ctrl+P), Find in Files (Ctrl+Shift+F), reload on external change, and a
  [symbol index](docs/WORKSPACE-INDEX.md): go to definition, find usages and go to symbol (Ctrl+T) across files.

**Looks**: light and dark palettes chosen from the editor's background, so it follows your look and feel (FlatLaf
works well). Bundled themes: `monokai`, `solarized-light`.

**Fast on large files**: after an edit only the affected part of the document is lexed again ([how](docs/LEXER.md#incremental-lexing)).

**Localized** in English, German, Czech, French, Spanish, Portuguese and Russian.

## Keys

| Action | Key |
| --- | --- |
| Quick find / Find and replace / Find next | Ctrl+F / Ctrl+H / F3 |
| Go to line | Ctrl+G |
| Indent / unindent | Tab / Shift+Tab |
| Toggle comment | Ctrl+/ |
| Complete / complete word / abbreviations | Ctrl+Space / Ctrl+K / F8 |
| Outline / go to definition / back | Ctrl+F12 / F12 / Alt+Left |
| Go to symbol in the workspace | Ctrl+T |
| Fold block / minimap | Ctrl+Shift+- / Ctrl+Alt+M |
| Show all key bindings | F1 |

(On macOS the menu shortcut key replaces Ctrl.) The full list is in the [guide](docs/GUIDE.md#actions-and-keys).

## Documentation

| | |
| --- | --- |
| [Guide](docs/GUIDE.md) | using the library: completion, snippets, workspace, actions, configuration keys, recipes |
| [Config folder](docs/CONFIG-FOLDER.md) | your own settings, themes and languages |
| [The .syntax format](docs/SYNTAX.md) | writing a grammar: header and lexer rules |
| [How the lexer works](docs/LEXER.md) | internals, incremental lexing, writing a lexer in Java |
| [Outline](docs/OUTLINE.md), [Folding](docs/FOLDING.md) | the `outline` and `fold` blocks |
| [Workspace index](docs/WORKSPACE-INDEX.md) | navigation across files: how it works, API, logging for big folders |
| [Upgrading](docs/UPGRADING.md) | from 1.x; see also [CHANGELOG.txt](CHANGELOG.txt) |
| [Development](docs/DEVELOPMENT.md) | build, test, benchmark, release |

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
