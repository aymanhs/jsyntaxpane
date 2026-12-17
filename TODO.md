# TODO: Modernization

## Worth doing

1. [x] **Script actions dead on JDK 21.** Removed the F12 `insert-date` demo and `insertdate.js` from the Java kit. `ScriptAction` and `ScriptRunnerAction` stay as opt-in extension points (they report a clear error when no engine is present). Optional follow-up: add GraalJS or nashorn-core as an optional dependency.
2. [x] **JFlex build plugin.** Now `de.jflex:jflex-maven-plugin` 1.9.1. Token output verified identical to the old build on 5,590 lexer x file runs (every lexer over every tracked text file). Three JFlex 1.9 differences were adapted in the `.flex` files: `yychar` is a `long`, `.` no longer matches `\r`, and `\uXXX` escapes must have 4 hex digits. Open: `xhtml.flex` line 354 (`[^>]*`) now draws a JFlex 'matches the empty string' warning.
3. [x] **JUnit 4.13.2 -> JUnit 6.1.3.** All 21 test classes migrated. Remaining: optionally drop the `test` / `build` wrapper scripts in favour of plain `mvn` (`.vscode/tasks.json` references them).
4. [x] **Raw reflection.** `ServiceLoader` does not fit (class names come from config files), so the 5 `Class.forName` uses now go through `ReflectUtils.loadClass` (context class loader first, then the library loader). `findClass` no longer returns a raw `Class`.
5. [x] **Stray debug output.** `printStackTrace` / `System.out` / `System.err` replaced with `Logger`; commented-out debug lines deleted.

## Cheap cleanups

- [x] `StringBuffer` -> `StringBuilder`, `Vector` -> `ArrayList`, `Enumeration` -> `ClassLoader.resources()`.
- [x] Pattern matching for `instanceof`; arrow-form `switch` in the two completion dialogs; lambdas for the anonymous `Runnable` / `ActionListener` classes (the `MouseAdapter` stays, it is a class).
- [x] Records: `Token` was already one; `GutterMarkers.Marker` converted (getters kept). `Configuration.StringKeyMatcher` left alone (public fields, API break). No natural spots for `var` / text blocks.
- [x] `synchronized` review: dropped the redundant ones (`getUncommentedText`, `findMethod`), singleton is now eager, and `getUncommentedText` unlocks in `finally`. The rest (`CompoundUndoManager`, `DefaultSyntaxKit` init/config) is correct as is; `ReentrantReadWriteLock` is not warranted since `AbstractDocument` already owns document locking.

## Tooling

- [ ] Add CI (`.github/workflows`): `mvn -B verify` on JDK 21 and 25, headless.
- [ ] Delete the NetBeans `.form` files if they're no longer used.
- [x] Enabled `-Xlint:all -Werror` (excluding the noisy `serial`, `this-escape`, `missing-explicit-ctor`, `module`, `exports`, `requires-transitive-automatic`, `fallthrough` (generated lexers) and `auxiliaryclass`); fixed all raw-type, unchecked and deprecation warnings. Added `.github/dependabot.yml` (Maven, weekly).
- [x] ~~Review `commons-lang3`~~: not applicable. It is not a dependency (the `3.8` I saw was FlatLaf's version, optional). Nothing to do.

## Suggested order

#1, then #2 and #3 together, then the cheap-cleanups batch in one commit.

## Lexers: incremental / partial lexing (next)

Guard: `./lexer-golden record FILE` before and `./lexer-golden check FILE` after lexer changes (token digests for every lexer over every tracked file as committed in HEAD, so keep HEAD fixed between the two). `LexerGoldenTest` also feeds hostile input (CRLF, lone CR, unterminated constructs, Unicode) to every lexer on every build.

Revisit later: XML / XHTML lexers. They are the hardest to make incremental (tag, attribute, comment, CDATA and processing-instruction states nest through several `%state`s), and `xhtml.flex` line 354 (`[^>]*`) draws a JFlex empty-match warning. They stay on full re-lex until they are reworked.

Constraint: zero extra setup for users (`initKit()` + `setContentType(...)`); incremental lexing is automatic and internal. `IncrementalLexer` is an optional capability for custom lexer authors; plain `Lexer` keeps working.

- [x] `IncrementalLexer` interface (opaque state `Object` with `equals`, safe points reported to a `LexSink`); `DefaultJFlexLexer` implements it. A lexer opts in by overriding `supportsRestart()` (safe point = token boundary in `YYINITIAL`).
- [x] `SyntaxDocument`: safe points (first one per line), restart two lines above the edit, re-sync at the first matching `(shifted offset, state)`, splice, shift the tail. Falls back to a full lex for non-incremental lexers, huge edits and any exception.
- [x] Fuzz test (`IncrementalLexingTest`): random edits, tokens must equal a full lex. Runs for every lexer that opts in.
- [x] Pilot: Java. Measured on 100k lines: edit at start about 14 ms, in the middle about 9 ms, at the end under 0.01 ms (was 50-65 ms for every edit). Load unchanged.
- [x] **Unbounded lookahead blocks opt-in.** `TraditionalComment = "/*" [^*] ~"*/"` made the token at an unterminated `/*` depend on text arbitrarily far away. Fixed with a `BLOCK_COMMENT` state in java, groovy, jflex and scala (plus `PLAIN_COMMENT` for scala's `/*---`). c, cpp, javascript and sql already had that fallback state, so their tokens were already independent of distant text. Unterminated block comments now run to the end of the text in all of them. Look for other `~` / `/` lookahead rules when converting further lexers.
- [x] Opted in: c, cpp, groovy, java, javascript, jflex, scala, sql (all pass the fuzz test).
- [x] Less repetition: `IncrementalJFlexLexer` (opt in with `%extends`, no override), `startToken`/`extendToken`/`endToken`/`endTokenBefore` helpers and the `PARAN`/`BRACKET`/`CURLY` constants in `DefaultJFlexLexer` (about 270 hand-written `tokenStart`/`tokenLength` edits and 36 constant declarations removed from the `.flex` files, token output verified identical), and `LineLexer` for hand-written lexers.
- [x] Opted in: bash, clojure, dosbatch, go, json, kotlin, lua, python, ruby, rust, tal, xpath (plus the C family, groovy, jflex, scala, sql).
- [x] `yychar` cleanup: `long yychar()` accessors, `matchStart()`, `startToken(state, length)`, `splitToken(...)`; no `(int) yychar` in the `.flex` files.
- [ ] Remaining: typescript (hidden `regexAllowed` / `expressionDepths` state across YYINITIAL), markdown, properties, yaml (`^` rules, hidden indent/fence state), xml, xhtml (see above). Known soft spot: json `{String} / ws* ":"` and xpath `("map"|"array") / ws* "{"` lookaheads span unbounded whitespace.
- [ ] Tail shifting dominates edit cost near the start of big documents (new `Token` objects for every later token). Consider relative offsets or a gap-based store if that matters.
- [ ] Optional: viewport-lazy lexing reusing the safe points.
