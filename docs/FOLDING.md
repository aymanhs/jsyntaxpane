# Folding

A grammar header can declare what folds. The `fold:` block lists sources; each line may end with
`collapsed` to start folded when a document is loaded.

```
fold:
  braces                       # { } blocks that span lines
  brackets                     # [ ] blocks (JSON, arrays)
  comments                     # block comments, and runs of comment-only lines
  outline                      # the body of every outline entry (Markdown sections, ...)
  indent                       # a line followed by more indented lines (Python, YAML, Ruby)
  imports import collapsed     # consecutive import lines, or an import ( ... ) group, as one fold
```

- A fold hides the lines after its header line. A closing line that holds only `}`, `]` or `)` (with `;` or `,`)
  is hidden as well and shown in the placeholder (`void m() {` becomes `void m() { …}`); in `} else {` the
  closing line stays, and the placeholder is `…`.
- One fold per header line: the one that hides most wins, braces win a tie.
- `SyntaxDocument.getFolds()` returns the `Fold`s (cached until the next edit); `FoldModel.of(doc)` holds
  which are collapsed (by `Position`, so edits keep them) and answers geometry questions. These types are in
  the exported `jsyntaxpane.fold` package.
- `FoldingSyntaxView` is used by the kit when the grammar has a `fold:` block and word wrap is off. It lays out
  a view of the lines without the hidden ones, so painting and hit testing are those of `PlainView`.
- `FoldComponent` expands a fold when the caret lands in its hidden lines (find, go to line, jump to definition,
  undo) and when its `…` is clicked; editing hidden text expands it too.
- `LineNumbersRuler` draws a lane of triangles (down expanded, right collapsed); click to toggle.

Actions: `toggle-fold` (Ctrl+Shift+-), `fold-all` (Ctrl+Alt+-), `unfold-all` (Ctrl+Alt+=).

Not done: folding with word wrap on (the line views of `WrappedPlainView` cannot be hidden), remembering
collapsed folds per file in a `Workspace`.
