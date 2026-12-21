# JSyntaxPane guide

Task-oriented reference: what to call, what to configure, copy-paste examples.
For the overview see the [README](../README.md); for building the project see
[DEVELOPMENT.md](DEVELOPMENT.md). Java 21, no dependencies.

Contents: [Basics](#basics) · [Completion](#completion) · [Snippets and abbreviations](#snippets-and-abbreviations)
· [Workspace](#workspace-folder-and-tabs) · [Actions and keys](#actions-and-keys) · [Configuration](#configuration-reference)
· [Your own config](#your-own-config-themes-and-languages) · [Gutter, find and indentation](#gutter-markers) · [Localization](#localization) · [Recipes](#recipes)

## Basics

```java
DefaultSyntaxKit.initKit();                      // once; registers the kits and the example completions
JEditorPane editor = new JEditorPane();
editor.setContentType("text/java");              // any text/<language>
frame.add(new JScrollPane(editor));              // line numbers need the scroll pane
```

- `DefaultSyntaxKit.getContentTypes()` lists the supported types.
- To customize without code, point `initKit` at a folder of config, themes and grammars:
  [Your own config](#your-own-config-themes-and-languages).
- A language declares its own settings in the header of its `.syntax` file ([SYNTAX.md](SYNTAX.md)); they sit on
  top of `defaultsyntaxkit/config.properties`; see [Configuration](#configuration-reference).
- Per-editor switches: `DefaultSyntaxKit.setWordWrap(editor, bool)`, `setRainbowBrackets(editor, bool)`;
  `editor.getDocument().putProperty(SyntaxDocument.USE_TABS_PROPERTY, true)` for tabs instead of spaces
  (and `PlainDocument.tabSizeAttribute` for the size).
- **Dark mode**: the kit picks its palette from the editor's background. Set the colors, then rebuild the document:
  ```java
  editor.setBackground(new Color(0x1e1e1e)); editor.setForeground(new Color(0xd4d4d4));
  EditorKit kit = editor.getEditorKit(); editor.setEditorKit(kit);
  Document doc = kit.createDefaultDocument(); doc.insertString(0, text, null); editor.setDocument(doc);
  ```
  (`Workspace.setDark(boolean)` does this for you.)
- **Show Key Bindings** (F1) lists every key the editor has, with descriptions. Toolbar tooltips from
  `ActionUtils.tooltipWithKey(action)` include the key.

## Your own config, themes and languages

```java
List<Problem> problems = DefaultSyntaxKit.initKit(Path.of(System.getProperty("user.home"), ".myapp", "syntax"));
if (!problems.isEmpty()) JOptionPane.showMessageDialog(null, Problem.format(problems));   // never throws, never prints
```

```
myconfig/
  config.properties         settings, same keys as the reference below; Theme = monokai
  themes/<name>.properties  Style.* / DarkStyle.* colours
  grammars/<name>.syntax    a complete language (or a replacement for a bundled one)
```

Your files override the bundled defaults. Bundled themes: `monokai`, `solarized-light`
(`DefaultSyntaxKit.setTheme(name)` repaints open editors at once; `getThemes()`; `isDarkTheme(name)` says whether a theme is for a dark or a light editor). A grammar is one file: [SYNTAX.md](SYNTAX.md).
Precedence, error handling and details: [CONFIG-FOLDER.md](CONFIG-FOLDER.md).

## Completion

Ctrl+Space (action `complete`) asks every provider registered for the editor's content type and shows a popup
(non-modal: it never takes focus; keep typing to narrow, Up/Down/PgUp/PgDn move, Enter or Tab accept, Esc closes).
A single candidate is inserted without a popup. Ctrl+K (`complete-word`) is the language-agnostic "same word in this
document" completion and is built in.

### The API (package `jsyntaxpane`, text only, no UI)

```java
@FunctionalInterface
public interface CompletionProvider {
    List<Completion> complete(CompletionContext ctx);                       // called on the EDT: keep it fast
    default CompletableFuture<List<Completion>> completeAsync(CompletionContext ctx)  // override for slow sources (LSP...)
}

record Completion(String label, String insertText, String detail, boolean snippet)
Completion.of("text")  Completion.of(label, insert)  Completion.snippet(label, template, detail)

record CompletionContext(SyntaxDocument doc, int caret, int prefixStart)
    ctx.prefix()                 // identifier chars before the caret ("Str" in "Str|")
    ctx.text()                   // the whole document text
    ctx.textBeforePrefix(max)    // up to max chars before the prefix, e.g. to see "foo." before it
```

Register once per content type; every editor of that type then has it:

```java
CompletionProviders.register("text/sql", ctx -> Stream.of("SELECT", "SELECT DISTINCT", "SET")
        .filter(w -> w.startsWith(ctx.prefix().toUpperCase())).map(Completion::of).toList());
CompletionProviders.unregister("text/sql", provider);
CompletionProviders.clear("text/java");       // drop the bundled examples before registering your own
```

An `async` provider: return a `CompletableFuture` from `completeAsync`; late results are added to the open popup.

Or register from a kit config, no code:

```properties
Completion.Providers = jsyntaxpane.completion.KeywordCompletionProvider
Completion.Provider.KeywordCompletionProvider.ItemsURL = ${class_path}/combocompletions.txt   # setItemsURL(String)
```
(`Completion.Provider.<SimpleName>.<prop>` calls `set<Prop>(String)` on the provider.)

Open the popup automatically after typing certain characters: `Action.complete.TriggerChars = .` (the Java kit does).

### What ships

| Class | What |
| --- | --- |
| `KeywordCompletionProvider` | words from a grammar's `completions:` block or a configured resource; quiet after `.` |
| `JavaReflectionCompletionProvider` | after `Foo.` or `var.`: members found by reflection; methods insert `name(#{p:Type arg0}, ...)` |
| Grammar abbreviations | snippets from each language's `.syntax` header (`psvm`, `sout`, `fori`, ...) |
| `AbbreviationCompletionProvider` (core) | programmatically supplied snippets or snippets from a properties file |

Completion words and snippets are declared in `.syntax` files; `ExampleCompletions` registers Java and Groovy
reflection completion. Snippets include Lua, XML, XHTML, Markdown, YAML,
TOML and JSON. To replace registered providers: `CompletionProviders.clear(type)`.

## Snippets and abbreviations

Template syntax (used by abbreviations, snippet completions, and `ActionUtils.insertTemplate(editor, template)`):

| Syntax | Meaning |
| --- | --- |
| `#{p:default}` | tab-stop, `default` is selected; Tab / Shift+Tab move between stops, Tab after the last jumps to the end, Esc ends |
| `#{p:}` | empty tab-stop |
| same default text twice | the stops mirror each other while you type (`for (int #{p:i} = 0; #{p:i} < n; #{p:i}++)`) |
| `#{selection}` | the selected text (removed if none) |
| `\n` | new line (in a `.syntax` or properties file); following lines get the indentation of the current one |

**Abbreviations**: type the abbreviation, press Tab, and it expands (also listed on F8, where Enter inserts the
selected one, and in the completion popup). Any registered provider that also implements `AbbreviationProvider`
(`Map<String,String> abbreviations()`) contributes. Add entries directly to a grammar header:

```
abbreviations:
  pr "print(#{p:})"
  def """
    def #{p:name}(#{p:args}):
        #{p:pass}
  """
```

Or register your own provider:

```java
AbbreviationCompletionProvider abbs = new AbbreviationCompletionProvider();
abbs.add("try", "try {\n    #{p:body}\n} catch (Exception e) {\n    #{p:}\n}");
abbs.setAbbreviationsURL("myapp/java.abbreviations.properties");    // class path resource, abbr=template per line
CompletionProviders.register("text/java", abbs);
```

## Workspace (folder and tabs)

```java
Workspace ws = new Workspace(Path.of("/my/project"));     // or new Workspace() + setRoot(path)
frame.add(ws);
// before closing the window:  if (ws.closeAll()) frame.dispose();   // asks about unsaved files
```
Left: lazy file tree. Right: a tab per file (close ×, middle-click closes, `*` when modified), a status bar per tab,
a results list for Find in Files. Content type comes from the file name (`ContentTypes.forFile`,
`ContentTypes.register("Jenkinsfile", "text/groovy")`). Files are read as UTF-8; the BOM and the line ending (LF/CRLF/CR)
are kept when saving. Binary files, non-UTF-8 files and files over 5 MB (`setMaxFileSize`) are refused with an
`IOException` message. Try it: `java -cp jsyntaxpane.jar jsyntaxpane.workspace.WorkspaceDemo [folder]`.
The demo remembers open tabs, the selected file, caret positions and expanded folders per folder in `~/.jsyntaxpane/workspaces/`;
switching folders prompts about unsaved files before restoring the other folder's tabs.
Both demos share their window size and editor zoom; Ctrl+0 resets zoom to the configured font size.
Its compact tabs hide file extensions when names remain unambiguous; hover over a tab for the full path.

| Keys | |
| --- | --- |
| Ctrl+S / Ctrl+Shift+S | save / save all |
| Ctrl+F4, middle-click | close tab |
| Ctrl+P | quick open: type part of a file name (or letters of it in order), Enter |
| Ctrl+Shift+F | find in files (plain or regex, ignore case); double-click or Enter on a hit jumps to it |
| Ctrl+T | go to symbol: any declaration in the folder ([WORKSPACE-INDEX.md](WORKSPACE-INDEX.md)) |
| F12 / Shift+F12 / Alt+Left | definition, usages and back, across files |
| F5 (in the tree) | refresh |

**Status bar** (click an item): Ln/Col → go to line · indentation → tabs/spaces, tab size · language → re-highlight ·
line ending → LF/CRLF/CR used when saving. `ws.getStatusBar(file).addLeading/addTrailing(component)` adds your own items;
`ws.setStatusBarsVisible(false)` hides them.

**API**

| Call | |
| --- | --- |
| `openFile(path)` → `JEditorPane`, `closeFile(path[, discard])`, `closeAll()` | |
| `getOpenFiles()`, `getEditor(path)`, `getSelectedEditor()`, `getSelectedFile()`, `isModified(path)`, `hasUnsavedChanges()` | |
| `saveSelected()`, `saveAll()`; actions: `getSaveAction()`, `getSaveAllAction()`, `getCloseTabAction()`, `getQuickOpenAction()`, `getFindInFilesAction()` | for menus and toolbars |
| `showQuickOpen()`, `showFindInFiles()`, `findInFiles(text, regex, ignoreCase)`, `searchHits()` | |
| `getIndex()`, `setIndexEnabled(bool)`, `showGoToSymbol()`, `getGoToSymbolAction()`, `dispose()` | the declaration index behind F12 / Shift+F12 / Ctrl+T ([WORKSPACE-INDEX.md](WORKSPACE-INDEX.md)) |
| `setIgnored(Set<String>)` | names hidden in the tree and skipped by search (default `.git .svn .hg node_modules __pycache__ .idea .vscode .DS_Store target`) |
| `addTreeAction("Copy path", path -> ...)`, `getTreeMenu()` | add entries to the tree's right-click menu |
| `setDark(boolean)` | dark editors (the application sets its own look and feel) |
| `setTrimOnSave(bool)`, `setFinalNewlineOnSave(bool)` | clean-ups applied when saving |
| `checkExternalChanges()` | open files changed on disk are reloaded when the window regains focus (asks first if you have unsaved edits) |
| `addWorkspaceListener(l)` | `WorkspaceListener`: `fileOpened`, `editorReplaced`, `fileSaved`, `fileClosed`, `selectedFileChanged` |

The toolbar toggles the outline, breadcrumbs and minimap for the selected tab (outline and breadcrumbs when the language has an outline). The wrap, rainbow and indentation buttons apply to all open files and set defaults for new ones. Theme and language changes keep the selection and undo history; switching to an incompatible kit is refused rather than discarding it.

`editorReplaced` fires when a tab gets a new document (language change, dark mode): re-apply per-editor settings there
together with `fileOpened`:

```java
ws.addWorkspaceListener(new WorkspaceListener() {
    void apply(JEditorPane e) { DefaultSyntaxKit.setWordWrap(e, true); }
    public void fileOpened(Workspace w, Path f, JEditorPane e) { apply(e); }
    public void editorReplaced(Workspace w, Path f, JEditorPane e) { apply(e); }
});
```

## Actions and keys

Actions live in the editor's `ActionMap` by name (`editor.getActionMap().get("goto-line")`). Bind or rebind in a kit config
with `Action.<name> = <class>, <keystroke>` (Swing `KeyStroke` text, `typed (` for typed characters); an **empty value
removes** an inherited action (`Action.quotes =`). `Action.<name>.MenuText` / `.ToolTip` give the menu text and description.

| Action | Default key | |
| --- | --- | --- |
| `quick-find` / `find` / `find-next` | Ctrl+F / Ctrl+H / F3 | |
| `goto-line` | Ctrl+G | |
| `show-outline`, `toggle-outline`, `toggle-breadcrumbs` | Ctrl+F12, Ctrl+Shift+F12, Ctrl+Alt+B | languages with an outline ([OUTLINE.md](OUTLINE.md)) |
| `goto-definition`, `find-usages`, `navigate-back` | F12 (or Ctrl+click), Shift+F12, Alt+Left | by name, from the outline; across files in a Workspace ([WORKSPACE-INDEX.md](WORKSPACE-INDEX.md)) |
| `toggle-fold`, `fold-all`, `unfold-all` | Ctrl+Shift+-, Ctrl+Alt+-, Ctrl+Alt+= | languages with a `fold:` block ([FOLDING.md](FOLDING.md)) |
| `toggle-sticky-scroll` | Ctrl+Alt+S | on by default with an outline: keeps the class and method of the top line in view, over the editor; click one to go to it (`StickyScroll.MaxLines`, 4) |
| `toggle-minimap` | Ctrl+Alt+M | |
| `indent` / `unindent` | Tab / Shift+Tab | |
| `toggle-comments` | Ctrl+/ | |
| `delete-lines`, `dup-lines-up`, `dup-lines-down` | Ctrl+E, Ctrl+Shift+Up/Down | |
| `move-lines-up`, `move-lines-down` | Alt+Up, Alt+Down | selected lines |
| `join-lines` | Ctrl+J | this line with the next, or the selection into one |
| `sort-lines`, `trim-whitespace`, `tabs-to-spaces`, `spaces-to-tabs`, `final-newline` | menu | "Lines and Whitespace" sub menu; selection or whole document |
| `semicolon` | Ctrl+; | C-like kits: adds the missing `;` at the end of the statement |
| `jump-to-pair` | Ctrl+[ | |
| `complete`, `complete-word`, `show-abbs` | Ctrl+Space, Ctrl+K, F8 | |
| `show-keys` | F1 | |
| `toggle-lines` | Ctrl+F2 | line numbers |
| `parenthesis`, `brackets`, `quotes`, `double-quotes` | typed `( [ ' "` | auto-close; wraps a selection |
| zoom | Ctrl+= / Ctrl+- / Ctrl+0, Ctrl+wheel | |

The text clean-ups are also plain functions: `jsyntaxpane.actions.TextEdits` (`trimTrailing`, `tabsToSpaces`,
`spacesToTabs`, `sortLines`, `joinLines`, `ensureFinalNewline`, `cleanUp(document, trim, finalNewline)`).

Write your own action: extend `DefaultSyntaxAction`, override
`actionPerformed(JTextComponent target, SyntaxDocument doc, int dot, ActionEvent e)`, and bind it in the config. Config keys
`Action.<name>.<Prop>` call `set<Prop>(String)` on the action.

## Configuration reference

Per-language settings live in the grammar header ([SYNTAX.md](SYNTAX.md)). Everything else, and the defaults, is in
`META-INF/services/jsyntaxpane/defaultsyntaxkit/config.properties`. Set keys in your `config.properties`
([config folder](CONFIG-FOLDER.md)) or in code before creating editors:

```java
DefaultSyntaxKit.initKit();
Configuration all = DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class); // every kit
all.put("Zoom.Enabled", "false");
all.put("DefaultFont", "Consolas-PLAIN-14");
DefaultSyntaxKit.getConfig("java").put("RightMarginColumn", "100");     // one language
```

| Key | Default | |
| --- | --- | --- |
| `DefaultFont` | first of Cascadia Mono, Consolas, JetBrains Mono, DejaVu Sans Mono, Menlo, else `Monospaced` | editor font |
| `Zoom.Enabled`, `Zoom.MinSize`, `Zoom.MaxSize` | `true`, 6, 72 | zoom |
| `MultiCaret.Enabled` | `true` | multiple carets and block selection |
| `RightMarginColumn`, `RightMarginColor` | off | vertical guide line at a column |
| `WordWrap` | `false` | wrap long lines at word boundaries; `DefaultSyntaxKit.setWordWrap(pane, bool)` toggles at runtime (Java kit: Alt+Z) |
| `RainbowBrackets`, `RainbowBrackets.Colors`, `RainbowBrackets.DarkColors` | `true` | color brackets by nesting depth (comma separated colors, cycled) |
| `Components` | current line, pairs, line numbers | comma separated component classes (`CurrentLineMarker`, `PairsMarker`, `LineNumbersRuler`, `TokenMarker`, ...); remove one to disable it |
| `Action.<name>` | | key bindings, see the config file |
| `Style.*`, `DarkStyle.*` | | token colors and font styles |
| `PopupMenu` | | right-click menu: action names, `-` separator, `>Title` ... `<` sub menu, `${EDIT_TOOLS_MENU}` the line/whitespace tools, `${DEFAULT_EDIT_MENU}` cut/copy/paste/... |
| `Completion.Providers`, `Completion.Provider.<Class>.<prop>` | | providers from config |
| `Action.complete.TriggerChars` | | characters that open completion automatically |
| `Theme` | none | name of a bundled or folder theme (config folder only) |
| `Index.Cache`, `Index.Cache.Dir`, `Index.Cache.AutoMillis`, `Index.Cache.AutoFiles` | `auto`, `<config folder>/index`, 3000, 20000 | save the workspace index between runs ([WORKSPACE-INDEX.md](WORKSPACE-INDEX.md)) |
| `CaretColor`, `SelectionColor`, `DarkCaretColor`, `DarkSelectionColor` | | editor colours; set them here, a theme file holds token colours only |

A kit that defines its own `Style.*` keys wins over the default ones. Token colours: `color, style` where style is 0 plain,
1 bold, 2 italic, 3 bold italic, for every [`TokenType`](../src/main/java/jsyntaxpane/TokenType.java).

## Gutter markers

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

## Indentation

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

## Localization

The interface follows the Java default locale at startup. English, German,
Czech (`cs`), French (`fr`), Spanish (`es`), Portuguese (`pt`, Brazilian
wording), and Russian (`ru`) resources are included. Missing translations
fall back to English. Set the locale before initializing the editor kits;
existing editors and dialogs do not update when the locale changes.

To try a language in the tester, for example:

```sh
java -Duser.language=fr -jar target/jsyntaxpane-<version>.jar
```

Translations use `src/main/resources/jsyntaxpane/Bundle_<language>.properties`
for dialogs and `config_<language>.properties` beside the editor kit's
configuration for menus and tooltips. Bundle files use Unicode escapes;
configuration files use UTF-8.

## Recipes

**Java completion from your own source (no reflection):**
```java
CompletionProviders.clear("text/java");
CompletionProviders.register("text/java", ctx -> myIndex.symbolsStartingWith(ctx.prefix()).stream()
        .map(s -> Completion.snippet(s.name(), s.name() + "(#{p:})", s.signature())).toList());
```

**Different file types in a Workspace:** `ContentTypes.register("tf", "text/plain")`; unknown extensions are plain text.

**Toolbar with hotkey tooltips:** `button.setToolTipText(ActionUtils.tooltipWithKey(editor.getActionMap().get("goto-line")))`.

**Turn something off for one language:** in the grammar header, `autoclose none` (auto-close), `action complete:` with
`set TriggerChars ""` (auto popup), or a `popup:` block without the entries you do not want.

**Add an LSP later:** implement `completeAsync` of a `CompletionProvider` and register it for the content type; the popup,
snippets and keys are already handled by jsyntaxpane.
