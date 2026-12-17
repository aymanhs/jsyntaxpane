# JSyntaxPane

JSyntaxPane is a small Java Swing library for adding syntax highlighting to
`JEditorPane`. Its goal is to make it easy for applications to display and
edit nicely formatted code, without embedding a full-fledged editor.

The original focus was simplicity, a small footprint, and efficiency. Those
remain the goals for any future work on the project.

## Status

This repository carries the original 0.9.6 line plus the 2015-2017 fixes from
Jacob Nordfalk's fork (https://github.com/nordfalk/jsyntaxpane, version 1.1.5):
Sciss's improvements and Java 9 support. Large-document support is still under
consideration. The project has not been actively maintained for many years and
is being revived.

This development version requires Java 21 or later. Remaining modernization
work is tracked in the issues.

## Building and trying the tester

With Maven and JDK 21 installed, choose **Tasks: Run Task** in VS Code and
select **Test** or **Build JAR**. The build also runs the tests.

From a terminal, run `./test` or `./build` instead. The JAR is written to
`target/jsyntaxpane-2.0.0-SNAPSHOT.jar` (the version follows the project version).

The regression tests cover tokenization, editing, search, undo/redo, and
rendering. Tests that initialize an editor kit or require a display are skipped
in headless environments.

For a repeatable large-document baseline, run `./benchmark` or choose
**Benchmark large documents** in VS Code. It requires a graphical display and
opens temporary editor windows. It compares plain Swing with Java highlighting
at 1,000, 10,000, 30,000, 50,000, and 100,000 generated lines, reporting character and
token counts plus median/max load and single-character edit times, and a separate
lexer-only measurement. The plain control uses Swing's non-wrapping `PlainView`,
without syntax highlighting, gutter, or the JSyntaxPane undo manager. Load and
edit times include the Swing event-dispatch round trip and an immediate visible
repaint, not disk I/O, scrolling time, queued work after the operation, or final
display presentation. At 10,000, 50,000, and 100,000 lines it also measures
Java with the occurrence-highlighting `TokenMarker` component disabled. Seven
edits are measured at each of the beginning, middle, and end; three loads are
measured per size.
The benchmark uses a 384 MiB heap and repetitive, short Java-like lines, so
results vary with hardware, memory pressure, document contents, and other running
applications. It is not a pass/fail performance test.

For 10,000, 50,000, and 100,000 lines the same benchmark also runs a
test-only `viewport-poc` against `no-token-mark`. Both disable occurrence
highlighting. The prototype initially scans 100 lines, then rescans from the
beginning through the viewport plus one screen on each edit. The benchmark
manually prepares the token cache at each sampled position; the reported
viewport-preparation times measure those additional rescans, not scrolling
itself. This is not a usable editor implementation: off-screen token queries,
automatic scroll handling, other lexers, and compatibility are not implemented.

The additional `incremental-poc` mode starts at the preceding line and reuses
earlier tokens after edits in a restricted subset of Java. It checks the entire
document for unsupported constructs on every parse and falls back to scanning
from the beginning if either the old or new text contains block-comment openers,
quotes, backslashes, or carriage returns. Viewport expansion still scans from
the beginning. This conservative experiment measures its safety check and token
copying as well as lexing; it is not a general incremental lexer.

For isolated JFlex measurements, run `./benchmark-lexer` or choose
**Benchmark JFlex**. This headless benchmark compares a full scan with scanning
to a 100-line window, including a multiline comment across the window boundary.
It also simulates restarting at known-safe line starts. It keeps the rest of the
input available to the lexer and validates the resulting tokens against a full
scan; it does not measure finding safe restart points, maintaining a token cache,
or updating the editor. Like the GUI benchmark, it uses synthetic text and a
384 MiB heap.

To check that a lexer, `.flex` or JFlex change leaves token output unchanged, run
`./lexer-golden record FILE` before the change and `./lexer-golden check FILE` after.
It lexes every git-tracked text file (as committed in HEAD) with every lexer, so keep
HEAD fixed between the two. The regular test run also feeds hostile input (CRLF,
unterminated constructs, Unicode) to every lexer.

The initial Java 21 measurements are saved in
[`benchmarks/jdk21-baseline.txt`](benchmarks/jdk21-baseline.txt).

## Writing your own lexer

Any `jsyntaxpane.Lexer` works: `parse(Segment, int, List<Token>)` adds the
tokens of the whole text, and the document runs it again after each edit. That is
fine for documents up to a few thousand lines. For larger ones, extend
`jsyntaxpane.LineLexer` instead: lex one line at a time and return a small state
object (a `Boolean`, an enum, a record) for whatever must carry over to the next
line, for example "inside a block comment". The document then re-lexes only the
lines an edit can affect. A JFlex lexer can do the same by extending
`IncrementalJFlexLexer` instead of `DefaultJFlexLexer`; its class comment lists
the conditions, and `IncrementalLexingTest` is where to check them.

