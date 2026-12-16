package jsyntaxpane;

import java.io.CharArrayReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.text.BadLocationException;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.JavaLexer;

/** Benchmark-only prototype; it intentionally does not support off-screen queries. */
final class ViewportLexerPrototype implements Lexer {
    private final JavaLexer lexer = new JavaLexer();
    private int limit;
    private int covered;

    void setLimit(int limit) {
        if (limit < 1) throw new IllegalArgumentException("Invalid limit: " + limit);
        this.limit = limit;
    }

    @Override
    public void parse(Segment segment, int offset, List<Token> tokens) {
        if (offset != 0 || limit < 1) {
            throw new IllegalStateException("The prototype requires an initialized document-start limit");
        }
        try {
            lexer.yyreset(new CharArrayReader(segment.array, segment.offset, segment.count));
            for (Token token = lexer.yylex(); token != null; token = lexer.yylex()) {
                tokens.add(token);
                if (token.end() >= limit) {
                    covered = Math.min(limit, segment.count);
                    return;
                }
            }
            covered = segment.count;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    void cover(SyntaxDocument document, int target) throws BadLocationException {
        setLimit(target);
        if (covered >= target) return;
        Segment text = new Segment();
        document.getText(0, document.getLength(), text);
        List<Token> tokens = new ArrayList<Token>(target / 10);
        parse(text, 0, tokens);
        document.tokens = tokens;
    }
}
