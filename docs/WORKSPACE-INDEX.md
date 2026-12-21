# Workspace index

A `Workspace` indexes the declarations (classes, functions, methods, fields, headings...) of all the files under its
folder, so you can navigate between files:

| Key | |
| --- | --- |
| F12, Ctrl+click | go to the definition of the name under the caret, in this file or another one |
| Shift+F12 | list the usages of the name in all files (results panel below the tabs) |
| Ctrl+T | go to symbol: type part of a name from any file; before you type, the current file's symbols |
| Ctrl+Space | completion also offers names declared in other files of the same language, with their kind and file |
| Alt+Left | back, across files |

No ctags and no language server: the index is built from the same grammar-driven outline an editor shows
([OUTLINE.md](OUTLINE.md)), so a language has it when its grammar has an `outline` block (19 bundled languages do).
It is name based, not type based: it does not know which `foo` a call means. It lists the candidates and ranks them.

## How it works

- **Building.** After `setRoot` a background thread walks the folder and indexes every file whose language has an
  outline, with a few threads (up to 4). A file is read, lexed and its outline built, without any `SyntaxDocument`.
  Binary files, non-UTF-8 files, files over `setMaxFileSize` (5 MB) and the `setIgnored` names are skipped. The status
  line under the file tree shows `Indexing 340 / 1,200 files ...`, then `1,200 files, 18,230 symbols` (the tooltip
  has the full summary). You can use the workspace while it builds; results so far are returned.
- **Staying fresh.** Once built, the index watches the folders (the `WatchService`, which is inotify on Linux) and
  indexes a created, changed or deleted file again 0.4 s after the changes stop, so a `git checkout` or a build
  that writes sources is picked up by itself; a new or removed folder (or an overflow of the event queue) triggers a
  rescan. Saving a file indexes it again at once. As a safety net a rescan (a stat walk, no file is read unless it
  changed) also runs when the window regains focus (at most every 3 s) and on F5 in the tree, and a query checks that
  the files it returns have not changed on disk. At most 8,000 folders are watched (Linux allows about 8,000 watches
  by default; a warning is logged beyond that and the safety nets cover the rest). Ignored folders are not watched. On
  macOS the JDK's watcher polls, so changes show up a few seconds late. Open files are never read from the index:
  their editor's outline is used, so unsaved edits count and offsets are right.
- **Saving the index (cache).** A huge folder need not be read and lexed again at every start. The index can be
  saved to `<config folder>/index/<hash of the root>.idx` (a plain binary file, 3 MB for 7,300 files and 84,000
  symbols) and the next start loads it, walks the folder once, and indexes only the files whose modification time or
  size changed (and drops the deleted ones). On a 7,300-file, 129 MB tree that is 0.2 s instead of 4 s. It is
  written after a build that changed something and when the index is closed. A cache from other grammars (another
  library version, or a changed grammar in the config folder), another root or another size limit, or a damaged
  file, is ignored and logged at INFO as `Cache ... not used`; the index then builds as usual. Settings in
  `config.properties`:

  | Key | Default | |
  | --- | --- | --- |
  | `Index.Cache` | `auto` | `off`: never saved or read. `on`: always saved. `auto`: saved from the first full build that was slow or big (below), and used whenever a cache file exists |
  | `Index.Cache.AutoMillis` | `3000` | `auto`: a full build longer than this starts the cache |
  | `Index.Cache.AutoFiles` | `20000` | `auto`: so does one that indexed more files than this |
  | `Index.Cache.Dir` | `<config folder>/index` | where the cache files go; without it and without a config folder there is no cache |

  In code: `index.setCache(new WorkspaceIndex.Cache(CacheMode.ON, dir, 3000, 20000))` before `start()`
  (`WorkspaceIndex.cacheFromConfig()` reads the keys above).
- **F12.** The file's own outline first, as before. If the name is not declared there, the index is asked, limited to
  the same language family (Java and Groovy are one, C and C++ are one; Go is not Java). One candidate: go. Several:
  a list with `path:line  declaration`. They are ranked: a name followed by `(` prefers functions, a type-looking name
  prefers classes, then the same folder, then the longest shared path. On a declaration, F12 lists usages instead.
- **Shift+F12.** The index knows which files are of the language; a text search finds the files that contain the
  name as a whole word, and only those are lexed: a hit counts only if the token is an identifier or type, so
  comments and strings are not usages. The text of open files is used. The list can be cut at 2,000 entries.
- **Alt+Left.** One history for the whole workspace, 50 places, remembered by every jump (F12, outline, results list,
  Ctrl+T). Files that no longer exist are skipped.

## Using it

```java
Workspace ws = new Workspace(Path.of("/my/project"));   // indexes in the background
ws.setIgnored(Set.of(".git", "node_modules", "vendor")); // restarts the index
ws.setIndexEnabled(false);                               // F12 then knows the current file only
WorkspaceIndex index = ws.getIndex();                    // null when off or without a root
index.definitions("Shape", "text/java");                 // List<Symbol>
index.search("gdt", 50);                                 // getDefaultToolkit, ...: exact, prefix, word initials, substring
ws.dispose();                                            // stop the threads (they are daemons, so optional)
```

`WorkspaceIndex` needs no Swing, so a tool can use it alone: `new WorkspaceIndex(root, options)`, `start()`,
`awaitIdle(...)`, `definitions`, `search`, `symbolsIn(file)`, `usages(name, type, unsavedText, sink)`, `refresh(file)`,
`complete(prefix, type, limit)`, `rescan()`, `stats()`, `report()`, `close()`. A `Symbol` has `file, name, kind, container, line, nameStart, nameEnd`
(offsets in the text as an editor holds it: no BOM, `\n` line ends).

Your own editors can use the same navigation: implement `jsyntaxpane.outline.SymbolSource` (definitions and usages
for a name, and optionally `completions` for a typed prefix) and install it with `SymbolSource.install(editor, source)`; `Navigation.setHistory` shares a back history.

## Logging, for big folders

The logger is `jsyntaxpane.workspace.WorkspaceIndex` (`java.util.logging`, so route it to a file when there is no console).

| Level | What |
| --- | --- |
| INFO | start of a run; a progress line every 5 s of a long run (`Indexing /p: 12000/48000 files, 31.0 s so far`); the summary: files, MB, wall time, symbols, **walk time**, **read time + lex time (summed over the threads)**, files skipped (too large, unreadable or binary, failed), files not in a language with an outline; every rescan that changed something |
| FINE | the walk (files seen, files indexed, ms), the folders watched and each batch of changes the watcher applied, files not indexed and why, the 5 slowest files, a rescan that found nothing, each single-file refresh, each usages search (files read, files lexed, ms) |
| WARNING | the walk stopped at the 200,000 files limit; a file that failed to index (the first 5, then FINE) |

Example summary, 7,316 files (129 MB) of mixed code on a laptop:

```
Indexed /home/me/code: 7,316 files (129.2 MB) in 4.1 s, 84,426 symbols; walk 394 ms, read 2616 ms + lex 11931 ms
over 4 thread(s); skipped 2 too large, 1 unreadable or binary, 0 failed; 8,031 other files not in a language with an outline
```

A rescan of the same folder with nothing changed took 59 ms. Memory is the symbols only (about 100 bytes each).
If a folder is too big, lower the cost with `setIgnored` (build output, vendored code), `setMaxFileSize`, or
`setIndexEnabled(false)`.
