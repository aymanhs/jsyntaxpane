# Upgrading

## From 3.4 to 3.5

- In custom `.syntax` grammars, replace `push STATE` with `enter STATE`, including
  balanced states and captured arguments. Explicit `pop` remains available.
- Replace outline `when /regex/` conditions with `followed by`. The old expression
  matched after the token; the new condition matches after the entry's name, so
  adjust the expression rather than simply renaming the keyword. See
  [OUTLINE.md](OUTLINE.md).
- The experimental `generics` lookahead used in development builds was removed.
  Use a language-specific regex or named pattern instead.

## From 1.x to 3.x

- Java 21 or later is required.
- `Token` is a record: replace field access such as `token.start` with
  `token.start()` (likewise `type`, `length`, `pairValue`, `kind`). It is final.
  Equality and ordering still ignore `pairValue`.
- The `text/json` kit no longer extends the JavaScript kit or exposes its
  script-execution action; the sample script action was removed.
- JFlex is gone: every bundled language is a `.syntax` grammar (see [SYNTAX.md](SYNTAX.md)). The
  generated `XxxLexer` classes, `DefaultJFlexLexer`, `IncrementalJFlexLexer` and
  `LineStartJFlexLexer` no longer exist; use `RuleLexer.bundled("java").newLexer()` for the
  lexer of a bundled language, or a `.syntax` file of your own. A custom JFlex lexer keeps
  working if you copy the three base classes from the 2.2.0 sources into your project.
- The per-language kit classes (`JavaSyntaxKit`, `PythonSyntaxKit`, ...) are gone. Keep using
  content types (`editor.setContentType("text/java")`), or `new DefaultSyntaxKit("java")`.
  Configuration is per grammar: `DefaultSyntaxKit.getConfig("java")` replaces
  `getConfig(JavaSyntaxKit.class)`. `text/js` now reports itself as `text/js`.
- Highlighting of several languages changed to follow the language more closely: interpolated
  strings show their expressions as code (Groovy, Scala, Kotlin, Python f-strings, Ruby), Ruby
  constants are types, XML tags and attributes may span lines. A string or comment is one token
  per line, not one token across lines.
- On the module path use `requires io.github.aymanhs.jsyntaxpane;`. FlatLaf is
  optional; only the demo needs it. If you use `CaretMonitor` for a status label,
  call its `close()` method on the event-dispatch thread when done.

See [CHANGELOG.txt](../CHANGELOG.txt) for everything else.
