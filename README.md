# JSyntaxPane

JSyntaxPane is a small Java Swing library for adding syntax highlighting to
`JEditorPane`. Its goal is to make it easy for applications to display and
edit nicely formatted code, without embedding a full-fledged editor.

The original focus was simplicity, a small footprint, and efficiency. Those
remain the goals for any future work on the project.

## Status

This repository carries the original 0.9.6 line plus the 2015-2017 fixes from
Jacob Nordfalk's fork (https://github.com/nordfalk/jsyntaxpane, version 1.1.5):
Sciss's improvements and Java 9 support. Large-document support is still under
consideration. The project has not been actively maintained for many years and
is being revived.

It builds and runs on Java 21 (compiled for Java 8). Remaining modernization
work is tracked in the issues.

## Building and trying the tester

With Maven and JDK 21 installed, choose **Tasks: Run Task** in VS Code and
select **Test** or **Build JAR**. The build also runs the tests.

From a terminal, run `./test` or `./build` instead. The JAR is written to
`target/jsyntaxpane-1.2.0.jar` (the version follows the project version).

The regression tests cover tokenization, editing, search, undo/redo, and
rendering. Tests that initialize an editor kit or require a display are skipped
in headless environments.

To try the tester, run `java -jar target/jsyntaxpane-1.2.0.jar` on a graphical
desktop. Keep `target/lib/` beside the JAR: it contains FlatLaf, used only by
the tester. Applications embedding JSyntaxPane keep their own look and feel.

In the tester, the marker lane is the narrow strip to the left of the line
numbers. Left-click there to toggle a blue circle, or right-click to toggle an
orange square. Clicking the other style replaces the marker. Clicking a line
number still opens Go to Line. Use the bookmark toolbar buttons to move to the
previous or next marker (wrapping at either end), or clear all markers. Markers
survive language and dark-mode changes, but loading another file clears them.

## Localization

The interface follows the Java default locale at startup. English, German,
Czech (`cs`), French (`fr`), Spanish (`es`), Portuguese (`pt`, Brazilian
wording), and Russian (`ru`) resources are included. Missing translations
fall back to English. Set the locale before initializing the editor kits;
existing editors and dialogs do not update when the locale changes.

To try a language in the tester, for example:

```sh
java -Duser.language=fr -jar target/jsyntaxpane-1.2.0.jar
```

Translations use `src/main/resources/jsyntaxpane/Bundle_<language>.properties`
for dialogs and `config_<language>.properties` beside the editor kit's
configuration for menus and tooltips. Bundle files use Unicode escapes for
compatibility with Java 8; configuration files use UTF-8.

## Using JSyntaxPane

JSyntaxPane provides Swing editor kits for several formats, including Java,
JavaScript, Python, C, C++, XML, SQL, Ruby, Scala, Bash, and others. The full
list of content types in this version is in
[`kitsfortypes.properties`](src/main/resources/META-INF/services/jsyntaxpane.kitsfortypes.properties).

Once the library is on your application's classpath, a basic editor can be
configured like this:

```java
import javax.swing.JEditorPane;
import jsyntaxpane.DefaultSyntaxKit;

DefaultSyntaxKit.initKit();
JEditorPane editor = new JEditorPane();
editor.setContentType("text/java");
editor.setText("public class Hello {}");
```

Use the editor in a Swing application as you would any other `JEditorPane`.
The source also includes a `SyntaxTester` demo.

### Gutter markers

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

## History and related work

JSyntaxPane started as a hobby project on
[Google Code](https://code.google.com/archive/p/jsyntaxpane/) and was moved to
GitHub after Google Code shut down. Other commitments left little time to
maintain it, but the project has continued in other hands.

Some related work includes:

- [nordfalk/jsyntaxpane](https://github.com/nordfalk/jsyntaxpane), based on
  the later 0.9.6 branch and incorporating work by Hanns Holger Rutz.
- [dlavor/jsyntaxpane](https://github.com/dlavor/jsyntaxpane), a later fork
  with build and Java compatibility updates.
- [JSyntaxPaneTTx](https://github.com/yoda-vid/jsyntaxpanettx), a fork used by
  the Text Trix editor.
- [JPEXS Free Flash Decompiler](https://github.com/jindrapetrik/jpexs-decompiler),
  which maintains an adapted copy for its application.

## Feedback

If you use JSyntaxPane or would find a maintained version useful, please
[open an issue](https://github.com/aymanhs/jsyntaxpane/issues) and tell us
about your application, the features you need, and the Java versions you
support. Feedback will help determine whether to revive the library and
bring useful work from the various branches together while keeping it small
and easy to embed.

## License

JSyntaxPane is licensed under the
[Apache License, Version 2.0](https://www.apache.org/licenses/LICENSE-2.0).
