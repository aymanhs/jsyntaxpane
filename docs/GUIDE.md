# JSyntaxPane guide

Task-oriented reference: what to call, what to configure, copy-paste examples.
For the overview see the [README](../README.md); for building the project see
[DEVELOPMENT.md](DEVELOPMENT.md). Java 21, no dependencies.

Contents: [Basics](#basics) · [Completion](#completion) · [Snippets and abbreviations](#snippets-and-abbreviations)
· [Workspace](#workspace-folder-and-tabs) · [Actions and keys](#actions-and-keys) · [Configuration](#configuration-reference)
· [Recipes](#recipes)

## Basics

```java
DefaultSyntaxKit.initKit();                      // once; registers the kits and the example completions
JEditorPane editor = new JEditorPane();
editor.setContentType("text/java");              // any text/<language>
frame.add(new JScrollPane(editor));              // line numbers need the scroll pane
```

- `DefaultSyntaxKit.getContentTypes()` lists the supported types.
- A language declares its own settings in the header of its `.syntax` file ([SYNTAX-HEADER.md](SYNTAX-HEADER.md)); they sit on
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
| `KeywordCompletionProvider` | words from `jsyntaxpane/completion/<lang>.keywords.txt` (one per line); quiet after `.` |
| `JavaReflectionCompletionProvider` | after `Foo.` or `var.`: members found by reflection; methods insert `name(#{p:Type arg0}, ...)` |
| Grammar abbreviations | snippets from each language's `.syntax` header (`psvm`, `sout`, `fori`, ...) |
| `AbbreviationCompletionProvider` (core) | programmatically supplied snippets or snippets from a properties file |

Keywords and reflection examples are registered by `initKit()` through `ExampleCompletions`; Lua's keyword list
comes from its grammar. Snippets are declared in the `.syntax` files, including Lua, XML, XHTML, Markdown, YAML,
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
  def "def #{p:name}(#{p:args}):\n    #{p:pass}"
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

| Keys | |
| --- | --- |
| Ctrl+S / Ctrl+Shift+S | save / save all |
| Ctrl+F4, middle-click | close tab |
| Ctrl+P | quick open: type part of a file name (or letters of it in order), Enter |
| Ctrl+Shift+F | find in files (plain or regex, ignore case); double-click or Enter on a hit jumps to it |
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
| `setIgnored(Set<String>)` | names hidden in the tree and skipped by search (default `.git .svn .hg node_modules __pycache__ .idea .vscode .DS_Store target`) |
| `addTreeAction("Copy path", path -> ...)`, `getTreeMenu()` | add entries to the tree's right-click menu |
| `setDark(boolean)` | dark editors (the application sets its own look and feel) |
| `setTrimOnSave(bool)`, `setFinalNewlineOnSave(bool)` | clean-ups applied when saving |
| `checkExternalChanges()` | open files changed on disk are reloaded when the window regains focus (asks first if you have unsaved edits) |
| `addWorkspaceListener(l)` | `WorkspaceListener`: `fileOpened`, `editorReplaced`, `fileSaved`, `fileClosed`, `selectedFileChanged` |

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
| `goto-definition`, `find-usages`, `navigate-back` | F12 (or Ctrl+click), Shift+F12, Alt+Left | by name, from the outline |
| `toggle-fold`, `fold-all`, `unfold-all` | Ctrl+Shift+-, Ctrl+Alt+-, Ctrl+Alt+= | languages with a `fold:` block ([FOLDING.md](FOLDING.md)) |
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

| Key | |
| --- | --- |
| `Components` | components installed in the editor (`CurrentLineMarker`, `PairsMarker`, `LineNumbersRuler`, `TokenMarker`, ...) |
| `Action.<name>` | `class, keystroke[, keystroke...]` |
| `PopupMenu` | right-click menu: action names, `-` separator, `>Title` ... `<` sub menu, `${EDIT_TOOLS_MENU}` the line/whitespace tools, `${DEFAULT_EDIT_MENU}` cut/copy/paste/... |
| `Completion.Providers`, `Completion.Provider.<Class>.<prop>` | providers from config |
| `Action.complete.TriggerChars` | characters that open completion automatically |
| `Style.<TOKEN>`, `DarkStyle.<TOKEN>` | `color, fontStyle` per token type (see README "Colors and themes") |
| `Zoom.Enabled`, `Zoom.MinSize`, `Zoom.MaxSize` | |
| `RightMarginColumn` | vertical guide line |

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
