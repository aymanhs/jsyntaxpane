# The .syntax header (draft)

Goal: a language is one `.syntax` file. Everything a kit needs besides the lexer states (comment syntax,
typing helpers, actions, popup menu, content types, completions, translations) is declared in the file's
header. Status: implemented. All bundled grammars use it; the per-language `config.properties` files, their loader and
`kitsfortypes.properties` are gone.

## Rules

- One directive per line, `keyword args`, before the first `state`. Blocks (`abbreviations`, `completions`, `action`, `popup`, `config`) are
  `keyword ...:` followed by indented lines, like `state`.
- Only the main grammar's header applies. Headers of `import`ed grammars are ignored (as `identchars` is today
  for kit purposes).
- Unknown directive, bad argument or duplicate singleton directive: error with file and line number.
- Everything is optional. The default kit config supplies the rest.

## How it is applied

Directives compile down to the same `Action.*` / `Components` / `PopupMenu` properties the kits use today, as
one more `Configuration` layer. No action or kit machinery changes. Layer order, lowest first:

1. `defaultsyntaxkit/config.properties`
2. the `extends` parent's header layer
3. this file's directives
4. this file's `config:` block
5. translations (`jsyntaxpane/<name>_<locale>.properties`)

## Directives

| Directive | Meaning | Replaces |
|---|---|---|
| `language "Rust"` | display name; also the language submenu title | (parsed and dropped today) |
| `extends c` | inherit the parent's header layer (cpp→c, groovy→java). Kit config only; `import` stays lexer composition | `Extends` |
| `type text/rust text/x-rust` | content types served by this grammar; several per line, several lines allowed | `kitsfortypes.properties` (removed) |
| `files rs` | file extensions (without a dot) or complete names, used by Workspace | `extensions.properties` |
| `comment "//"` | line comment for toggle-comments | `Action.toggle-comments.LineComments` |
| `comment "<!--" "-->"` | block comment; selection required | `TemplateAction` + `Template` + `MustHaveSelection` |
| `autoclose "()" "[]" "\"\""` | the pairs auto-closed on typing. Candidates: `()` `[]` `''` `""`. Omitted = all four; `autoclose none` = none | `Action.parenthesis/brackets/quotes/double-quotes =` (empty) |
| `dedent` | a typed `}` unindents its line | `Action.close-curly` |
| `outline <strategy>:` block | how declarations are found and nested for the outline (`Ctrl+F12`, `OutlinePanel`); see [OUTLINE.md](OUTLINE.md) | `show-outline`, `toggle-outline` actions |
| `fold:` block | what can be folded (`braces`, `brackets`, `comments`, `outline`, `indent`, `imports words`), each optionally `collapsed`; see [FOLDING.md](FOLDING.md) | `toggle-fold`, `fold-all`, `unfold-all` actions, fold lane in the ruler |
| `blocks indent ["opener" ...]` | blocks are set by indentation (Python, YAML): Enter after a line ending in an opener (default `":"`) indents one level | `Action.jindent` (`IndentBlockAction`) |
| `semicolon` | Ctrl+; adds the missing `;` (action and menu entry) | `Action.semicolon*` |
| `mark IDENTIFIER TYPE TYPE2` | highlight other occurrences of the caret token, for these kinds | `Components` + `TokenMarker.TokenTypes` (java) |
| `completions res:path` or `completions https://...` | keyword list for `KeywordCompletionProvider` | `Completion.Providers` + `ItemsURL` (lua) |
| `completions class com.x.Provider` | explicit provider class, overrides autodetect | `Completion.Providers` |
| `completions:` block | inline completion words and quoted phrases | bundled keyword files |
| `abbreviations:` block | abbreviations and snippet templates offered by Tab, F8 and completion | separate abbreviation files |

Examples with lines like `comment "//"` expand as the table says. `comment` and `semicolon` are shorthand for
`action` blocks and take part in the popup like any other action.

### Completion provider autodetect

If `completions` is absent, the kit looks for a provider named
`jsyntaxpane.completion.<Language>CompletionProvider`. Explicitly registered providers remain available.
Inline completion entries are separated by whitespace; quote phrases and entries starting with `#`.

## files directive

```
type text/example text/x-example
files ex example.conf
```

Workspace maps extensions and complete file names to the first content type. Names are case-insensitive;
a complete name takes precedence over an extension. A custom grammar's associations are registered with
`DefaultSyntaxKit.registerSyntax`, using its explicit content type. `ContentTypes.register` overrides them.

## abbreviations block

```
abbreviations:
  pr "print(#{p:})"
  def "def #{p:name}(#{p:args}):\n    #{p:pass}"
  main """
    if __name__ == "__main__":
        #{p:main()}
  """
```

