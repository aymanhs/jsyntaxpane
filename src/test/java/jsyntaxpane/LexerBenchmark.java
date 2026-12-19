package jsyntaxpane;

import java.io.CharArrayReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.JavaLexer;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Opt-in JFlex benchmark; not part of the ordinary test suite. */
public class LexerBenchmark {
    private static final int[] SIZES = {1000, 10000, 50000, 100000};
    private static final int WINDOW_LINES = 100;
    private static final int WARMUP = 10;
    private static final int SAMPLES = 21;

    @Test
    public void measureRuleLexer() throws Exception {
        RuleLexer.Definition definition = RuleLexerTest.definition("java-like.syntax");
        System.out.printf(Locale.ROOT, "%nJava %s; max heap %d MiB%n",
                System.getProperty("java.version"), Runtime.getRuntime().maxMemory() / (1024 * 1024));
        System.out.println("Java-like rules versus bundled JFlex Java; grammars and token counts differ.");
        System.out.println("Full scan and document insert/remove at midpoint; milliseconds median/max.");
        System.out.println("Three warmups and nine samples; full-lex correctness checked outside timing.");
        for (int lines : new int[] {1000, 10000, 50000}) {
            Sample sample = makeSample(lines);
            measureDocument("rules", lines, sample, definition::newLexer);
            measureDocument("JFlex", lines, sample, JavaLexer::new);
        }
    }

    private static void measureDocument(String label, int lines, Sample sample, Supplier<Lexer> factory)
            throws Exception {
        String text = new String(sample.text);
        Segment input = new Segment(sample.text, 0, sample.text.length);
        Lexer scanner = factory.get();
        SyntaxDocument doc = new SyntaxDocument(factory.get());
        doc.insertString(0, text, null);
        int at = sample.lineStarts[lines / 2] + 4;
        doc.insertString(at, "x", null);
        assertTrue(doc.lastParseIncremental);
        assertMatchesDocument(factory, doc);
        doc.remove(at, 1);
        assertTrue(doc.lastParseIncremental);
        assertMatchesDocument(factory, doc);

        double[] scans = new double[9];
        double[] inserts = new double[9];
        double[] removes = new double[9];
        int tokenCount = 0;
        for (int iteration = -3; iteration < scans.length; iteration++) {
            List<Token> tokens = new ArrayList<>();
            long start = System.nanoTime();
            scanner.parse(input, 0, tokens);
            double scan = (System.nanoTime() - start) / 1_000_000.0;
            start = System.nanoTime();
            doc.insertString(at, "x", null);
            double insert = (System.nanoTime() - start) / 1_000_000.0;
            assertTrue(doc.lastParseIncremental);
            start = System.nanoTime();
            doc.remove(at, 1);
            double remove = (System.nanoTime() - start) / 1_000_000.0;
            assertTrue(doc.lastParseIncremental);
            tokenCount = tokens.size();
            if (iteration >= 0) {
                scans[iteration] = scan;
                inserts[iteration] = insert;
                removes[iteration] = remove;
            }
        }
        assertMatchesDocument(factory, doc);
        Arrays.sort(scans);
        Arrays.sort(inserts);
        Arrays.sort(removes);
        System.out.printf(Locale.ROOT,
                "%5s %6d lines %7d tokens  full %7.2f/%7.2f  insert %7.2f/%7.2f  remove %7.2f/%7.2f%n",
                label, lines, tokenCount, scans[4], scans[8], inserts[4], inserts[8], removes[4], removes[8]);
    }

    private static void assertMatchesDocument(Supplier<Lexer> factory, SyntaxDocument doc) throws Exception {
        String text = doc.getText(0, doc.getLength());
        List<Token> full = new ArrayList<>();
        factory.get().parse(new Segment(text.toCharArray(), 0, text.length()), 0, full);
        assertEquals(full.size(), doc.tokens.size());
        for (int i = 0; i < full.size(); i++) {
            Token expected = full.get(i);
            Token actual = doc.tokens.get(i);
            assertEquals(expected, actual);
            assertEquals(expected.pairValue(), actual.pairValue());
            assertEquals(expected.symbolFlags(), actual.symbolFlags());
        }
    }

