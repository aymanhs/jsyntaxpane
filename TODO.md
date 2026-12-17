# TODO: Modernization

## Worth doing

1. [x] **Script actions dead on JDK 21.** Removed the F12 `insert-date` demo and `insertdate.js` from the Java kit. `ScriptAction` and `ScriptRunnerAction` stay as opt-in extension points (they report a clear error when no engine is present). Optional follow-up: add GraalJS or nashorn-core as an optional dependency.
2. [x] **JFlex build plugin.** Now `de.jflex:jflex-maven-plugin` 1.9.1. Token output verified identical to the old build on 5,590 lexer x file runs (every lexer over every tracked text file). Three JFlex 1.9 differences were adapted in the `.flex` files: `yychar` is a `long`, `.` no longer matches `\r`, and `\uXXX` escapes must have 4 hex digits. The `xhtml.flex` empty-match warning is fixed.
3. [x] **JUnit 4.13.2 -> JUnit 6.1.3.** All 21 test classes migrated. Remaining: optionally drop the `test` / `build` wrapper scripts in favour of plain `mvn` (`.vscode/tasks.json` references them).
4. [x] **Raw reflection.** `ServiceLoader` does not fit (class names come from config files), so the 5 `Class.forName` uses now go through `ReflectUtils.loadClass` (context class loader first, then the library loader). `findClass` no longer returns a raw `Class`.
5. [x] **Stray debug output.** `printStackTrace` / `System.out` / `System.err` replaced with `Logger`; commented-out debug lines deleted.

## Cheap cleanups

- [x] `StringBuffer` -> `StringBuilder`, `Vector` -> `ArrayList`, `Enumeration` -> `ClassLoader.resources()`.
- [x] Pattern matching for `instanceof`; arrow-form `switch` in the two completion dialogs; lambdas for the anonymous `Runnable` / `ActionListener` classes (the `MouseAdapter` stays, it is a class).
- [x] Records: `Token` was already one; `GutterMarkers.Marker` converted (getters kept). `Configuration.StringKeyMatcher` left alone (public fields, API break). No natural spots for `var` / text blocks.
- [x] `synchronized` review: dropped the redundant ones (`getUncommentedText`, `findMethod`), singleton is now eager, and `getUncommentedText` unlocks in `finally`. The rest (`CompoundUndoManager`, `DefaultSyntaxKit` init/config) is correct as is; `ReentrantReadWriteLock` is not warranted since `AbstractDocument` already owns document locking.

## Tooling

- [ ] Add CI (`.github/workflows`): `mvn -B verify` on JDK 21 and 25, headless. (`release.yml` already builds and publishes a GitHub release on a `v*` tag.)
- [ ] Delete the NetBeans `.form` files if they're no longer used.
- [x] Enabled `-Xlint:all -Werror` (excluding the noisy `serial`, `this-escape`, `missing-explicit-ctor`, `module`, `exports`, `requires-transitive-automatic`, `fallthrough` (generated lexers) and `auxiliaryclass`); fixed all raw-type, unchecked and deprecation warnings. Added `.github/dependabot.yml` (Maven, weekly).
- [x] ~~Review `commons-lang3`~~: not applicable. It is not a dependency (the `3.8` I saw was FlatLaf's version, optional). Nothing to do.

## Suggested order

#1, then #2 and #3 together, then the cheap-cleanups batch in one commit.

## Lexers: incremental / partial lexing (next)

Guard: `./lexer-golden record FILE` before and `./lexer-golden check FILE` after lexer changes (token digests for every lexer over every tracked file as committed in HEAD, so keep HEAD fixed between the two). `LexerGoldenTest` also feeds hostile input (CRLF, lone CR, unterminated constructs, Unicode) to every lexer on every build.

XML / XHTML: done. Tags, comments, CDATA and instructions are separate JFlex states, so safe points exist only between top-level constructs and a restart always re-lexes a whole construct. The `xhtml.flex` `[^>]*` empty-match warning is fixed (`[^>]+`).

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
- [x] Last four opted in: markdown, properties, yaml (`LineStartJFlexLexer`: restart is told whether it is at a line start, so `^` rules work; safe points record it) and typescript, yaml (`hiddenState()`/`restoreHiddenState()` hook: `regexAllowed`, `lineIndent` are stored in the safe-point state). Every lexer is now incremental. Known soft spot: json `{String} / ws* ":"` and xpath `("map"|"array") / ws* "{"` lookaheads span unbounded whitespace.
- [ ] Tail shifting (optional, only on a real complaint). Measured on 100k lines of Java: edit at start ~14 ms, middle ~9 ms, end <0.01 ms (full re-lex was 50-65 ms). Typical files are well under 1 ms.
  - **Key point: the delta.** Re-lexing already stops early (resync at the first safe point whose `(offset - delta, state)` matches the old one, where `delta = inserted - removed`). Everything after that point is unchanged text moved by exactly `delta`: same types, same lengths, only `start` differs. The remaining cost is just adding `delta` to every later token's start (O(n), allocates new immutable `Token`s).
  - Fix if needed: don't touch the tail. Keep a lazy marker "tokens from index k on are shifted by `delta`" (gap-buffer style) and apply it on read / fold it in when a later edit or read reaches index k. Edit becomes O(1). Needs every `doc.tokens` reader to go through an accessor, and safe points shifted the same way (`SafePoints.shift`).
  - Viewport-lazy lexing does NOT help here: lexing is already short; skipping the shift would leave stale offsets that pair matching, folding and `getTokenAt` all read.
- [ ] Optional: viewport-lazy lexing reusing the safe points (low value, see above).
