package jsyntaxpane.workspace;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import jsyntaxpane.outline.OutlineKind;

/**
 * The index of a folder saved to disk, so that the next start only has to look at what changed. A plain binary
 * file: a header (format, grammar fingerprint, root, size limit), a string table, then per file its modification
 * time, size, type and symbols. Anything unexpected makes {@link #read} return null, and the index is built as
 * if there were no cache.
 */
final class IndexCache {

    private static final int MAGIC = 0x4A535849; // JSXI
    private static final short VERSION = 1;
    private static final int END = 0x454E4421;

    private IndexCache() {
    }

    /** The cache file for a root inside the folder. */
    static Path fileFor(Path dir, Path root) {
        return dir.resolve(rootKey(root) + ".idx");
    }

    static String rootKey(Path root) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(root.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Strings are written once and referred to by number. */
    private static final class Strings {
        final Map<String, Integer> ids = new HashMap<>();
        final List<String> list = new ArrayList<>();

        int id(String s) {
            Integer i = ids.get(s);
            if (i == null) {
                i = list.size();
                ids.put(s, i);
                list.add(s);
            }
            return i;
        }
    }

    /** Writes the entries to a temporary file and moves it over the cache file. */
    static void write(Path file, String fingerprint, Path root, long maxFileSize,
            Map<Path, WorkspaceIndex.FileEntry> entries) throws IOException {
        Strings strings = new Strings();
        // the body first, as numbers, so the string table is complete when it is written
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream(1 << 20);
        try (DataOutputStream out = new DataOutputStream(body)) {
            out.writeInt(entries.size());
            for (Map.Entry<Path, WorkspaceIndex.FileEntry> e : entries.entrySet()) {
                WorkspaceIndex.FileEntry f = e.getValue();
                out.writeInt(strings.id(root.relativize(e.getKey()).toString()));
                out.writeLong(f.mtime());
                out.writeLong(f.size());
                out.writeInt(strings.id(f.type()));
                out.writeInt(strings.id(f.family()));
                out.writeInt(f.symbols().size());
                for (Symbol s : f.symbols()) {
                    out.writeInt(strings.id(s.name()));
                    out.writeByte(s.kind() == null ? -1 : s.kind().ordinal());
                    out.writeInt(strings.id(s.container()));
                    out.writeInt(s.line());
                    out.writeInt(s.nameStart());
                    out.writeInt(s.nameEnd());
                }
            }
        }
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 16))) {
            out.writeInt(MAGIC);
            out.writeShort(VERSION);
            out.writeUTF(fingerprint);
            out.writeUTF(root.toString());
            out.writeLong(maxFileSize);
            out.writeInt(strings.list.size());
            for (String s : strings.list) {
                writeString(out, s);
            }
            body.writeTo(out);
            out.writeInt(END);
        }
        try {
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Strings may exceed what writeUTF takes (65,535 bytes of UTF-8), so they carry their own length. */
    private static void writeString(DataOutputStream out, String s) throws IOException {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readString(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > (1 << 24)) {
            throw new IOException("bad string length " + n);
        }
        byte[] bytes = new byte[n];
        in.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /**
     * Reads the entries, or returns null if there is no file, it is damaged, or it was made for another format,
     * grammars, root or size limit. {@code why} receives the reason for a rejected file.
     */
    static Map<Path, WorkspaceIndex.FileEntry> read(Path file, String fingerprint, Path root, long maxFileSize,
            java.util.function.Consumer<String> why) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file), 1 << 16))) {
            if (in.readInt() != MAGIC || in.readShort() != VERSION) {
                why.accept("another format");
                return null;
            }
            if (!in.readUTF().equals(fingerprint)) {
                why.accept("the grammars or the library changed");
                return null;
            }
            if (!in.readUTF().equals(root.toString()) || in.readLong() != maxFileSize) {
                why.accept("another root or size limit");
                return null;
            }
            int count = in.readInt();
            if (count < 0) {
                throw new IOException("bad string count");
            }
            String[] strings = new String[count];
            for (int i = 0; i < count; i++) {
                strings[i] = readString(in);
            }
            OutlineKind[] kinds = OutlineKind.values();
            int n = in.readInt();
            Map<Path, WorkspaceIndex.FileEntry> out = new HashMap<>(n * 2);
            for (int i = 0; i < n; i++) {
                Path path = root.resolve(strings[in.readInt()]).normalize();
                long mtime = in.readLong();
                long size = in.readLong();
                String type = strings[in.readInt()];
                String family = strings[in.readInt()];
                int symbolCount = in.readInt();
                List<Symbol> symbols = new ArrayList<>(symbolCount);
                for (int k = 0; k < symbolCount; k++) {
                    String name = strings[in.readInt()];
                    int kind = in.readByte();
                    String container = strings[in.readInt()];
                    int line = in.readInt();
                    int start = in.readInt();
                    int end = in.readInt();
                    symbols.add(new Symbol(path, name, kind < 0 ? null : kinds[kind], container, line, start, end));
                }
                out.put(path, new WorkspaceIndex.FileEntry(mtime, size, type, family, List.copyOf(symbols)));
            }
            if (in.readInt() != END) {
                throw new IOException("no end marker");
            }
            return out;
        } catch (IOException | RuntimeException ex) {
            why.accept("damaged: " + ex);
            return null;
        }
    }
}
