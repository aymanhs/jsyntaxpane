package jsyntaxpane.workspace;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import jsyntaxpane.DefaultSyntaxKit;
import jsyntaxpane.outline.OutlineKind;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkspaceIndexTest {

    @TempDir Path dir;
    @TempDir Path cacheDir;

    @BeforeAll
    static void init() {
        DefaultSyntaxKit.initKit();
    }

    private Path write(String rel, String text) throws Exception {
        Path p = dir.resolve(rel);
        Files.createDirectories(p.getParent());
        return Files.writeString(p, text);
    }

    private WorkspaceIndex built() throws Exception {
        WorkspaceIndex index = new WorkspaceIndex(dir, new WorkspaceIndex.Options(
                WorkspaceIndex.Options.defaults().ignored(), 64 * 1024, 1000, 2, false));
        index.start();
        assertTrue(index.awaitIdle(30, TimeUnit.SECONDS));
        return index;
    }

    private static final String SHAPE = "package a;\npublic class Shape {\n  void area() {}\n}\n";
    private static final String USER = "package b;\nclass User {\n  void run() { Shape s = null; s.area(); }\n"
            + "  // Shape in a comment\n  String t = \"Shape in a string\";\n}\n";

    @Test
    void findsDeclarationsAcrossFiles() throws Exception {
        write("a/Shape.java", SHAPE);
        write("b/User.java", USER);
        write("go/main.go", "package main\n\nfunc Shape() {}\n");
        write("notes.txt", "Shape\n");
        try (WorkspaceIndex index = built()) {
            assertEquals(3, index.indexedFiles().size(), "txt has no outline: " + index.indexedFiles());
            List<Symbol> shape = index.definitions("Shape", "text/java");
            assertEquals(1, shape.size(), "only the Java family, not Go: " + shape);
            assertEquals(OutlineKind.CLASS, shape.get(0).kind());
            assertEquals(2, shape.get(0).line());
            assertTrue(shape.get(0).file().endsWith("Shape.java"));
            assertEquals(2, index.definitions("Shape", null).size());
            List<Symbol> area = index.definitions("area", "text/java");
            assertEquals(1, area.size());
            assertEquals("Shape", area.get(0).container());
            assertEquals("Shape.area", area.get(0).qualifiedName());
            assertEquals(3, area.get(0).line());
            assertTrue(index.stats().symbols() >= 5);
            assertFalse(index.report().isEmpty());
        }
    }

    @Test
    void offsetsMatchTheTextAnEditorHolds() throws Exception {
        write("W.java", "\uFEFFpublic class W {\r\n  void go() {}\r\n}\r\n");
        try (WorkspaceIndex index = built()) {
            Symbol go = index.definitions("go", null).get(0);
            String editorText = "public class W {\n  void go() {}\n}\n"; // BOM gone, \n line ends
            assertEquals("go", editorText.substring(go.nameStart(), go.nameEnd()));
            assertEquals(2, go.line());
        }
    }

    @Test
    void ignoredBinaryAndLargeFilesAreSkipped() throws Exception {
        write("node_modules/x/Skip.java", "class Skip {}\n");
        write("Ok.java", "class Ok {}\n");
        Files.write(dir.resolve("Bin.java"), new byte[]{'c', 'l', 0, 'a'});
        write("Big.java", "class Big {}\n" + "// x\n".repeat(20_000));
        try (WorkspaceIndex index = built()) {
            assertEquals(1, index.definitions("Ok", null).size());
            assertTrue(index.definitions("Skip", null).isEmpty());
            assertTrue(index.definitions("Big", null).isEmpty());
            assertTrue(index.report().contains("1 too large"), index.report());
            assertTrue(index.report().contains("1 unreadable or binary"), index.report());
        }
    }

    @Test
    void rescanPicksUpNewChangedAndDeletedFiles() throws Exception {
        Path a = write("A.java", "class A {}\n");
        Path b = write("B.java", "class B {}\n");
        try (WorkspaceIndex index = built()) {
            write("C.java", "class C {}\n");
            Files.writeString(a, "class A2 {}\n");
            Files.setLastModifiedTime(a, FileTime.fromMillis(System.currentTimeMillis() + 5000));
            Files.delete(b);
            index.rescan();
            assertTrue(index.awaitIdle(30, TimeUnit.SECONDS));
            assertEquals(1, index.definitions("C", null).size());
            assertEquals(1, index.definitions("A2", null).size());
            assertTrue(index.definitions("A", null).isEmpty());
            assertTrue(index.definitions("B", null).isEmpty());
            assertTrue(index.report().startsWith("Rescanned"), index.report());
            assertTrue(index.report().contains("2 new or changed, 1 removed"), index.report());
        }
    }

    @Test
    void refreshAndStaleCheckOnQuery() throws Exception {
        Path a = write("A.java", "class A {}\n");
        try (WorkspaceIndex index = built()) {
            Files.writeString(a, "class A {}\nclass Extra {}\n");
            Files.setLastModifiedTime(a, FileTime.fromMillis(System.currentTimeMillis() + 5000));
            // a query for a known name notices that the file changed and reindexes it
            index.definitions("A", null);
            assertEquals(1, index.definitions("Extra", null).size());
            Files.delete(a);
            assertTrue(index.refresh(a));
            assertTrue(index.definitions("Extra", null).isEmpty());
        }
    }

    @Test
    void searchRanksExactPrefixInitialsSubstring() {
        assertTrue(WorkspaceIndex.score("shape", "Shape") > WorkspaceIndex.score("sh", "Shape"));
        assertTrue(WorkspaceIndex.score("sh", "Shape") > WorkspaceIndex.score("sh", "NewShape"));
        assertTrue(WorkspaceIndex.score("gdt", "getDefaultToolkit") > 0);
        assertTrue(WorkspaceIndex.score("gdt", "getDefaultToolkit") > WorkspaceIndex.score("gdt", "xgdtx"));
        assertTrue(WorkspaceIndex.score("ba", "foo_bar") > 0);
        assertEquals(-1, WorkspaceIndex.score("zz", "Shape"));
    }

    @Test
    void searchFindsAcrossFiles() throws Exception {
        write("a/Shape.java", SHAPE);
        write("b/User.java", USER);
        try (WorkspaceIndex index = built()) {
            List<Symbol> found = index.search("sha", 10);
            assertEquals("Shape", found.get(0).name());
            assertEquals(List.of("User", "run"), index.search("u", 10).stream().map(Symbol::name)
                    .filter(n -> n.equals("User") || n.equals("run")).toList());
            assertTrue(index.search("", 10).isEmpty());
            assertEquals(1, index.search("area", 1).size());
        }
    }

    @Test
    void usagesUseTokensNotText() throws Exception {
        write("a/Shape.java", SHAPE);
        write("b/User.java", USER);
        write("go/main.go", "package main\n\nfunc Shape() {}\n");
        try (WorkspaceIndex index = built()) {
            List<SearchHit> hits = new ArrayList<>();
            index.usages("Shape", "text/java", Map.of(), hits::add);
            // the declaration, and the use in User; not the comment, the string or the Go file
            assertEquals(2, hits.size(), hits.toString());
            assertTrue(hits.stream().anyMatch(h -> h.file().endsWith("Shape.java") && h.line() == 2));
            SearchHit use = hits.stream().filter(h -> h.file().endsWith("User.java")).findFirst().orElseThrow();
            assertEquals(3, use.line());
            assertEquals("Shape", use.text().substring(use.column(), use.column() + use.length()));
            // unsaved text of an open file is used instead of the disk
            hits.clear();
            Path user = dir.resolve("b/User.java").toAbsolutePath().normalize();
            index.usages("Shape", "text/java", Map.of(user, "class User { Shape a; Shape b; }\n"), hits::add);
            assertEquals(3, hits.size(), hits.toString());
            // the sink can stop the search
            hits.clear();
            index.usages("Shape", "text/java", Map.of(), h -> {
                hits.add(h);
                return false;
            });
            assertEquals(1, hits.size());
        }
    }

    @Test
    void wordBoundaries() {
        assertTrue(WorkspaceIndex.containsWord("a Shape b", "Shape"));
        assertFalse(WorkspaceIndex.containsWord("MyShape ShapeX Shape_", "Shape"));
        assertTrue(WorkspaceIndex.containsWord("Shape", "Shape"));
    }

    @Test
    void groovyAndJavaShareAFamily() throws Exception {
        write("A.java", "class Dup {}\n");
        write("B.groovy", "class Dup {}\n");
        write("c.c", "struct Dup { int x; };\n");
        try (WorkspaceIndex index = built()) {
            assertEquals(index.familyOf("text/java"), index.familyOf("text/groovy"));
            assertEquals(2, index.definitions("Dup", "text/java").size());
        }
    }

    @Test
    void logsTheRunWithTimings() throws Exception {
        write("A.java", "class A {}\n");
        List<LogRecord> records = new ArrayList<>();
        Handler h = new Handler() {
            @Override public void publish(LogRecord r) { records.add(r); }
            @Override public void flush() { }
            @Override public void close() { }
        };
        Logger log = Logger.getLogger(WorkspaceIndex.class.getName());
        Level old = log.getLevel();
        log.addHandler(h);
        log.setLevel(Level.FINE);
        try (WorkspaceIndex index = built()) {
            assertFalse(index.report().isEmpty());
            String all = records.stream().map(r -> java.text.MessageFormat.format(r.getMessage(),
                    r.getParameters() == null ? new Object[0] : r.getParameters())).reduce("", (x, y) -> x + "\n" + y);
            assertTrue(all.contains("Indexing"), all);
            assertTrue(all.contains("Indexed "), all);
            assertTrue(all.contains("walk ") && all.contains("read ") && all.contains("lex "), all);
            assertTrue(all.contains("Slow file"), all);
        } finally {
            log.removeHandler(h);
            log.setLevel(old);
        }
    }

    private static void eventually(java.util.function.BooleanSupplier condition, String what) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(100);
        }
        fail("Not seen within 10 s: " + what);
    }

    @Test
    void watcherKeepsTheIndexFreshByItself() throws Exception {
        Path a = write("src/A.java", "class A {}\n");
        write("src/sub/B.java", "class B {}\n");
        try (WorkspaceIndex index = new WorkspaceIndex(dir, new WorkspaceIndex.Options(
                WorkspaceIndex.Options.defaults().ignored(), 64 * 1024, 1000, 2, true))) {
            index.start();
            assertTrue(index.awaitIdle(30, TimeUnit.SECONDS));
            assertEquals(1, index.definitions("A", null).size());

            // a new file in a watched folder
            write("src/C.java", "class C {}\n");
            eventually(() -> index.symbolsIn(dir.resolve("src/C.java")).size() == 1, "new file");
            // a changed file (no explicit refresh and no query: only the watcher can notice)
            Files.writeString(a, "class A {}\nclass A2 {}\n");
            Files.setLastModifiedTime(a, FileTime.fromMillis(System.currentTimeMillis() + 5000));
            eventually(() -> index.symbolsIn(a).size() == 2, "changed file");
            // a deleted file
            Files.delete(dir.resolve("src/C.java"));
            eventually(() -> index.symbolsIn(dir.resolve("src/C.java")).isEmpty(), "deleted file");
            // a new folder with a file, then a file in that new folder (it must be watched too)
            write("src/new/D.java", "class D {}\n");
            eventually(() -> index.symbolsIn(dir.resolve("src/new/D.java")).size() == 1, "file in a new folder");
            write("src/new/E.java", "class E {}\n");
            eventually(() -> index.symbolsIn(dir.resolve("src/new/E.java")).size() == 1, "file in the new folder, later");
            // a whole folder removed
            try (var walk = Files.walk(dir.resolve("src/sub"))) {
                for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.delete(p);
                }
            }
            eventually(() -> index.definitions("B", null).isEmpty(), "removed folder");
            write("src/sub/Again.java", "class Again {}\n");
            eventually(() -> index.definitions("Again", null).size() == 1, "recreated folder");
            write("src/sub/Later.java", "class Later {}\n");
            eventually(() -> index.symbolsIn(dir.resolve("src/sub/Later.java")).size() == 1,
                    "file in the recreated folder");
        }
    }

    @Test
    void watcherFindsFilesCreatedBetweenWalkAndWatchRegistration() throws Exception {
        write("src/A.java", "class A {}\n");
        Path first = dir.resolve("src/new/D.java");
        Path later = dir.resolve("src/new/E.java");
        AtomicBoolean created = new AtomicBoolean();
        AtomicReference<Exception> error = new AtomicReference<>();
        Logger log = Logger.getLogger(WorkspaceIndex.class.getName());
        Level old = log.getLevel();
        Handler handler = new Handler() {
            @Override public void publish(LogRecord record) {
                if (record.getMessage().startsWith("Walked ") && Files.exists(first)
                        && created.compareAndSet(false, true)) {
                    try {
                        Files.writeString(later, "class E {}\n");
                    } catch (java.io.IOException ex) {
                        error.set(ex);
                    }
                }
            }
            @Override public void flush() { }
            @Override public void close() { }
        };
        try (WorkspaceIndex index = new WorkspaceIndex(dir, new WorkspaceIndex.Options(
                WorkspaceIndex.Options.defaults().ignored(), 64 * 1024, 1000, 2, true))) {
            index.start();
            assertTrue(index.awaitIdle(30, TimeUnit.SECONDS));
            log.addHandler(handler);
            log.setLevel(Level.FINE);
            write("src/new/D.java", "class D {}\n");
            eventually(created::get, "file created after the walk");
            assertNull(error.get());
            eventually(() -> index.symbolsIn(later).size() == 1, "file created before watch registration");
        } finally {
            log.removeHandler(handler);
            log.setLevel(old);
        }
    }

    @Test
    void ignoredFoldersAreNotWatched() throws Exception {
        write("src/A.java", "class A {}\n");
        Files.createDirectories(dir.resolve("target"));
        try (WorkspaceIndex index = new WorkspaceIndex(dir, new WorkspaceIndex.Options(
                WorkspaceIndex.Options.defaults().ignored(), 64 * 1024, 1000, 2, true))) {
            index.start();
            assertTrue(index.awaitIdle(30, TimeUnit.SECONDS));
            write("target/Gen.java", "class Gen {}\n");
            write("src/B.java", "class B {}\n");
            eventually(() -> index.symbolsIn(dir.resolve("src/B.java")).size() == 1, "watcher is alive");
            assertTrue(index.symbolsIn(dir.resolve("target/Gen.java")).isEmpty());
        }
    }

    private WorkspaceIndex cached(WorkspaceIndex.CacheMode mode, List<String> log) throws Exception {
        WorkspaceIndex index = new WorkspaceIndex(dir, new WorkspaceIndex.Options(
                WorkspaceIndex.Options.defaults().ignored(), 64 * 1024, 1000, 2, false));
        index.setCache(new WorkspaceIndex.Cache(mode, cacheDir, 3000, 20_000));
        Logger logger = Logger.getLogger(WorkspaceIndex.class.getName());
        Handler h = new Handler() {
            @Override public void publish(LogRecord r) {
                log.add(java.text.MessageFormat.format(r.getMessage(), r.getParameters() == null ? new Object[0] : r.getParameters()));
            }
            @Override public void flush() { }
            @Override public void close() { }
        };
        logger.addHandler(h);
        try {
            index.start();
            assertTrue(index.awaitIdle(30, TimeUnit.SECONDS));
        } finally {
            logger.removeHandler(h);
        }
        return index;
    }

    private long cacheFiles() throws Exception {
        try (var s = Files.list(cacheDir)) {
            return s.filter(p -> p.toString().endsWith(".idx")).count();
        }
    }

    @Test
    void cacheIsUsedAndOnlyWhatChangedIsIndexedAgain() throws Exception {
        Path shape = write("a/Shape.java", SHAPE);
        Path user = write("b/User.java", USER);
        write("c/Old.java", "class Old {}\n");
        List<String> log = new ArrayList<>();
        try (WorkspaceIndex first = cached(WorkspaceIndex.CacheMode.ON, log)) {
            assertEquals(3, first.indexedFiles().size());
        }
        assertEquals(1, cacheFiles());
        assertTrue(log.stream().noneMatch(m -> m.contains("from its cache")), log.toString());

        Files.delete(dir.resolve("c/Old.java"));
        Files.writeString(user, USER + "class Added {}\n");
        Files.setLastModifiedTime(user, FileTime.fromMillis(System.currentTimeMillis() + 5000));
        write("d/New.java", "class New {}\n");
        log.clear();
        try (WorkspaceIndex second = cached(WorkspaceIndex.CacheMode.ON, log)) {
            assertTrue(log.stream().anyMatch(m -> m.contains("from its cache") && m.contains("2 new or changed, 1 removed, 1 unchanged")), log.toString());
            assertEquals(1, second.definitions("Shape", "text/java").size());
            assertEquals(OutlineKind.CLASS, second.definitions("Shape", "text/java").get(0).kind());
            assertEquals(shape, second.definitions("Shape", "text/java").get(0).file());
            assertEquals(1, second.definitions("Added", "text/java").size());
            assertEquals(1, second.definitions("New", "text/java").size());
            assertTrue(second.definitions("Old", "text/java").isEmpty());
        }
        // what it saved is what a third start sees
        log.clear();
        try (WorkspaceIndex third = cached(WorkspaceIndex.CacheMode.ON, log)) {
            assertTrue(log.stream().anyMatch(m -> m.contains("0 new or changed, 0 removed, 3 unchanged")), log.toString());
            assertEquals(1, third.definitions("Added", "text/java").size());
        }
    }

    @Test
    void autoStartsOnlyWhenBigOrSlowAndOffNeverSaves() throws Exception {
        write("a/Shape.java", SHAPE);
        try (WorkspaceIndex small = cached(WorkspaceIndex.CacheMode.AUTO, new ArrayList<>())) {
            assertEquals(1, small.indexedFiles().size());
        }
        assertEquals(0, cacheFiles(), "a small folder is not worth a cache");
        try (WorkspaceIndex off = cached(WorkspaceIndex.CacheMode.OFF, new ArrayList<>())) {
            assertEquals(1, off.indexedFiles().size());
        }
        assertEquals(0, cacheFiles());
        WorkspaceIndex big = new WorkspaceIndex(dir, new WorkspaceIndex.Options(
                WorkspaceIndex.Options.defaults().ignored(), 64 * 1024, 1000, 2, false));
        big.setCache(new WorkspaceIndex.Cache(WorkspaceIndex.CacheMode.AUTO, cacheDir, 3000, 0));
        big.start();
        assertTrue(big.awaitIdle(30, TimeUnit.SECONDS));
        big.close();
        assertEquals(1, cacheFiles(), "more files than AutoFiles starts the cache");
        // and from then on it is used
        List<String> log = new ArrayList<>();
        try (WorkspaceIndex again = cached(WorkspaceIndex.CacheMode.AUTO, log)) {
            assertEquals(1, again.indexedFiles().size());
            assertTrue(log.stream().anyMatch(m -> m.contains("from its cache")), log.toString());
        }
    }

    @Test
    void aDamagedOrForeignCacheIsIgnored() throws Exception {
        write("a/Shape.java", SHAPE);
        try (WorkspaceIndex first = cached(WorkspaceIndex.CacheMode.ON, new ArrayList<>())) {
            assertEquals(1, first.indexedFiles().size());
        }
        Path file;
        try (var s = Files.list(cacheDir)) {
            file = s.filter(p -> p.toString().endsWith(".idx")).findFirst().orElseThrow();
        }
        byte[] bytes = Files.readAllBytes(file);
        for (byte[] bad : new byte[][] {java.util.Arrays.copyOf(bytes, bytes.length / 2), new byte[] {1, 2, 3}, new byte[0]}) {
            Files.write(file, bad);
            List<String> log = new ArrayList<>();
            try (WorkspaceIndex index = cached(WorkspaceIndex.CacheMode.ON, log)) {
                assertEquals(1, index.definitions("Shape", "text/java").size());
                assertTrue(log.stream().anyMatch(m -> m.contains("not used")), log.toString());
                assertTrue(log.stream().noneMatch(m -> m.contains("from its cache")), log.toString());
            }
        }
    }
}
