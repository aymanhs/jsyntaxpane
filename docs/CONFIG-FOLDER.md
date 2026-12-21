# Config folder

One folder holds everything a user or application customizes. Pass it to `initKit` before creating editors.

```java
List<Problem> problems = DefaultSyntaxKit.initKit(Path.of(System.getProperty("user.home"), ".myapp", "syntax"));
```

```
myconfig/
  config.properties         global settings (same keys as defaultsyntaxkit/config.properties)
  themes/<name>.properties  colours: DarkStyle.* / Style.*
  grammars/<name>.syntax    complete language: type, files, comment, completions, abbreviations, actions, popup
```

Every part is optional. `initKit(Path)` creates the folder and a commented `config.properties` template if
they are missing. Uncomment settings to override the bundled defaults; for a multi-line setting, uncomment
all of its lines. Existing files are never overwritten. If creation fails, initialization continues and logs
a warning; readable configuration is still loaded. `initKit()` without an argument is unchanged.

The `SyntaxTester` and `WorkspaceDemo` applications both use `~/.jsyntaxpane` as their config folder.
They save their theme, dark mode and other toolbar preferences in `demo-state.properties`, separately
from the hand-edited configuration. Common preferences are shared; workspace editor settings are
defaults for newly opened files, while per-file changes remain local to the current session. Save-cleanup
options and the tester's selected language are specific to their respective demos. Saved demo preferences
take precedence over the corresponding `config.properties` defaults when a demo starts. The demos also share
the window size, maximized state and editor zoom; the zoom is a default for newly opened editors and Ctrl+0
still resets an editor to its configured font size.

`WorkspaceDemo` also saves the open tabs, selected file, caret positions and expanded folders separately for
each workspace under `~/.jsyntaxpane/workspaces/`. Reopen a folder to restore its state; missing files are skipped
and logged, and caret positions are clamped if files have become shorter.
Switching folders closes the current tabs first, prompting for unsaved changes. Unsaved file contents
are not stored in the workspace session.

## Precedence

Lowest first; a later layer overrides an earlier one, key by key:

1. bundled defaults (`defaultsyntaxkit/config.properties`, bundled grammars and themes)
2. `config.properties` in the folder
3. the theme named by `Theme` (colour keys only)
4. grammars in `grammars/`: a grammar with the name of a bundled one **replaces** it; a new name adds a language
5. code: `getConfig(...).put(...)`, `registerSyntax`, `setTheme`, made after `initKit`

User files always win over bundled ones. Use `extends java` in a user grammar to change a few things and inherit the rest.

## Grammars

- Name = file name without `.syntax`. Registered with the content types of its `type` lines and the extensions of its
  `files` line, so Workspace and `setContentType` work with no further code.
- Replacing a bundled grammar replaces it for every content type it served, plus any new `type` it declares.
- `extends` and `import` resolve user grammars first, then bundled ones.

## Themes

- Bundled: `monokai`, `solarized-light` (moved from `docs/themes` into the jar). A file in `themes/` with the same name replaces it.
- Selected with `Theme = monokai` in `config.properties`, or `DefaultSyntaxKit.setTheme("monokai")` at any time
  (open editors repaint with the new colours at once).
- A theme is a properties file of colour keys only. Keys in the grammar's own `Style.*` still win over theme keys (as today).
- `DefaultSyntaxKit.getThemes()` lists bundled and folder themes; `getTheme()` returns the applied one. Keys that are not valid colour keys are dropped with a WARNING.

## Errors

Runs before the app has a window, and on Windows there may be no console. So:

- `initKit(Path)` **never throws** for a bad user file and never prints to the console.
- It returns a `List<Problem>`, empty when everything loaded. `Problem` is a record: `Path file`, `int line` (0 if
  not applicable), `String message`, `Severity severity` (`ERROR`: item skipped, `WARNING`: item used with a fix-up).
  The same list is available later from `DefaultSyntaxKit.getConfigProblems()`.
- Each problem is also logged at `java.util.logging` WARNING (the logger is the app's to route to a file).
- The application decides how to show it, for example a dialog at startup:
  `JOptionPane.showMessageDialog(null, Problem.format(problems))`. `Problem.format` gives one line per problem,
  `file:line: message`.

What is skipped on error, so the app always starts:

| Problem | Result |
|---|---|
| folder or template cannot be created | initialization continues; logged at WARNING |
| `config.properties` unreadable | whole file ignored |
| bad line in `config.properties` (no `=`) | that line ignored |
| unknown `Theme` | no theme applied, one ERROR listing available names |
| bad theme colour value | that key ignored |
| grammar fails to parse (header or states) | that grammar is skipped; a bundled grammar of the same name stays in use; ERROR with file and line from the parser |
| grammar `extends` something unknown | grammar skipped |
| two grammars claim the same content type | the first by file name wins, WARNING |

Strict mode for CI or tooling: `Problem.throwIfAny(problems)` throws one exception carrying the whole list.
