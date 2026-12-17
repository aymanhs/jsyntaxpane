# TODO: Modernization

## Worth doing

1. [x] **Script actions dead on JDK 21.** Removed the F12 `insert-date` demo and `insertdate.js` from the Java kit. `ScriptAction` and `ScriptRunnerAction` stay as opt-in extension points (they report a clear error when no engine is present). Optional follow-up: add GraalJS or nashorn-core as an optional dependency.
2. [ ] **JFlex build plugin.** Replace `maven-jflex-plugin` 1.4.3-r1 (unmaintained) with `de.jflex:jflex-maven-plugin` 1.9.x. Also fixes the slow lexer generation.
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
- [ ] Enable `-Xlint:all -Werror`; add Dependabot or `versions:display-plugin-updates`.
- [ ] Review the `commons-lang3` 3.8 dependency (2018); the JDK may cover the few methods used.

## Suggested order

#1, then #2 and #3 together, then the cheap-cleanups batch in one commit.
