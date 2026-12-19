package jsyntaxpane;

import java.io.CharArrayReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.RuleLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Opt-in lexer benchmark; not part of the ordinary test suite. */
public class LexerBenchmark {
    private static final int[] SIZES = {1000, 10000, 50000, 100000};
    private static final int WINDOW_LINES = 100;
    private static final int WARMUP = 10;
    private static final int SAMPLES = 21;

    @Test
    public void measureRuleLexer() throws Exception {
        RuleLexer.Definition definition = RuleLexer.bundled("java");
        System.out.printf(Locale.ROOT, "%nJava %s; max heap %d MiB%n",
                System.getProperty("java.version"), Runtime.getRuntime().maxMemory() / (1024 * 1024));
        System.out.println("The bundled Java grammar.");
        System.out.println("Full scan and document insert/remove at midpoint; milliseconds median/max.");
        System.out.println("Three warmups and nine samples; full-lex correctness checked outside timing.");
        for (int lines : new int[] {1000, 10000, 50000}) {
            Sample sample = makeSample(lines);
            measureDocument("rules", lines, sample, definition::newLexer);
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
