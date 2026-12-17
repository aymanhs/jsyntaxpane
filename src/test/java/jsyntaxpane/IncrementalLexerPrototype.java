package jsyntaxpane;

import java.io.CharArrayReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.event.DocumentEvent;
import javax.swing.text.BadLocationException;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.JavaLexer;

/** Java-only benchmark experiment, not a general incremental lexer. */
final class IncrementalLexerPrototype implements Lexer {
    private final JavaLexer lexer = new JavaLexer();
    private List<Token> cachedTokens;
    private boolean cachedSimple;
    private int limit;
    private int covered;
    private int editOffset = -1;
    private int lastRestart;

    SyntaxDocument createDocument() {
        cachedTokens = null;
        cachedSimple = false;
        covered = 0;
        editOffset = -1;
        return new TrackedDocument(this);
    }

    void setLimit(int limit) {
        if (limit < 1) throw new IllegalArgumentException("Invalid limit: " + limit);
        this.limit = limit;
    }

    int lastRestart() {
        return lastRestart;
    }

    @Override
    public void parse(Segment segment, int offset, List<Token> tokens) {
        if (offset != 0 || limit < 1) {
            throw new IllegalStateException("The prototype requires an initialized document-start limit");
        }
        boolean simple = isSimple(segment);
        int restart = 0;
        if (simple && cachedSimple && cachedTokens != null && editOffset >= 0
                && editOffset <= covered && editOffset <= segment.count) {
            restart = previousLineStart(segment, editOffset);
            for (Token token : cachedTokens) {
                if (token.end() > restart) break;
                tokens.add(token);
            }
        }
        editOffset = -1;
        lastRestart = restart;
        try {
            lexer.yyreset(new CharArrayReader(segment.array, segment.offset + restart, segment.count - restart));
            for (Token token = lexer.yylex(); token != null; token = lexer.yylex()) {
                Token shifted = new Token(token.type(), token.start() + restart, token.length(), token.pairValue());
                tokens.add(shifted);
                if (shifted.end() >= limit) {
                    covered = Math.min(limit, segment.count);
                    cachedSimple = simple;
                    cachedTokens = tokens;
                    return;
                }
            }
            covered = segment.count;
            cachedSimple = simple;
            cachedTokens = tokens;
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

    private static boolean isSimple(Segment text) {
        int end = text.offset + text.count;
        for (int i = text.offset; i < end; i++) {
            char c = text.array[i];
            if (c == '"' || c == '\'' || c == '\\' || c == '\r'
                    || (c == '/' && i + 1 < end && text.array[i + 1] == '*')) {
                return false;
            }
        }
        return true;
    }

    private static int previousLineStart(Segment text, int offset) {
        int start = offset;
        while (start > 0 && text.array[text.offset + start - 1] != '\n') start--;
        if (start > 0) {
            start--;
            while (start > 0 && text.array[text.offset + start - 1] != '\n') start--;
        }
        return start;
    }

    private static final class TrackedDocument extends SyntaxDocument {
        private final IncrementalLexerPrototype prototype;

        TrackedDocument(IncrementalLexerPrototype prototype) {
            super(prototype);
            this.prototype = prototype;
        }

        @Override
        protected void fireInsertUpdate(DocumentEvent event) {
            prototype.editOffset = event.getOffset();
            super.fireInsertUpdate(event);
        }

        @Override
        protected void fireRemoveUpdate(DocumentEvent event) {
            prototype.editOffset = event.getOffset();
            super.fireRemoveUpdate(event);
        }
    }
}
