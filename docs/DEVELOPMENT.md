# Development notes

Building, testing, benchmarking and the demo application. For using the library, see the [README](../README.md).

## Building and testing

With Maven and JDK 21 installed, choose **Tasks: Run Task** in VS Code and
select **Test** or **Build JAR**. The build also runs the tests.

From a terminal, run `./test` or `./build` instead. The JAR is written to
`target/jsyntaxpane-3.5.0.jar` (the version follows the project version).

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

For isolated lexer measurements, run `./benchmark-lexer` or choose
**Benchmark lexer**. This headless benchmark measures the bundled Java grammar:
full scans and incremental midpoint insertions and removals at 1,000, 10,000,
and 50,000 lines, with each incremental result checked against a full scan. It uses
synthetic text and a 384 MiB heap. Run `./benchmark-capture` to run it three times and
save the results, with machine details, to `benchmarks/` for committing.

For real Swing load and state-changing edit timings, run
`./benchmark '-Dtest=LargeDocumentBenchmark#measureRuleEditor'` on a graphical
display. Each load creates and fills a new document; edits insert and remove an unclosed
block-comment opener at the start, changing the state through the end. Timings
include an EDT round trip and immediate visible repaint, not disk I/O or final
presentation. It checks the edited token output against a full scan.

To check that a grammar change leaves token output unchanged where you expect it,
run `./lexer-golden record FILE` before the change and `./lexer-golden check FILE` after.
It lexes every git-tracked text file (as committed in HEAD) with every lexer, so keep
HEAD fixed between the two. The regular test run also feeds hostile input (CRLF,
unterminated constructs, Unicode) to every lexer, and `GrammarTest` states what each bundled
grammar should produce for small snippets.

The initial Java 21 measurements are saved in
[`benchmarks/jdk21-baseline.txt`](../benchmarks/jdk21-baseline.txt).

## Outstanding syntax and lexer work

These are known limitations to revisit, not a request to change the lexer during grammar-only work.

- `followed by` checks only the current line and does not skip comments. Declarations separated
  from their names by comments or line breaks can need explicit states instead.
- `pairs` cannot attach state transitions or different actions to its delimiters. Grammars such as
  Rust use explicit numeric pairs when a bracket must also enter or leave a state. Implicit and
  numeric pairs use distinct identities, so rules for the same pair must use the same form.
- The outline kinds do not include Rust unions. A `union` declaration can be highlighted, but
  cannot currently be represented as a union in the outline.
- JavaScript regex literals are not highlighted. TypeScript's regex heuristic can mistake TSX
  closing tags for regexes, for example `<div>Hello</div><span>more</span>`. The TS and TSX
  extensions currently share one grammar and content type.
- TypeScript contextual type highlighting does not yet cover arrow functions, class properties,
  or all function signatures (including those after a default parameter). Python's `match`/`case`
  detection is heuristic: an expression such as `match + {x: 1}` can be mistaken for a header.
- Rust edition is not known to the grammar: `gen` is highlighted as reserved even in editions
  where it is a valid identifier. The `union` highlighting rule also relies on same-line lookahead.
- Kotlin's `context` parameter highlighting requires a colon on the same line, and some existing
  soft modifier keywords are highlighted even when used as ordinary identifiers.

## The tester

To try the tester, run `java -jar target/jsyntaxpane-3.5.0.jar` on a graphical
desktop. Keep `target/lib/` beside the JAR: it contains FlatLaf, used only by
the tester. Applications embedding JSyntaxPane keep their own look and feel.
Press **Grammar** to edit the grammar of the current language, or a template
for a new one, and see the editor re-highlight as you type.
The grammar editor supports Open, Save and Save As for user grammars; bundled grammars open as
copies. It shows line numbers and follows the tester's editor colors. It reports the first validation
or sample-lexing error, with a clickable line when available.
The last valid grammar remains in the preview when a draft is invalid. The language selector is
disabled until the editor closes, restoring the original grammar.

Toggle the **Inspector** icon to show a resizable panel in the tester. Tokens lists the document's emitted
tokens; Trace shows matched rules, skips, retries,
and end-of-line transitions. Its Before and After columns show the active states only when they
change. Select a row to navigate to the sample and, for rules
in the edited grammar, bring its source line into view when the draft matches the preview. The
traced line is tinted and marked in the gutter until the grammar is edited or another source rule is selected.
Hover over a trace cell to see its full displayed value. Imported rules show their alias but do not navigate.
The Tokens table follows the caret; un-tokenized text and the end of the document have no selected
token. The inspector follows the editor's light or dark colors. Trace selection scrolls the sample
match into view and keeps it highlighted when the editor loses focus. Trace snapshots become stale
after edits: click the play icon (**Run trace**) in the **Trace**
tab to refresh them. With a selection, tracing shows matches intersecting that range, retaining the
preceding document's lexer context; matches crossing a selection boundary are shown whole. Without a
selection, it traces the whole document. Traces are limited to 50,000 steps. Adjacent rule matches
can merge into one emitted token.

In the tester, the marker lane is the narrow strip to the left of the line
numbers. Left-click there to toggle a blue circle, or right-click to toggle an
orange square. Clicking the other style replaces the marker. Clicking a line
number still opens Go to Line. Use the bookmark toolbar buttons to move to the
previous or next marker (wrapping at either end), or clear all markers. Markers
survive language and dark-mode changes, but loading another file clears them.

## Releasing

Releases are cut locally with the GitHub CLI (`gh auth login` once); no CI is needed.

1. Make sure `pom.xml` has the release version (no `-SNAPSHOT`) and `CHANGELOG.txt` has a
   `Version X.Y.Z` section. That section becomes the release notes.
2. Commit and push the branch.
3. `./release --dry-run` runs every check and the full build and prints the notes, changing nothing.
4. `./release` asks, then tags `vX.Y.Z`, pushes the tag and creates the GitHub release with the
   JAR, `jsyntaxpane-demo.zip` (JAR plus FlatLaf) and `SHA256SUMS`.

Releases from a branch other than the default one (for example `jdk8`) are not marked "Latest".
If the `gh` step fails after the tag was pushed, just run `./release` again: a tag on the current
commit is reused. A tag on another commit, an unclean tree, a branch out of sync with its upstream,
or an existing release makes the script stop.

## The workspace index cache while developing

The index cache ([WORKSPACE-INDEX.md](WORKSPACE-INDEX.md)) is checked against the library's jar, or for a classes folder against the
`.syntax` files and `WorkspaceIndex.class`. A change to the lexer or outline Java code alone does not invalidate it
in a classes folder: set `Index.Cache = off` or delete the `index` folder of your configuration folder.