To try the tester, run `java -jar target/jsyntaxpane-2.0.0-SNAPSHOT.jar` on a graphical
desktop. Keep `target/lib/` beside the JAR: it contains FlatLaf, used only by
the tester. Applications embedding JSyntaxPane keep their own look and feel.

In the tester, the marker lane is the narrow strip to the left of the line
numbers. Left-click there to toggle a blue circle, or right-click to toggle an
orange square. Clicking the other style replaces the marker. Clicking a line
number still opens Go to Line. Use the bookmark toolbar buttons to move to the
previous or next marker (wrapping at either end), or clear all markers. Markers
survive language and dark-mode changes, but loading another file clears them.

## Localization

The interface follows the Java default locale at startup. English, German,
Czech (`cs`), French (`fr`), Spanish (`es`), Portuguese (`pt`, Brazilian
wording), and Russian (`ru`) resources are included. Missing translations
fall back to English. Set the locale before initializing the editor kits;
existing editors and dialogs do not update when the locale changes.

To try a language in the tester, for example:

```sh
java -Duser.language=fr -jar target/jsyntaxpane-2.0.0-SNAPSHOT.jar
```

Translations use `src/main/resources/jsyntaxpane/Bundle_<language>.properties`
for dialogs and `config_<language>.properties` beside the editor kit's
configuration for menus and tooltips. Bundle files use Unicode escapes;
configuration files use UTF-8.

## Using JSyntaxPane

JSyntaxPane provides Swing editor kits for several formats, including Java,
JavaScript, TypeScript, JSON, Python, Go, Rust, Kotlin, Markdown, YAML, TOML, C, C++,
XML, SQL, Ruby, Scala, Bash, and others. The full list of content types in this version is in
[`kitsfortypes.properties`](src/main/resources/META-INF/services/jsyntaxpane/kitsfortypes.properties).
Java highlighting recognizes text blocks, modern numeric literals, and some
contextual keywords; it is not a full Java parser.
The other highlighters likewise cover common syntax, not every language construct.
When occurrence highlighting is enabled, it marks matching tokens in the
visible editor area and updates as that area changes. Editing still reparses the
entire document; viewport highlighting does not provide incremental lexing.
The current line is subtly shaded according to the editor background;
applications can disable the `CurrentLineMarker` component if desired.
JavaScript and TypeScript template literals are highlighted as single strings;
Python and Scala interpolated strings use simpler lexical rules and complex
expressions may not be recognized. JavaScript regex literals are not separately
highlighted. SQL highlighting is not specific to a particular dialect, and Bash
here-documents are not specially handled.
Markdown fenced blocks are highlighted as text rather than lexed as their
embedded language; YAML block scalars use an indentation heuristic. TypeScript
regex-versus-division and contextual keywords use lexical heuristics, and JSX/TSX
is not supported. JSON highlighting does not validate JSON. The `text/json` kit
no longer uses the JavaScript kit or exposes its script-execution action.

Planned language support: Dockerfile and TOML.

In 2.0, `Token` is a record: replace field access such as `token.start` with
`token.start()` (and similarly for `type`, `length`, `pairValue`, and `kind`).
`Token` is final and can no longer be subclassed. Equality and ordering still
ignore `pairValue`.

Once the library is on your application's classpath, a basic editor can be
configured like this:

```java
import javax.swing.JEditorPane;
import jsyntaxpane.DefaultSyntaxKit;

DefaultSyntaxKit.initKit();
JEditorPane editor = new JEditorPane();
editor.setContentType("text/java");
editor.setText("public class Hello {}");
```

Use the editor in a Swing application as you would any other `JEditorPane`.
The source also includes a `SyntaxTester` demo.
If you use `CaretMonitor` for a status label, call its `close()` method on the
Swing event-dispatch thread when the monitor is no longer needed.

On the Java module path, applications can declare
`requires io.github.aymanhs.jsyntaxpane;`. The module exports all existing
packages and remains open for reflective compatibility with the earlier
automatic module. FlatLaf is optional for embedding; the standalone tester
needs it. Named-module extensions loaded from configuration should export their
packages to `io.github.aymanhs.jsyntaxpane`.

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

## Feedback

If you use JSyntaxPane or would find a maintained version useful, please
[open an issue](https://github.com/aymanhs/jsyntaxpane/issues) and tell us
about your application, the features you need, and the Java versions you
support. Feedback will help determine whether to revive the library and
bring useful work from the various branches together while keeping it small
and easy to embed.

## License

JSyntaxPane is licensed under the
[Apache License, Version 2.0](https://www.apache.org/licenses/LICENSE-2.0).
