package jsyntaxpane.workspace;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Objects;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.text.Segment;
import jsyntaxpane.DefaultSyntaxKit;
import jsyntaxpane.Lexer;
import jsyntaxpane.Token;
import jsyntaxpane.lexers.RuleLexer;
import jsyntaxpane.outline.Outline;
import jsyntaxpane.outline.OutlineBuilder;
import jsyntaxpane.outline.OutlineNode;
import jsyntaxpane.outline.Symbols;

/**
 * The declarations of all the files under a folder: what the grammar-driven outline of each file finds, collected
 * so that a name can be looked up across files. It needs no Swing and no ctags: a file is read, lexed and its
 * outline built exactly as an editor would, without a document.
 *
 * <p>Only files of a language whose grammar has an outline are indexed. The index is built in the background
 * ({@link #start()}) and can be queried while it builds. It then watches the folders and indexes changed files
 * again by itself ({@link Options#watch()}); {@link #refresh(Path)} (a file was saved) and {@link #rescan()} do it
 * on demand, and a query also checks the files it returns.
 *
 * <p>Timings and counts are logged by the logger named after this class: INFO for the start and end of an
 * indexing run (walk, read and lex times, files, symbols, skipped files) and a progress line every few seconds of
 * a long run; FINE for the slowest files; WARNING for a file that failed. {@link #report()} has the last summary.
 */
