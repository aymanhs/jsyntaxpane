# Development notes

Building, testing, benchmarking and the demo application. For using the library, see the [README](../README.md).

## Building and testing

With Maven and JDK 21 installed, choose **Tasks: Run Task** in VS Code and
select **Test** or **Build JAR**. The build also runs the tests.

From a terminal, run `./test` or `./build` instead. The JAR is written to
`target/jsyntaxpane-2.0.0.jar` (the version follows the project version).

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
[`benchmarks/jdk21-baseline.txt`](../benchmarks/jdk21-baseline.txt).

## The tester

To try the tester, run `java -jar target/jsyntaxpane-2.0.0.jar` on a graphical
desktop. Keep `target/lib/` beside the JAR: it contains FlatLaf, used only by
the tester. Applications embedding JSyntaxPane keep their own look and feel.

In the tester, the marker lane is the narrow strip to the left of the line
numbers. Left-click there to toggle a blue circle, or right-click to toggle an
orange square. Clicking the other style replaces the marker. Clicking a line
number still opens Go to Line. Use the bookmark toolbar buttons to move to the
previous or next marker (wrapping at either end), or clear all markers. Markers
survive language and dark-mode changes, but loading another file clears them.