Each line has an abbreviation followed by a quoted template. Use `\n`, `\t`, `\"` and `\\` for newlines,
tabs, quotes and backslashes; `#{p:default}` marks an editable tab stop. Duplicate names are errors.
For multiline templates, put `"""` after the abbreviation and on a closing line at the same indentation.
The common indentation of nonblank content lines is removed; blank lines are preserved. Quotes and
backslashes in the body are literal, and no newline is added after the last content line. Use the quoted
one-line form if a template needs a line consisting solely of `"""` or spaces on a blank line.
The grammar's content types and aliases use these snippets automatically. `extends` inherits kit configuration,
not abbreviations; declare the abbreviations each grammar needs. Imported grammar headers are ignored.
Registered `AbbreviationProvider`s remain supported and can override a grammar abbreviation.

## action block

```
action prettify:
  class jsyntaxpane.actions.XmlPrettifyAction
  key control P                  # or: key typed >
  text "Reformat XML"
  tooltip "Reformat XML"
  icon comment.png
  set IndentAmount 2             # -> Action.prettify.IndentAmount
```

- Defines a new action, or overrides fields of an existing one by name (`action unindent:` with just `text`).
- Field names map 1:1: `class`/`key` → `Action.<name> = <class>, <key>`, `text` → `.MenuText`,
  `tooltip` → `.ToolTip`, `icon` → `.SmallIcon`, `set X v` → `.X = v`.
- A new action must have `class`. `key` is optional.

## popup block

```
popup:
  @default-edit
  -
  toggle-comments
  submenu xml "XML":
    prettify
    tag-close
  -
  @edit-tools
```

Items: action name, `-` separator, `@default-edit`, `@edit-tools` (today's `${DEFAULT_EDIT_MENU}` and
`${EDIT_TOOLS_MENU}`), `submenu id "Title":` with indented items (`id` optional, used by translations). An explicit `popup:` replaces the menu
entirely.

Without `popup:` the menu is derived: `@default-edit`, `-`, the language actions, `-`, `@edit-tools`. Language
actions are the `action` blocks plus those implied by `comment`/`semicolon`. **Two or more** go into a submenu
titled by `language`; exactly one goes directly into the main menu; none, no section and no extra separator.

## config block

```
config:
  Style.KEYWORD = 0x3333ee, 0
  PairMarker.Color = 0xffeeaa
```

Raw `.properties` lines, indented, layered above the directives. The escape hatch for anything without a
directive (styles, `Components`, anything rare). Never needed for the common cases.

## Translations

Optional sidecar bundles beside the grammar: `<grammar>_<locale>.properties`, standard `ResourceBundle`
fallback (`de_CH` → `de` → root). The English text lives in the `.syntax` file; a bundle only overrides.

```
action.surround-try.text    = Try-Catch-Block
action.surround-try.tooltip = Auswahl mit einem Try-Catch-Block umgeben
submenu.SURROUND_WITH       = Umschließen mit
```

User-supplied grammars get the same treatment by adding a bundle next to their `.syntax`. The seven
`javasyntaxkit/config_xx.properties` files convert mechanically (`Action.X.MenuText` → `action.X.text`,
`.ToolTip` → `.tooltip`).

## Examples

```
# rust
language "Rust"
type text/rust
comment "//"
autoclose "()" "[]" "\"\""          # no ' pairing: it is a lifetime marker
dedent "}"
semicolon

# python
language "Python"
type text/python text/x-python
comment "#"
blocks indent ":"

# xml
language "XML"
type text/xml
comment "<!--" "-->"
autoclose none
action prettify:
  class jsyntaxpane.actions.XmlPrettifyAction
  key control P
  text "Reformat XML"
  set IndentAmount 2
action tag-close:
  class jsyntaxpane.actions.XmlTagCompleteAction
  key typed >
```

## Notes

- No `wordchars` directive: `Action.indent.WordRegex` and `Action.complete-word.WordsRegexp` are plain action
  parameters, so `action indent:` with `set WordRegex "..."` does it.
- An `action` block with `key` and no `class` adjusts an existing action and keeps its class (`action
  toggle-comments:` / `key control NUMBER_SIGN`). `off` removes an action (empty `Action.<name>`).
- A submenu `id` must be a plain identifier (`submenu surround "Surround with":`); its title is stored as
  `Submenu_<id>` because `${...}` substitution only accepts word characters. Translation key: `submenu.<id>`.
- The derived menu works through `${LANGUAGE_MENU}` in the default `PopupMenu`; it is empty unless the header
  defines language actions. Only actions with a `class` and a `text` count (typed-key helpers like `tag-close`
  stay out of menus), plus `semicolon` and the token marker implied by `mark`.
- Translations are found by grammar name on the class path (`jsyntaxpane/<name>_<lang>[_<country>].properties`,
  UTF-8), so they work for grammars you register yourself as well.
- `completions https://...` and `res:` feed `KeywordCompletionProvider`; with no `completions` line the kit
  uses `jsyntaxpane.completion.<Language>CompletionProvider` if that class exists.
- `extends` names a bundled grammar. A grammar you register yourself can use it, but cannot be the parent.
- `new DefaultSyntaxKit(name, definition)` builds an uncached kit from a grammar in memory, header included;
  `GrammarPlayground` uses it, so header edits show live.