    @Test
    public void measureJavaLexer() throws Exception {
        System.out.printf(Locale.ROOT, "%nJava %s; max heap %d MiB%n",
                System.getProperty("java.version"), Runtime.getRuntime().maxMemory() / (1024 * 1024));
        System.out.println("JFlex scanning and token allocation only; milliseconds median/max.");
        System.out.println("Full input remains available; scanning stops after a token reaches the target.");
        System.out.println("Restarts use known-safe line starts, without measuring cache or state recovery.");
        System.out.println("The first 100-line window crosses a comment ending on line 151.");
        System.out.println("Warm-up: 20 full scans plus 10 per scenario; 21 measured samples.");
        Sample warmupSample = makeSample(10000);
        JavaLexer warmupLexer = new JavaLexer();
        for (int i = 0; i < 20; i++) {
            fullScan(warmupLexer, warmupSample.text);
        }
        System.out.printf("%7s %-16s %10s %10s %15s%n", "lines", "scenario", "start", "target", "median/max");

        for (int lines : SIZES) {
            Sample sample = makeSample(lines);
            JavaLexer lexer = new JavaLexer();
            List<Token> full = fullScan(lexer, sample.text);
            int middle = lines / 2;
            int[][] ranges = {
                {0, lines},
                {0, WINDOW_LINES},
                {0, middle + WINDOW_LINES},
                {middle, middle + WINDOW_LINES},
                {lines - WINDOW_LINES, lines}
            };
            String[] names = {"full", "first-window", "through-middle", "restart-middle", "restart-end"};
            for (int i = 0; i < ranges.length; i++) {
                int start = sample.lineStarts[ranges[i][0]];
                int target = sample.lineStarts[ranges[i][1]];
                List<Token> actual = scan(lexer, sample.text, start, target);
                assertMatchesFullScan(full, actual, start, target);
                if (i == 1) {
                    Token last = actual.get(actual.size() - 1);
                    assertEquals(TokenType.COMMENT, last.type());
                    assertTrue(last.end() > target, "The comment crosses the target");
                }
                for (int warmup = 0; warmup < WARMUP; warmup++) {
                    measureScan(lexer, sample.text, start, target, i == 0);
                }
                double[] times = new double[SAMPLES];
                for (int measurement = 0; measurement < SAMPLES; measurement++) {
                    long before = System.nanoTime();
                    List<Token> tokens = measureScan(lexer, sample.text, start, target, i == 0);
                    times[measurement] = (System.nanoTime() - before) / 1_000_000.0;
                    assertEquals(actual.size(), tokens.size());
                }
                Arrays.sort(times);
                System.out.printf(Locale.ROOT, "%7d %-16s %10d %10d %8.3f/%-6.3f%n",
                        lines, names[i], ranges[i][0] + 1, ranges[i][1],
                        times[times.length / 2], times[times.length - 1]);
            }
        }
    }

    private static List<Token> measureScan(JavaLexer lexer, char[] text, int start, int target, boolean full) throws IOException {
        return full ? fullScan(lexer, text) : scan(lexer, text, start, target);
    }

    private static List<Token> fullScan(JavaLexer lexer, char[] text) {
        List<Token> result = new ArrayList<Token>(text.length / 10);
        lexer.parse(new Segment(text, 0, text.length), 0, result);
        return result;
    }

    private static List<Token> scan(JavaLexer lexer, char[] text, int start, int target) throws IOException {
        lexer.yyreset(new CharArrayReader(text, start, text.length - start));
        List<Token> result = new ArrayList<Token>((target - start) / 10);
        for (Token token = lexer.yylex(); token != null; token = lexer.yylex()) {
            result.add(token);
            if (token.end() >= target - start) {
                break;
            }
        }
        return result;
    }

    private static void assertMatchesFullScan(List<Token> full, List<Token> actual, int start, int target) {
        int index = 0;
        for (Token expected : full) {
            if (expected.end() <= start) continue;
            assertTrue(index < actual.size(), "Partial scan ended early");
            Token token = actual.get(index++);
            assertEquals(expected.start(), token.start() + start);
            assertEquals(expected.length(), token.length());
            assertEquals(expected.type(), token.type());
            assertEquals(expected.pairValue(), token.pairValue());
            if (expected.end() >= target) break;
        }
        assertEquals(index, actual.size());
    }

    private static Sample makeSample(int lines) {
        StringBuilder text = new StringBuilder(lines * 42);
        int[] lineStarts = new int[lines + 1];
        for (int line = 0; line < lines; line++) {
            lineStarts[line] = text.length();
            if (line == 50) {
                text.append("/* A multi-line comment");
            } else if (line > 50 && line < 150) {
                text.append(" * Comment content");
            } else if (line == 150) {
                text.append(" */");
            } else {
                text.append("    int value").append(line).append(" = count + 123; // sample");
            }
            if (line + 1 < lines) text.append('\n');
        }
        lineStarts[lines] = text.length();
        return new Sample(text.toString().toCharArray(), lineStarts);
    }

    private static final class Sample {
        final char[] text;
        final int[] lineStarts;

        Sample(char[] text, int[] lineStarts) {
            this.text = text;
            this.lineStarts = lineStarts;
        }
    }
}
