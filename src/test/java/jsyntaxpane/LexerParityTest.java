package jsyntaxpane;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that each migrated language's rule grammar styles source text like its JFlex lexer.
 *
 * <p>The committed samples (src/test/resources/parity/&lt;lang&gt;.sample) must match exactly. To look
 * for differences on real code, run for example
 * {@code ./test -Dtest=LexerParityTest#report -Dparity.lang=rust -Dparity.dir=/usr/src -Dparity.ext=rs}
 * (optional {@code -Dparity.files=2000 -Dparity.show=40}; {@code -Dparity.ignore=REGEX} does not count
 * differences on matching lines, {@code -Dparity.skipfile=REGEX} skips matching files).
 */
public class LexerParityTest {
    /** Languages whose rule grammar must match their JFlex lexer on the committed sample. */
    private static final List<String> MIGRATED = List.of("rust", "sql", "python", "bash", "xhtml", "typescript", "yaml", "json", "properties", "toml", "go", "markdown", "java", "c", "cpp", "kotlin", "javascript");

    @Test
    public void samplesMatchJFlex() throws Exception {
        for (String lang : MIGRATED) {
            String text = new String(getClass().getResourceAsStream("/parity/" + lang + ".sample").readAllBytes(),
                    StandardCharsets.UTF_8);
            LexerParity.Result result = LexerParity.compare(lang, text);
            assertEquals(0, result.differing(), lang + ": " + result.diffs().stream().limit(15).toList());
            assertTrue(result.chars() > 200, lang + " sample is too small to mean anything");
        }
    }

    @Test
    public void report() throws Exception {
        String lang = System.getProperty("parity.lang");
        String dir = System.getProperty("parity.dir");
        Assumptions.assumeTrue(lang != null && dir != null, "set -Dparity.lang and -Dparity.dir to run");
        String ext = System.getProperty("parity.ext", lang);
        int limit = Integer.getInteger("parity.files", 500);
        int show = Integer.getInteger("parity.show", 30);
        List<Path> files = new ArrayList<>();
        Files.walkFileTree(Path.of(dir), new java.nio.file.SimpleFileVisitor<>() {
            @Override
            public java.nio.file.FileVisitResult visitFile(Path file, java.nio.file.attribute.BasicFileAttributes attrs) {
                if (attrs.isRegularFile() && attrs.size() < 400_000 && file.toString().endsWith("." + ext)) {
                    files.add(file);
                }
                return files.size() >= limit ? java.nio.file.FileVisitResult.TERMINATE
                        : java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFileFailed(Path file, IOException ex) {
                return java.nio.file.FileVisitResult.CONTINUE; // unreadable entries are not interesting
            }
        });
        String ignoreRegex = System.getProperty("parity.ignore");
        java.util.regex.Pattern ignore = ignoreRegex == null ? null : java.util.regex.Pattern.compile(ignoreRegex);
        String skipRegex = System.getProperty("parity.skipfile");
        java.util.regex.Pattern skipFile = skipRegex == null ? null : java.util.regex.Pattern.compile(skipRegex);
        LexerParity.Result total = new LexerParity.Result(0, 0, new ArrayList<>());
        List<String> worst = new ArrayList<>();
        int skipped = 0;
        for (Path file : files) {
            String text;
            try {
                text = Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException ex) {
                skipped++;
                continue;
            }
            if (skipFile != null && skipFile.matcher(text).find()) {
                skipped++;
                continue;
            }
            LexerParity.Result result = LexerParity.compare(lang, text, ignore);
            total = new LexerParity.Result(total.chars() + result.chars(), total.differing() + result.differing(),
                    total.diffs(), total.ignored() + result.ignored());
            if (result.differing() > 0) {
                worst.add(String.format("%7d %6.2f%%  %s  first: %s", result.differing(), 100 * result.fraction(),
                        file, result.diffs().get(0)));
            }
        }
        worst.sort(Comparator.reverseOrder());
        System.out.printf("%nParity for %s: %d files (%d unreadable), %d chars, %d differ (%.4f%%), %d ignored, %d files differ%n",
                lang, files.size(), skipped, total.chars(), total.differing(), 100 * total.fraction(), total.ignored(),
                worst.size());
        worst.stream().limit(show).forEach(System.out::println);
    }
}