public final class WorkspaceIndex implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(WorkspaceIndex.class.getName());
    private static final long PROGRESS_LOG_NANOS = TimeUnit.SECONDS.toNanos(5);

    /**
     * How to index.
     *
     * @param ignored      names of files and folders that are skipped wherever they are
     * @param maxFileSize  larger files are not indexed
     * @param maxFiles     the walk stops after this many files (a warning is logged)
     * @param threads      files read and lexed at the same time
     * @param watch        watch the folders for changes and keep the index fresh by itself (see {@link #start()})
     */
    public record Options(Set<String> ignored, long maxFileSize, int maxFiles, int threads, boolean watch) {
        public Options {
            ignored = Set.copyOf(ignored);
            threads = Math.max(1, threads);
        }

        /** With watching on. */
        public Options(Set<String> ignored, long maxFileSize, int maxFiles, int threads) {
            this(ignored, maxFileSize, maxFiles, threads, true);
        }

        public static Options defaults() {
            return new Options(Set.of(".git", ".svn", ".hg", "node_modules", "__pycache__", ".idea", ".vscode",
                    ".DS_Store", "target"), 5L * 1024 * 1024, 200_000,
                    Math.min(4, Runtime.getRuntime().availableProcessors() - 1), true);
        }
    }

    /** Progress and totals, as of now. */
    public record Stats(boolean running, int total, int done, int files, int symbols, long millis) {
    }

    /** Called on the indexing thread when the progress or the content changed (not for every file). */
    public interface Listener {
        void indexChanged(Stats stats);
    }

    private record Found(Path path, long size, long mtime, String type, Lang lang) {
    }

    private record Lang(boolean outline, String family) {
    }

    record FileEntry(long mtime, long size, String type, String family, List<Symbol> symbols) {
    }

    /** How the index is saved between runs. */
    public enum CacheMode {
        /** Saved and used once a build is slow or big ({@link Cache#autoMillis}, {@link Cache#autoFiles}), or once there is a cache. */
        AUTO,
        /** Always saved and used. */
        ON,
        /** Never. */
        OFF
    }

    /**
     * Saving the index to a folder, so that the next start only reads what changed (see {@link IndexCache}).
     *
     * @param mode       when to save; a cache that exists is used unless OFF
     * @param dir        the folder for the cache files; null for none, which is the same as OFF
     * @param autoMillis AUTO: a full build that took longer than this starts the cache
     * @param autoFiles  AUTO: so does one that indexed more files than this
     */
    public record Cache(CacheMode mode, Path dir, long autoMillis, int autoFiles) {
        public static final long DEFAULT_AUTO_MILLIS = 3000;
        public static final int DEFAULT_AUTO_FILES = 20_000;

        public static Cache off() {
            return new Cache(CacheMode.OFF, null, DEFAULT_AUTO_MILLIS, DEFAULT_AUTO_FILES);
        }

        boolean enabled() {
            return mode != CacheMode.OFF && dir != null;
        }
    }

    private final Path root;
    private final Options options;
    private volatile Cache cache = Cache.off();
    private volatile boolean cacheWanted;
    private boolean cacheTried;
    private volatile boolean dirty;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<Path, FileEntry> files = new HashMap<>();
    private final Map<String, List<Symbol>> byName = new HashMap<>();
    private final Map<String, Lang> langs = new ConcurrentHashMap<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ExecutorService coordinator = Executors.newSingleThreadExecutor(daemon("jsyntaxpane-index"));
    private final ExecutorService workers;
    private static final int MAX_WATCHED_FOLDERS = 8000;
    private static final long WATCH_QUIET_MILLIS = 400;
    private final java.util.concurrent.ScheduledExecutorService debounce =
            Executors.newSingleThreadScheduledExecutor(daemon("jsyntaxpane-index-watch-timer"));
    private final Set<Path> changed = new HashSet<>();
    private final Map<java.nio.file.WatchKey, Path> watched = new ConcurrentHashMap<>();
    private boolean overflow;
    private java.nio.file.WatchService watcher;
    private java.util.concurrent.ScheduledFuture<?> flushTask;
    private boolean watchWarned;
    private final ThreadLocal<Map<String, Lexer>> lexers = ThreadLocal.withInitial(HashMap::new);
    private final AtomicInteger total = new AtomicInteger();
    private final AtomicInteger done = new AtomicInteger();
    private volatile boolean running;
    private volatile boolean closed;
    private volatile long runStart;
    private volatile String report = "";
    private volatile int generation;

    public WorkspaceIndex(Path root) {
        this(root, Options.defaults());
    }

    public WorkspaceIndex(Path root, Options options) {
        this.root = root.toAbsolutePath().normalize();
        this.options = options;
        this.workers = Executors.newFixedThreadPool(options.threads(), daemon("jsyntaxpane-index-worker"));
    }

    private static java.util.concurrent.ThreadFactory daemon(String name) {
        AtomicInteger n = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, name + "-" + n.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        };
    }

    public Path root() {
        return root;
    }

    /**
     * The cache settings of the configuration ({@code Index.Cache = auto|on|off}, {@code Index.Cache.Dir},
     * {@code Index.Cache.AutoMillis}, {@code Index.Cache.AutoFiles}); the folder defaults to {@code index} inside
     * the folder given to {@link DefaultSyntaxKit#initKit(Path)}. No folder at all means no cache.
     */
    public static Cache cacheFromConfig() {
        jsyntaxpane.util.Configuration config = DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class);
        String mode = config.getString("Index.Cache", "auto").strip().toLowerCase(Locale.ROOT);
        CacheMode m;
        switch (mode) {
            case "on", "true" -> m = CacheMode.ON;
            case "off", "false" -> m = CacheMode.OFF;
            case "auto" -> m = CacheMode.AUTO;
            default -> {
                LOG.log(Level.WARNING, "Index.Cache = {0}: use auto, on or off; using auto", mode);
                m = CacheMode.AUTO;
            }
        }
        String dir = config.getString("Index.Cache.Dir", "").strip();
        Path folder = !dir.isEmpty() ? Path.of(dir) : DefaultSyntaxKit.getConfigFolder() == null ? null
                : DefaultSyntaxKit.getConfigFolder().resolve("index");
        return new Cache(m, folder, config.getInteger("Index.Cache.AutoMillis", (int) Cache.DEFAULT_AUTO_MILLIS),
                config.getInteger("Index.Cache.AutoFiles", Cache.DEFAULT_AUTO_FILES));
    }

    /** Sets how the index is saved; call before {@link #start()}. */
    public void setCache(Cache cache) {
        this.cache = Objects.requireNonNull(cache, "cache");
    }

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    // ---- building

    /** Indexes the whole folder in the background, replacing what is there. */
    public void start() {
        submit(true);
    }

    /**
     * Looks at the folder again in the background: new and changed files are indexed, deleted ones dropped.
     * Cheap when nothing changed (one walk, no file is read).
     */
    public void rescan() {
        submit(false);
    }

    private void submit(boolean full) {
        if (closed) {
            return;
        }
        int gen = full ? ++generation : generation;
        coordinator.execute(() -> {
            try {
                if (gen == generation && !closed) {
                    build(full, gen);
                }
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Indexing " + root + " failed", ex);
            } finally {
                running = false;
                fire();
            }
        });
    }

    /** Waits until the running and queued indexing is finished; for tests and tools. */
    public boolean awaitIdle(long timeout, TimeUnit unit) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        if (closed) {
            return true;
        }
        coordinator.execute(latch::countDown);
        return latch.await(timeout, unit);
    }

    private void build(boolean full, int gen) {
        running = true;
        runStart = System.nanoTime();
        done.set(0);
        total.set(0);
        fire();
        long t0 = System.nanoTime();
        boolean fromCache = false;
        if (full && !cacheTried) {
            cacheTried = true;
            fromCache = loadCache();
        }
        if (full && !fromCache) {
            LOG.log(Level.INFO, "Indexing {0} with {1} thread(s)", new Object[]{root, options.threads()});
        }
        boolean wholeFolder = full && !fromCache;
        full = wholeFolder;
        Walk walk = walk();
        long walkNanos = System.nanoTime() - t0;
        LOG.log(Level.FINE, "Walked {0}: {1} files, {2} of them in a language with an outline, in {3} ms",
                new Object[]{root, walk.seen, walk.found.size(), ms(walkNanos)});
        if (syncWatches(walk.dirs)) {
            // Catch changes made after the walk but before the new watches were registered.
            rescan();
        }
        if (walk.capped) {
            LOG.log(Level.WARNING, "{0} has more than {1} files: the index stops at the limit", new Object[]{root,
                options.maxFiles()});
        }

        List<Found> todo = new ArrayList<>();
        int removed = 0;
        int unchanged = 0;
        lock.writeLock().lock();
        try {
            if (full) {
                files.clear();
                byName.clear();
                todo.addAll(walk.found);
            } else {
                Set<Path> present = new HashSet<>();
                for (Found f : walk.found) {
                    present.add(f.path);
                    FileEntry e = files.get(f.path);
                    if (e == null || e.mtime != f.mtime || e.size != f.size) {
                        todo.add(f);
                    } else {
                        unchanged++;
                    }
                }
                for (Path p : List.copyOf(files.keySet())) {
                    if (!present.contains(p)) {
                        dropLocked(p);
                        removed++;
                    }
                }
            }
        } finally {
            lock.writeLock().unlock();
        }
        total.set(todo.size());

        Counters c = new Counters();
        CountDownLatch finished = new CountDownLatch(todo.size());
        for (Found f : todo) {
            workers.execute(() -> {
                try {
                    if (gen == generation && !closed) {
                        indexOne(f, c);
                    }
                } finally {
                    done.incrementAndGet();
                    finished.countDown();
                }
            });
        }
        long lastLog = System.nanoTime();
        try {
            while (!finished.await(250, TimeUnit.MILLISECONDS)) {
                fire();
                if (System.nanoTime() - lastLog > PROGRESS_LOG_NANOS) {
                    lastLog = System.nanoTime();
                    LOG.log(Level.INFO, "Indexing {0}: {1}/{2} files, {3} s so far",
                            new Object[]{root, done.get(), todo.size(), seconds(System.nanoTime() - t0)});
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return;
        }

        long wall = System.nanoTime() - t0;
        int fileCount;
        int symbolCount;
        lock.readLock().lock();
        try {
            fileCount = files.size();
            symbolCount = byName.values().stream().mapToInt(List::size).sum();
        } finally {
            lock.readLock().unlock();
        }
        if (fromCache) {
            report = String.format(Locale.ROOT, "Indexed %s from its cache: %,d files, %,d symbols in %s s "
                    + "(%d new or changed, %d removed, %d unchanged; walk %d ms)", root, fileCount, symbolCount,
                    seconds(wall), todo.size(), removed, unchanged, ms(walkNanos));
            LOG.info(report);
        } else if (full) {
            report = String.format(Locale.ROOT, "Indexed %s: %,d files (%.1f MB) in %s s, %,d symbols; walk %d ms, "
                    + "read %d ms + lex %d ms over %d thread(s); skipped %d too large, %d unreadable or binary, "
                    + "%d failed; %,d other files not in a language with an outline",
                    root, c.indexed.get(), c.bytes.get() / 1048576.0, seconds(wall), symbolCount, ms(walkNanos),
                    ms(c.readNanos.get()), ms(c.lexNanos.get()), options.threads(), c.tooLarge.get(),
                    c.unreadable.get(), c.failed.get(), walk.seen - walk.found.size());
            LOG.info(report);
            logSlowest(c);
            if (cache.mode() == CacheMode.AUTO && !cacheWanted && (ms(wall) > cache.autoMillis()
                    || c.indexed.get() > cache.autoFiles())) {
                cacheWanted = true;
                LOG.log(Level.INFO, "{0}: the index took {1} s and has {2} files, so it is saved from now on",
                        new Object[]{root, seconds(wall), c.indexed.get()});
            }
        } else {
            report = String.format(Locale.ROOT, "Rescanned %s: %d new or changed, %d removed, %d unchanged in %d ms "
                    + "(walk %d ms); %,d files, %,d symbols", root, todo.size(), removed, unchanged, ms(wall),
                    ms(walkNanos), fileCount, symbolCount);
            LOG.log(todo.isEmpty() && removed == 0 ? Level.FINE : Level.INFO, report);
        }
        if (wholeFolder || dirty) {
            saveCache();
        }
    }

    // ---- the cache

    /** A fingerprint of what decides the symbols of a file besides its text: the library and the grammars. */
    static String fingerprint() {
        StringBuilder sb = new StringBuilder("1;");
        try {
            Path code = Path.of(WorkspaceIndex.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isDirectory(code)) {
                // classes of a build: the grammars and this class stand for the lot
                try (var grammars = Files.walk(code.resolve("jsyntaxpane"), 1)) {
                    for (Path p : (Iterable<Path>) grammars.filter(x -> x.toString().endsWith(".syntax"))
                            .sorted()::iterator) {
                        sb.append(p.getFileName()).append(Files.getLastModifiedTime(p).toMillis())
                                .append(Files.size(p)).append(';');
                    }
                }
                Path me = code.resolve("jsyntaxpane/workspace/WorkspaceIndex.class");
                if (Files.exists(me)) {
                    sb.append(Files.getLastModifiedTime(me).toMillis());
                }
            } else {
                sb.append(Files.getLastModifiedTime(code).toMillis()).append(':').append(Files.size(code));
            }
        } catch (IOException | java.net.URISyntaxException | RuntimeException ex) {
            sb.append("unknown:").append(System.nanoTime()); // never matches: no cache
        }
        sb.append('|');
        Path folder = DefaultSyntaxKit.getConfigFolder();
        if (folder != null && Files.isDirectory(folder.resolve("grammars"))) {
            try (var user = Files.list(folder.resolve("grammars"))) {
                for (Path p : (Iterable<Path>) user.filter(x -> x.toString().endsWith(".syntax")).sorted()::iterator) {
                    sb.append(p.getFileName()).append(Files.getLastModifiedTime(p).toMillis()).append(Files.size(p))
                            .append(';');
                }
            } catch (IOException ex) {
                sb.append("unreadable");
            }
        }
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash, 0, 12);
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Fills the index from the cache file. Returns true if it did; the build then only looks at what changed. */
    private boolean loadCache() {
        Cache c = cache;
        if (!c.enabled()) {
            return false;
        }
        Path file = IndexCache.fileFor(c.dir(), root);
        long t0 = System.nanoTime();
        Map<Path, FileEntry> loaded = IndexCache.read(file, fingerprint(), root, options.maxFileSize(),
                why -> LOG.log(Level.INFO, "Cache {0} not used: {1}", new Object[]{file, why}));
        if (loaded == null) {
            return false;
        }
        lock.writeLock().lock();
        try {
            files.clear();
            byName.clear();
            for (Map.Entry<Path, FileEntry> e : loaded.entrySet()) {
                files.put(e.getKey(), e.getValue());
                for (Symbol s : e.getValue().symbols()) {
                    byName.computeIfAbsent(s.name(), k -> new ArrayList<>()).add(s);
                }
            }
        } finally {
            lock.writeLock().unlock();
        }
        cacheWanted = true;
        dirty = false;
        LOG.log(Level.INFO, "Loaded {0} files from cache {1} in {2} ms",
                new Object[]{loaded.size(), file, ms(System.nanoTime() - t0)});
        return true;
    }

    private void saveCache() {
        Cache c = cache;
        if (!c.enabled() || !(c.mode() == CacheMode.ON || cacheWanted)) {
            return;
        }
        Path file = IndexCache.fileFor(c.dir(), root);
        long t0 = System.nanoTime();
        Map<Path, FileEntry> snapshot;
        lock.readLock().lock();
        try {
            snapshot = new HashMap<>(files);
            dirty = false;
        } finally {
            lock.readLock().unlock();
        }
        try {
            IndexCache.write(file, fingerprint(), root, options.maxFileSize(), snapshot);
            LOG.log(Level.FINE, "Saved cache {0}: {1} files, {2} KB in {3} ms", new Object[]{file, snapshot.size(),
                Files.size(file) / 1024, ms(System.nanoTime() - t0)});
        } catch (IOException | RuntimeException ex) {
            dirty = true;
            LOG.log(Level.WARNING, "Cannot save the index cache " + file + ": " + ex, ex);
        }
    }

    private void logSlowest(Counters c) {
        if (!LOG.isLoggable(Level.FINE)) {
            return;
        }
        synchronized (c.slowest) {
            c.slowest.sort(Comparator.comparingLong((long[] a) -> -a[0]));
            for (int i = 0; i < Math.min(5, c.slowest.size()); i++) {
                long[] s = c.slowest.get(i);
                LOG.log(Level.FINE, "Slow file: {0} ms for {1} ({2} KB)",
                        new Object[]{ms(s[0]), c.slowestNames.get((int) s[1]), s[2] / 1024});
            }
        }
    }

    private static final class Counters {
        final AtomicInteger indexed = new AtomicInteger();
        final AtomicInteger tooLarge = new AtomicInteger();
        final AtomicInteger unreadable = new AtomicInteger();
        final AtomicInteger failed = new AtomicInteger();
        final AtomicLong bytes = new AtomicLong();
        final AtomicLong readNanos = new AtomicLong();
        final AtomicLong lexNanos = new AtomicLong();
        /** {nanos, index into names, size}, the slowest few kept by trimming now and then. */
        final List<long[]> slowest = new ArrayList<>();
        final List<Path> slowestNames = new ArrayList<>();

        void slow(long nanos, Path path, long size) {
            synchronized (slowest) {
                if (slowest.size() >= 50) {
                    slowest.sort(Comparator.comparingLong((long[] a) -> -a[0]));
                    slowest.subList(10, slowest.size()).clear();
                }
                slowest.add(new long[]{nanos, slowestNames.size(), size});
                slowestNames.add(path);
            }
        }
    }

    private static long ms(long nanos) {
        return TimeUnit.NANOSECONDS.toMillis(nanos);
    }

    private static String seconds(long nanos) {
        return String.format(Locale.ROOT, "%.1f", nanos / 1e9);
    }

    private void indexOne(Found f, Counters c) {
        long t0 = System.nanoTime();
        List<Symbol> symbols = List.of();
        try {
            long r0 = System.nanoTime();
            String text = TextFiles.read(f.path, options.maxFileSize);
            c.readNanos.addAndGet(System.nanoTime() - r0);
            long l0 = System.nanoTime();
            symbols = extract(f.path, text, f.type);
            c.lexNanos.addAndGet(System.nanoTime() - l0);
            c.indexed.incrementAndGet();
            c.bytes.addAndGet(f.size);
        } catch (IOException ex) {
            if (f.size > options.maxFileSize) {
                c.tooLarge.incrementAndGet();
            } else {
                c.unreadable.incrementAndGet();
            }
            LOG.log(Level.FINE, "Not indexed {0}: {1}", new Object[]{f.path, ex.getMessage()});
        } catch (RuntimeException | StackOverflowError ex) {
            if (c.failed.incrementAndGet() <= 5) {
                LOG.log(Level.WARNING, "Cannot index " + f.path, ex);
            } else {
                LOG.log(Level.FINE, "Cannot index " + f.path, ex);
            }
        }
        c.slow(System.nanoTime() - t0, f.path, f.size);
        putFile(f.path, new FileEntry(f.mtime, f.size, f.type, f.lang.family, symbols));
    }

    /** The declarations of a file's text, as the outline of an editor on it would find them. */
    private List<Symbol> extract(Path file, String raw, String type) {
        Lexer lexer = lexers.get().computeIfAbsent(type, DefaultSyntaxKit::createLexer);
        if (lexer == null || lexer.outline() == null) {
            return List.of();
        }
        String text = TextFiles.normalize(raw);
        Segment segment = new Segment(text.toCharArray(), 0, text.length());
        List<Token> tokens = new ArrayList<>();
        lexer.parse(segment, 0, tokens);
        Outline outline = OutlineBuilder.build(lexer.outline(), tokens, segment);
        if (!outline.supported() || outline.roots().isEmpty()) {
            return List.of();
        }
        List<Symbol> out = new ArrayList<>();
        int[] lineStarts = lineStarts(text);
        flatten(file, outline.roots(), "", lineStarts, out);
        return List.copyOf(out);
    }

    private static void flatten(Path file, List<OutlineNode> nodes, String container, int[] lineStarts,
            List<Symbol> out) {
        for (OutlineNode node : nodes) {
            if (!node.name().isEmpty()) {
                int line = Arrays.binarySearch(lineStarts, node.nameStart());
                line = line >= 0 ? line + 1 : -line - 1; // insertion point = number of line starts <= offset
                out.add(new Symbol(file, node.name(), node.kind(), container, line, node.nameStart(),
                        node.nameEnd()));
            }
            flatten(file, node.children(), container.isEmpty() ? node.name() : container + "." + node.name(),
                    lineStarts, out);
        }
    }

    private static int[] lineStarts(CharSequence text) {
        int n = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                n++;
            }
        }
        int[] starts = new int[n];
        int k = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts[k++] = i + 1;
            }
        }
        return starts;
    }

    // ---- watching

    /** Watches the folders of the walk that are not watched yet; stops watching what is gone. */
    private boolean syncWatches(List<Path> dirs) {
        if (!options.watch() || closed) {
            return false;
        }
        try {
            if (watcher == null) {
                watcher = root.getFileSystem().newWatchService();
                Thread t = new Thread(this::watchLoop, "jsyntaxpane-index-watch");
                t.setDaemon(true);
                t.start();
            }
            watched.entrySet().removeIf(entry -> !entry.getKey().isValid());
            Set<Path> have = new java.util.HashSet<>(watched.values());
            int added = 0;
            for (Path dir : dirs) {
                if (have.contains(dir)) {
                    continue;
                }
                if (watched.size() >= MAX_WATCHED_FOLDERS) {
                    if (!watchWarned) {
                        watchWarned = true;
                        LOG.log(Level.WARNING, "{0}: more than {1} folders, not watching the rest; changes there "
                                + "are found when a file is saved, a query returns it or the window gets the focus",
                                new Object[]{root, MAX_WATCHED_FOLDERS});
                    }
                    break;
                }
                try {
                    synchronized (watched) {
                        watched.put(dir.register(watcher, java.nio.file.StandardWatchEventKinds.ENTRY_CREATE,
                                java.nio.file.StandardWatchEventKinds.ENTRY_DELETE,
                                java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY), dir);
                    }
                    added++;
                } catch (IOException | RuntimeException ex) {
                    LOG.log(Level.FINE, "Cannot watch {0}: {1}", new Object[]{dir, ex});
                }
            }
            if (added > 0) {
                LOG.log(Level.FINE, "Watching {0} folders of {1}", new Object[]{watched.size(), root});
            }
            return added > 0;
        } catch (IOException | UnsupportedOperationException | java.nio.file.ClosedWatchServiceException ex) {
            LOG.log(Level.WARNING, "Cannot watch " + root + " for changes: " + ex, ex);
            return false;
        }
    }

    private void watchLoop() {
        java.nio.file.WatchService service = watcher;
        while (!closed) {
            java.nio.file.WatchKey key;
            try {
                key = service.take();
            } catch (InterruptedException | java.nio.file.ClosedWatchServiceException ex) {
                return;
            }
            Path dir;
            synchronized (watched) {
                dir = watched.get(key);
            }
            for (java.nio.file.WatchEvent<?> event : key.pollEvents()) {
                if (event.kind() == java.nio.file.StandardWatchEventKinds.OVERFLOW) {
                    synchronized (changed) {
                        overflow = true;
                    }
                } else if (dir != null && event.context() instanceof Path name) {
                    Path path = dir.resolve(name);
                    if (!ignoredPath(path)) {
                        synchronized (changed) {
                            changed.add(path);
                        }
                    }
                }
            }
            if (!key.reset()) {
                watched.remove(key);
                synchronized (changed) {
                    overflow = true;
                }
            }
            scheduleFlush();
        }
    }

    private boolean ignoredPath(Path p) {
        if (!p.startsWith(root)) {
            return true;
        }
        for (Path part : root.relativize(p)) {
            if (options.ignored().contains(part.toString())) {
                return true;
            }
        }
        return false;
    }

    private synchronized void scheduleFlush() {
        if (closed) {
            return;
        }
        if (flushTask != null) {
            flushTask.cancel(false);
        }
        flushTask = debounce.schedule(() -> coordinator.execute(this::flushChanges), WATCH_QUIET_MILLIS,
                TimeUnit.MILLISECONDS);
    }

    /** Applies what the watcher saw, once things were quiet: files singly, anything structural by a rescan. */
    private void flushChanges() {
        if (closed) {
            return;
        }
        List<Path> paths;
        boolean rescan;
        synchronized (changed) {
            paths = new ArrayList<>(changed);
            changed.clear();
            rescan = overflow;
            overflow = false;
        }
        long t0 = System.nanoTime();
        int refreshed = 0;
        for (Path p : paths) {
            if (Files.isDirectory(p)) {
                rescan = true; // a new folder: its files and its watch
            } else if (Files.exists(p)) {
                if (isNewer(p) && refresh(p)) {
                    refreshed++;
                }
            } else if (isIndexed(p)) {
                refresh(p); // a deleted file
                refreshed++;
            } else {
                rescan = true; // gone, and not a file we knew: maybe a whole folder
            }
        }
        if (rescan) {
            try {
                build(false, generation);
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Indexing " + root + " failed", ex);
            } finally {
                running = false;
                fire();
            }
        } else if (refreshed > 0) {
            LOG.log(Level.FINE, "Watch: {0} changed file(s) of {1} indexed again in {2} ms",
                    new Object[]{refreshed, root, ms(System.nanoTime() - t0)});
        }
    }

    private boolean isIndexed(Path file) {
        lock.readLock().lock();
        try {
            return files.containsKey(file);
        } finally {
            lock.readLock().unlock();
        }
    }

    /** True if the file is not indexed or changed since (the watcher also reports our own reads and saves). */
    private boolean isNewer(Path file) {
        return !isIndexed(file) || stale(file);
    }

    // ---- the folder

    private static final class Walk {
        final List<Found> found = new ArrayList<>();
        final List<Path> dirs = new ArrayList<>();
        int seen;
        boolean capped;
    }

    private Walk walk() {
        Walk w = new Walk();
        try {
            Files.walkFileTree(root, EnumSet.noneOf(java.nio.file.FileVisitOption.class), Integer.MAX_VALUE,
                    new FileVisitor<>() {
                        @Override
                        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                            Path name = dir.getFileName();
                            if (!dir.equals(root) && name != null && options.ignored().contains(name.toString())) {
                                return FileVisitResult.SKIP_SUBTREE;
                            }
                            w.dirs.add(dir);
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            if (!attrs.isRegularFile() || options.ignored().contains(file.getFileName().toString())) {
                                return FileVisitResult.CONTINUE;
                            }
                            if (++w.seen > options.maxFiles()) {
                                w.capped = true;
                                return FileVisitResult.TERMINATE;
                            }
                            String type = ContentTypes.forFile(file);
                            Lang lang = lang(type);
                            if (lang.outline()) {
                                w.found.add(new Found(file, attrs.size(), attrs.lastModifiedTime().toMillis(), type,
                                        lang));
                            }
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFileFailed(Path file, IOException exc) {
                            LOG.log(Level.FINE, "Cannot read {0}: {1}", new Object[]{file, exc});
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                            return FileVisitResult.CONTINUE;
                        }
                    });
        } catch (IOException ex) {
            LOG.log(Level.WARNING, "Cannot walk " + root, ex);
        }
        return w;
    }

    private Lang lang(String type) {
        return langs.computeIfAbsent(type, t -> {
            Lexer lexer = DefaultSyntaxKit.createLexer(t);
            boolean outline = lexer != null && lexer.outline() != null;
            return new Lang(outline, outline ? family(t) : t);
        });
    }

    /** The grammar at the root of an {@code extends} chain, so Java and Groovy share a family, C and C++ too. */
    private static String family(String type) {
        String name = DefaultSyntaxKit.syntaxNameOf(type);
        if (name == null) {
            return type;
        }
        for (int i = 0; i < 8; i++) {
            try {
                String parent = RuleLexer.bundled(name).header().extendsName();
                if (parent == null) {
                    break;
                }
                name = parent.trim();
            } catch (IllegalArgumentException ex) {
                break; // a grammar that was registered from code is not bundled
            }
        }
        return name;
    }

    /** The language family of a file's type, as {@link #usages} compares them; the type itself if unknown. */
    public String familyOf(String contentType) {
        return lang(contentType).family;
    }

    // ---- content

    private void putFile(Path file, FileEntry entry) {
        lock.writeLock().lock();
        try {
            FileEntry old = files.put(file, entry);
            dirty = true;
            if (old != null) {
                removeSymbolsLocked(old);
            }
            for (Symbol s : entry.symbols) {
                byName.computeIfAbsent(s.name(), k -> new ArrayList<>()).add(s);
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    private void dropLocked(Path file) {
        FileEntry old = files.remove(file);
        if (old != null) {
            dirty = true;
            removeSymbolsLocked(old);
        }
    }

    private void removeSymbolsLocked(FileEntry old) {
        Set<String> names = new HashSet<>();
        old.symbols.forEach(s -> names.add(s.name()));
        for (String name : names) {
            List<Symbol> list = byName.get(name);
            if (list != null) {
                list.removeIf(s -> s.file().equals(old.symbols.get(0).file()));
                if (list.isEmpty()) {
                    byName.remove(name);
                }
            }
        }
    }

    /**
     * Indexes one file again now (for example after it was saved), or drops it if it is gone. Does nothing for a
     * file outside the folder or in a language without an outline.
     *
     * @return true if the index changed
     */
    public boolean refresh(Path file) {
        Path p = file.toAbsolutePath().normalize();
        if (!p.startsWith(root) || closed) {
            return false;
        }
        for (Path part : root.relativize(p)) {
            if (options.ignored().contains(part.toString())) {
                return false;
            }
        }
        if (!Files.isRegularFile(p)) {
            lock.writeLock().lock();
            try {
                boolean had = files.containsKey(p);
                dropLocked(p);
                return had;
            } finally {
                lock.writeLock().unlock();
            }
        }
        String type = ContentTypes.forFile(p);
        Lang lang = lang(type);
        if (!lang.outline()) {
            return false;
        }
        try {
            BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class);
            long t0 = System.nanoTime();
            indexOne(new Found(p, a.size(), a.lastModifiedTime().toMillis(), type, lang), new Counters());
            LOG.log(Level.FINE, "Refreshed {0} in {1} ms", new Object[]{p, ms(System.nanoTime() - t0)});
            fire();
            return true;
        } catch (IOException ex) {
            LOG.log(Level.FINE, "Cannot refresh {0}: {1}", new Object[]{p, ex});
            return false;
        }
    }

    private boolean stale(Path file) {
        FileEntry e;
        lock.readLock().lock();
        try {
            e = files.get(file);
        } finally {
            lock.readLock().unlock();
        }
        if (e == null) {
            return false;
        }
        try {
            BasicFileAttributes a = Files.readAttributes(file, BasicFileAttributes.class);
            return a.lastModifiedTime().toMillis() != e.mtime || a.size() != e.size;
        } catch (IOException ex) {
            return true; // gone
        }
    }

    // ---- queries

    public Stats stats() {
        int fileCount;
        int symbolCount;
        lock.readLock().lock();
        try {
            fileCount = files.size();
            symbolCount = byName.values().stream().mapToInt(List::size).sum();
        } finally {
            lock.readLock().unlock();
        }
        return new Stats(running, total.get(), done.get(), fileCount, symbolCount,
                running ? ms(System.nanoTime() - runStart) : 0);
    }

    /** The summary of the last finished run (also logged), or an empty string before one. */
    public String report() {
        return report;
    }

    private void fire() {
        if (listeners.isEmpty()) {
            return;
        }
        Stats s = stats();
        for (Listener l : listeners) {
            try {
                l.indexChanged(s);
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Index listener failed", ex);
            }
        }
    }

    /** The files that have symbols or were indexed, sorted. */
    public List<Path> indexedFiles() {
        lock.readLock().lock();
        try {
            return files.keySet().stream().sorted().toList();
        } finally {
            lock.readLock().unlock();
        }
    }

    /** The symbols declared in a file; empty if it is not indexed. */
    public List<Symbol> symbolsIn(Path file) {
        lock.readLock().lock();
        try {
            FileEntry e = files.get(file.toAbsolutePath().normalize());
            return e == null ? List.of() : e.symbols;
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Where the name is declared, in files of the language family of {@code contentType} (null: any), in no
     * particular order. Files that changed on disk since they were indexed are indexed again first.
     */
    public List<Symbol> definitions(String name, String contentType) {
        List<Symbol> found = lookup(name, contentType);
        Set<Path> checked = new HashSet<>();
        boolean changed = false;
        for (Symbol s : found) {
            if (checked.add(s.file()) && stale(s.file())) {
                changed |= refresh(s.file());
            }
        }
        return changed ? lookup(name, contentType) : found;
    }

    private List<Symbol> lookup(String name, String contentType) {
        String family = contentType == null ? null : familyOf(contentType);
        lock.readLock().lock();
        try {
            List<Symbol> list = byName.get(name);
            if (list == null) {
                return List.of();
            }
            if (family == null) {
                return List.copyOf(list);
            }
            List<Symbol> out = new ArrayList<>();
            for (Symbol s : list) {
                FileEntry e = files.get(s.file());
                if (e != null && family.equals(e.family)) {
                    out.add(s);
                }
            }
            return out;
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Symbols whose name matches the query, best first: exact, prefix, the initials of the words of a camelCase
     * or snake_case name (<code>gdt</code> finds <code>getDefaultToolkit</code>), substring, then letters in order.
     */
    public List<Symbol> search(String query, int limit) {
        String q = query.strip();
        if (q.isEmpty() || limit <= 0) {
            return List.of();
        }
        record Scored(String name, int score) {
        }
        List<Scored> names = new ArrayList<>();
        lock.readLock().lock();
        try {
            for (String name : byName.keySet()) {
                int s = score(q, name);
                if (s >= 0) {
                    names.add(new Scored(name, s));
                }
            }
            names.sort(Comparator.comparingInt((Scored s) -> -s.score).thenComparing(Scored::name));
            List<Symbol> out = new ArrayList<>();
            for (Scored s : names) {
                List<Symbol> list = new ArrayList<>(byName.get(s.name));
                list.sort(Comparator.comparing((Symbol x) -> x.file().toString()).thenComparingInt(Symbol::nameStart));
                for (Symbol sym : list) {
                    out.add(sym);
                    if (out.size() >= limit) {
                        return out;
                    }
                }
            }
            return out;
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Declared names, in files of the language family of {@code contentType}, that the typed prefix completes:
     * it starts the name (ignoring case) or is its camelCase abbreviation. One symbol per name, the names that
     * start with the prefix first, then the shorter ones.
     */
    public List<Symbol> complete(String prefix, String contentType, int limit) {
        if (prefix.isEmpty() || limit <= 0) {
            return List.of();
        }
        String family = familyOf(contentType);
        record Match(Symbol symbol, boolean starts) {
        }
        List<Match> found = new ArrayList<>();
        lock.readLock().lock();
        try {
            for (Map.Entry<String, List<Symbol>> e : byName.entrySet()) {
                String name = e.getKey();
                boolean starts = name.regionMatches(true, 0, prefix, 0, prefix.length());
                if (!starts && !jsyntaxpane.util.StringUtils.camelCaseMatch(name, prefix)) {
                    continue;
                }
                Symbol best = null;
                for (Symbol s : e.getValue()) {
                    FileEntry entry = files.get(s.file());
                    if (entry != null && family.equals(entry.family)
                            && (best == null || s.file().toString().compareTo(best.file().toString()) < 0)) {
                        best = s;
                    }
                }
                if (best != null) {
                    found.add(new Match(best, starts));
                }
            }
        } finally {
            lock.readLock().unlock();
        }
        found.sort(Comparator.comparing((Match m) -> !m.starts).thenComparingInt(m -> m.symbol.name().length())
                .thenComparing(m -> m.symbol.name()));
        List<Symbol> out = new ArrayList<>();
        for (Match m : found.subList(0, Math.min(limit, found.size()))) {
            out.add(m.symbol);
        }
        return out;
    }

    /** How well the query matches the name, or -1. */
    static int score(String query, String name) {
        String q = query.toLowerCase(Locale.ROOT);
        String n = name.toLowerCase(Locale.ROOT);
        if (n.equals(q)) {
            return 2000;
        }
        if (n.startsWith(q)) {
            return 1500 - name.length();
        }
        if (q.length() > 1 && initials(name, q)) {
            return 1200 - name.length();
        }
        int at = n.indexOf(q);
        if (at >= 0) {
            return 1000 - at - name.length();
        }
        int pos = 0;
        for (int i = 0; i < q.length(); i++) {
            pos = n.indexOf(q.charAt(i), pos);
            if (pos < 0) {
                return -1;
            }
            pos++;
        }
        return 300 - name.length();
    }

    /** True if the query's letters are the first letters of successive words of the name, in order. */
    private static boolean initials(String name, String lowerQuery) {
        int k = 0;
        for (int i = 0; i < name.length() && k < lowerQuery.length(); i++) {
            char ch = name.charAt(i);
            boolean start = i == 0 || !Character.isLetterOrDigit(name.charAt(i - 1))
                    || Character.isUpperCase(ch) && Character.isLowerCase(name.charAt(i - 1));
            if (start && Character.toLowerCase(ch) == lowerQuery.charAt(k)) {
                k++;
            }
        }
        return k == lowerQuery.length();
    }

    // ---- usages

    /**
     * Calls {@code sink} for each place a name is used, in the indexed files of the same language family as
     * {@code contentType}: a text search finds the candidate files, then the tokens decide, so comments and
     * strings do not count. Blocks until done, so call it from a background thread; stops when the sink returns
     * false.
     *
     * @param unsaved the current text of files that are open (line ends {@code \n}), used instead of the disk
     * @return the number of files that were looked at
     */
    public int usages(String name, String contentType, Map<Path, String> unsaved, Predicate<SearchHit> sink) {
        String family = familyOf(contentType);
        List<Path> candidates = new ArrayList<>();
        lock.readLock().lock();
        try {
            files.forEach((p, e) -> {
                if (family.equals(e.family)) {
                    candidates.add(p);
                }
            });
        } finally {
            lock.readLock().unlock();
        }
        candidates.sort(Comparator.naturalOrder());
        long t0 = System.nanoTime();
        int scanned = 0;
        int lexed = 0;
        for (Path file : candidates) {
            String text = unsaved.get(file);
            try {
                if (text == null) {
                    text = TextFiles.normalize(TextFiles.read(file, options.maxFileSize));
                }
            } catch (IOException | RuntimeException ex) {
                continue;
            }
            scanned++;
            if (!containsWord(text, name)) {
                continue;
            }
            lexed++;
            if (!usagesIn(file, text, name, ContentTypes.forFile(file), sink)) {
                break;
            }
        }
        LOG.log(Level.FINE, "Usages of {0}: {1} files read, {2} lexed, {3} ms",
                new Object[]{name, scanned, lexed, ms(System.nanoTime() - t0)});
        return scanned;
    }

    private boolean usagesIn(Path file, String text, String name, String type, Predicate<SearchHit> sink) {
        Lexer lexer = lexers.get().computeIfAbsent(type, DefaultSyntaxKit::createLexer);
        if (lexer == null) {
            return true;
        }
        Segment segment = new Segment(text.toCharArray(), 0, text.length());
        List<Token> tokens = new ArrayList<>();
        lexer.parse(segment, 0, tokens);
        int line = 1;
        int lineStart = 0;
        int cursor = 0;
        for (Token t : tokens) {
            if (t.length() != name.length() || !Symbols.isNameLike(t)
                    || !text.startsWith(name, t.start())) {
                continue;
            }
            for (; cursor < t.start(); cursor++) {
                if (text.charAt(cursor) == '\n') {
                    line++;
                    lineStart = cursor + 1;
                }
            }
            int lineEnd = text.indexOf('\n', t.start());
            String lineText = text.substring(lineStart, lineEnd < 0 ? text.length() : lineEnd);
            if (!sink.test(new SearchHit(file, line, t.start() - lineStart, name.length(), lineText))) {
                return false;
            }
        }
        return true;
    }

    /** True if the text has the name as a whole word (letters, digits, {@code _} and {@code $} join words). */
    static boolean containsWord(String text, String name) {
        int from = 0;
        while ((from = text.indexOf(name, from)) >= 0) {
            int end = from + name.length();
            boolean before = from == 0 || !isWordChar(text.charAt(from - 1));
            boolean after = end >= text.length() || !isWordChar(text.charAt(end));
            if (before && after) {
                return true;
            }
            from = end;
        }
        return false;
    }

    private static boolean isWordChar(char ch) {
        return Character.isLetterOrDigit(ch) || ch == '_' || ch == '$';
    }

    @Override
    public void close() {
        if (dirty && !running) {
            saveCache();
        }
        closed = true;
        generation++;
        debounce.shutdownNow();
        try {
            if (watcher != null) {
                watcher.close();
            }
        } catch (IOException ex) {
            LOG.log(Level.FINE, "Cannot close the watcher: {0}", ex);
        }
        coordinator.shutdownNow();
        workers.shutdownNow();
    }
}
