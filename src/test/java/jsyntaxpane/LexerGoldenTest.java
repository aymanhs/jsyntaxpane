package jsyntaxpane;

import jsyntaxpane.lexers.RuleLexer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.TreeSet;
import javax.swing.text.Segment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Guards lexer output when the JFlex version, the .flex files or the lexer
 * base classes change.
 *
 * <p>The always-on test feeds hostile input to every lexer. The golden mode is
 * opt-in (see {@code ./lexer-golden}): it lexes every text file tracked by git,
 * as committed in HEAD, with every lexer and records or compares a digest of the
 * token stream for each pair.
 */
public class LexerGoldenTest {
    static final String[] LEXERS = {"Bash", "C", "Clojure", "Cpp", "DOSBatch", "Go", "Groovy", "Java",
        "JavaScript", "JFlex", "Json", "Kotlin", "Lua", "Markdown", "Properties", "Python", "Ruby",
        "Rust", "Scala", "Sql", "TAL", "Toml", "TypeScript", "XHTML", "Xml", "XPath", "Yaml"};

    private static final String[] HOSTILE = {
        "",
        "a\r\nb\r\n/* c\r\n d */ \"s\r\n' x\r\n",
        "x\ry\rz\r",
        "\u00e9\u4e2d\ud83d\ude00 \"\u00e9\" // \u4e2d\r\n",
        "/* unterminated\n\"unterminated string\n'x\n`raw\n<!-- <![CDATA[ <?pi\n\"\"\"\n---\n```\n[[=\n",
        "\\\n\\\r\n\\",
        "\u0085\u2028\u2029\u000b\u000c\u0000",
        "(((([[[[{{{{))))]]]]}}}}\n<<<>>>\n</\n<a b='c\n",
    };

    @Test
    public void everyLexerSurvivesHostileInput() throws Exception {
        for (String name : LEXERS) {
            for (String text : HOSTILE) {
                List<Token> tokens;
                try {
                    tokens = lex(name, text);
                } catch (Throwable t) {
                    throw new AssertionError(name + " failed on " + text.replace("\r", "\\r").replace("\n", "\\n"), t);
                }
                int end = 0;
                for (Token token : tokens) {
                    assertTrue(token.start() >= end, name + " produced overlapping tokens: " + token);
                    assertTrue(token.length() > 0 && token.end() <= text.length(), name + " token out of range: " + token);
                    end = token.end();
                }
            }
        }
    }

    @Test
    public void golden() throws Exception {
        String record = System.getProperty("golden.record");
        String check = System.getProperty("golden.check");
        Assumptions.assumeTrue(record != null || check != null, "set -Dgolden.record=FILE or -Dgolden.check=FILE");
        List<String> lines = new ArrayList<>();
        for (String path : trackedTextFiles()) {
            String text = new String(gitShow(path), StandardCharsets.UTF_8);
            for (String name : LEXERS) {
                lines.add(name + " " + path + " " + digest(name, text));
            }
        }
        if (record != null) {
            Files.write(Path.of(record), lines);
            System.out.println("Recorded " + lines.size() + " lexer/file digests to " + record);
        }
        if (check != null) {
            TreeSet<String> expected = new TreeSet<>(Files.readAllLines(Path.of(check)));
            TreeSet<String> actual = new TreeSet<>(lines);
            TreeSet<String> missing = new TreeSet<>(expected);
            missing.removeAll(actual);
            TreeSet<String> extra = new TreeSet<>(actual);
            extra.removeAll(expected);
            assertTrue(missing.isEmpty() && extra.isEmpty(), () -> "Token digests differ for " + missing.size()
                    + " lexer/file pairs. First differences (expected):\n"
                    + String.join("\n", missing.stream().limit(20).toList()) + "\n(actual):\n"
                    + String.join("\n", extra.stream().limit(20).toList()));
        }
    }

    private static List<Token> lex(String name, String text) throws Exception {
        Lexer lexer = RuleLexer.bundled(name.toLowerCase(java.util.Locale.ROOT)).newLexer();
        List<Token> tokens = new ArrayList<>();
        lexer.parse(new Segment(text.toCharArray(), 0, text.length()), 0, tokens);
        return tokens;
    }

    private static String digest(String name, String text) throws Exception {
        StringBuilder dump = new StringBuilder();
        List<Token> tokens;
        try {
            tokens = lex(name, text);
        } catch (Throwable t) {
            return "EXC " + t.getClass().getSimpleName();
        }
        for (Token t : tokens) {
            dump.append(t.type()).append(' ').append(t.start()).append(' ')
                    .append(t.length()).append(' ').append(t.pairValue()).append('\n');
        }
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(dump.toString().getBytes(StandardCharsets.UTF_8));
        return tokens.size() + " " + HexFormat.of().formatHex(hash, 0, 8);
    }

    private static List<String> trackedTextFiles() throws IOException, InterruptedException {
        Process process = new ProcessBuilder("git", "ls-files").redirectErrorStream(false).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, process.waitFor(), "git ls-files failed");
        List<String> files = new ArrayList<>();
        for (String path : output.split("\n")) {
            if (!path.isEmpty() && !path.matches(".*\\.(png|gif|jpg|jar|class|form)$")) {
                files.add(path);
            }
        }
        return files;
    }

    private static byte[] gitShow(String path) throws IOException, InterruptedException {
        Process process = new ProcessBuilder("git", "show", "HEAD:" + path).start();
        byte[] bytes = process.getInputStream().readAllBytes();
        process.waitFor();
        return bytes;
    }
}
