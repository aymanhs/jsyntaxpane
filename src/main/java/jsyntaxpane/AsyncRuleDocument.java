/*
 * Copyright 2008 Ayman Al-Sairafi ayman.alsairafi@gmail.com
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.RuleLexer;

/**
 * An opt-in RuleLexer document that highlights a buffered prefix immediately
 * and finishes lexing a snapshot in the background.
 *
 * <p>All document edits, token queries and {@link #close()} must run on the
 * Swing event-dispatch thread. Painting beyond the completed prefix uses the
 * default style until the background scan completes. Public token queries
 * remain exact and may perform synchronous lexing. Call {@code close} when the
 * document is no longer used to cancel pending work.
 */
public final class AsyncRuleDocument extends SyntaxDocument implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(AsyncRuleDocument.class.getName());
    private static final int BUFFER_LINES = 100;
    private static final int BACKUP_LINES = 2;
    private static final int MAX_FOREGROUND_CHARS = 16384;
    private static final int BACKGROUND_BATCH_LINES = 256;
    private static final int MAX_PENDING_BATCHES = 16;

    /** Property fired on the EDT when more of the document has been highlighted. */
    public static final String HIGHLIGHT_PROGRESS = "highlight-progress";
    /** Property fired on the EDT when background highlighting fails or a new edit clears the failure. */
    public static final String HIGHLIGHT_FAILURE = "highlight-failure";

    private final RuleLexer.Definition definition;
    private final RuleLexer foreground;
    private final Runnable repaint;
    private final Runnable beforeBackground;
    private final SafePoints points = new SafePoints();
    private SwingWorker<Scan, Scan> worker;
    private int revision;
    private int covered;
    private int priority;
    private boolean complete = true;
    private boolean closed;
    private Throwable failure;

    /**
     * Creates a document using a shareable definition and an EDT repaint
     * callback, typically {@code editor::repaint}.
     */
    public AsyncRuleDocument(RuleLexer.Definition definition, Runnable repaint) {
        this(definition, repaint, () -> {});
    }

    AsyncRuleDocument(RuleLexer.Definition definition, Runnable repaint, Runnable beforeBackground) {
        super(Objects.requireNonNull(definition, "definition").newLexer());
        this.definition = definition;
        this.foreground = definition.newLexer();
        this.repaint = Objects.requireNonNull(repaint, "repaint");
        this.beforeBackground = Objects.requireNonNull(beforeBackground, "beforeBackground");
        tokens = new ArrayList<>();
        points.add(0, foreground.initialState());
    }

    @Override
    public void insertString(int offset, String text, AttributeSet attributes) throws BadLocationException {
        requireEdt();
        super.insertString(offset, text, attributes);
    }

    @Override
    public void remove(int offset, int length) throws BadLocationException {
        requireEdt();
        super.remove(offset, length);
    }

    @Override
    public void replace(int offset, int length, String text, AttributeSet attributes) throws BadLocationException {
        requireEdt();
        super.replace(offset, length, text, attributes);
    }

    @Override
    public void doUndo() {
        requireEdt();
        super.doUndo();
    }

    @Override
    public void doRedo() {
        requireEdt();
        super.doRedo();
    }

    @Override
    void parse() {
        reparse(0, 0, 0);
    }

    @Override
    void reparse(int offset, int removed, int inserted) {
        requireEdt();
        cancelWorker();
        revision++;

        int back = getParagraphElement(Math.min(offset, getLength())).getStartOffset();
        for (int i = 0; i < BACKUP_LINES && back > 0; i++) {
            back = getParagraphElement(back - 1).getStartOffset();
        }
        int restart = Math.max(0, points.lowerBound(back) - 1);
        int from = points.offset(restart);
        Object state = points.state(restart);
        lastParseIncremental = from > 0;
        lastLexedFrom = from;
        int first = firstTokenFrom(from);
        tokens.subList(first, tokens.size()).clear();
        points.replace(restart + 1, points.size(), new SafePoints());
        replaceTokenCache(tokens);
        covered = from;

        char[] text = snapshot();
        int target = closed ? text.length : foregroundEnd(from, priorityEnd(Math.max(priority, offset)));
        append(scan(foreground, text, from, state, target, false));
        complete = covered >= text.length;
        if (!complete) startWorker(text, revision);
        clearFailure();
    }

    @Override
    Iterator<Token> getPaintTokens(int start, int end) {
        requireEdt();
        priority = Math.min(end, getLength());
        return super.getTokens(start, end);
    }

    /**
     * Returns only already-highlighted tokens, without starting synchronous
     * lexing. The result can be incomplete while highlighting is in progress.
     */
    public Iterator<Token> getAvailableTokens(int start, int end) {
        requireEdt();
        return super.getTokens(start, end);
    }

    /** Returns the cached token at {@code pos}, or null if not yet highlighted. */
    public Token getAvailableTokenAt(int pos) {
        requireEdt();
        return super.getTokenAt(pos);
    }

    /** Returns the cached token at or immediately before a known caret position. */
    public Token getAvailableTokenAtCaret(int pos) {
        requireEdt();
        if (pos < 0 || pos > getLength() || (pos < getLength() && pos >= covered)) return null;
        Token token = super.getTokenAt(pos);
        return token == null && pos > 0 ? super.getTokenAt(pos - 1) : token;
    }

    /** Returns the cached pair, or null if it is absent or not yet highlighted. */
    public Token getAvailablePairFor(Token token) {
        requireEdt();
        return super.getPairFor(token);
    }

    /** Returns whether the current document revision has been fully highlighted. */
    public boolean isHighlightingComplete() {
        requireEdt();
        return complete;
    }

    /** Returns the most recent background failure, or null; cleared by the next edit. */
    public Throwable getHighlightingFailure() {
        requireEdt();
        return failure;
    }

    @Override
    public Iterator<Token> getTokens(int start, int end) {
        ensureThrough(end);
        return super.getTokens(start, end);
    }

    @Override
    public Token getTokenAt(int pos) {
        if (pos >= 0 && pos < getLength()) ensureThrough(pos + 1);
        else requireEdt();
        return super.getTokenAt(pos);
    }

    @Override
    public Token getNextToken(Token token) {
        requireEdt();
        if (token == null) return null;
        ensureThrough(token.end());
        Token next = super.getNextToken(token);
        if (next == null && !complete) {
            ensureThrough(getLength());
            next = super.getNextToken(token);
        }
        return next;
    }

    @Override
    public Token getPrevToken(Token token) {
        requireEdt();
        if (token != null) ensureThrough(token.end());
        return super.getPrevToken(token);
    }

    @Override
    public Token getPairFor(Token token) {
        requireEdt();
        if (token == null || token.pairValue() == 0) return null;
        ensureThrough(token.end());
        Token pair = super.getPairFor(token);
        if (pair == null && token.pairValue() > 0 && !complete) {
            ensureThrough(getLength());
            pair = super.getPairFor(token);
        }
        return pair;
    }

    @Override
    public synchronized int getBracketDepth(Token token) {
        requireEdt();
        if (token != null) ensureThrough(token.end());
        return super.getBracketDepth(token);
    }

    private void ensureThrough(int end) {
        requireEdt();
        if (!complete && end > covered) {
            cancelWorker();
            revision++;
            char[] text = snapshot();
            int last = points.size() - 1;
            append(scan(foreground, text, covered, points.state(last),
                    Math.min(end, text.length), false));
            complete = covered >= text.length;
            if (!complete && !closed) startWorker(text, revision);
            fireSyntaxPropertyChange(HIGHLIGHT_PROGRESS, null, covered);
            repaint.run();
        }
    }

    private void startWorker(char[] text, int expectedRevision) {
        int from = covered;
        Object state = points.state(points.size() - 1);
        worker = new SwingWorker<>() {
            private final Semaphore pending = new Semaphore(MAX_PENDING_BATCHES);

            @Override
            protected Scan doInBackground() throws InterruptedException {
                beforeBackground.run();
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Lexing interrupted");
                RuleLexer lexer = definition.newLexer();
                class Batch implements IncrementalLexer.LexSink {
                    List<Token> tokens = new ArrayList<>();
                    SafePoints points = new SafePoints();
                    int last = from;
                    int batchStart = from;

                    @Override
                    public boolean token(Token token) {
                        if (Thread.currentThread().isInterrupted()) return false;
                        tokens.add(token);
                        return true;
                    }

                    @Override
                    public void safePoint(int offset, Object nextState) {
                        last = offset;
                        points.add(offset, nextState);
                        if (points.size() >= BACKGROUND_BATCH_LINES || offset - batchStart >= MAX_FOREGROUND_CHARS) {
                            try {
                                pending.acquire();
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                return;
                            }
                            publish(new Scan(tokens, points, last));
                            tokens = new ArrayList<>();
                            points = new SafePoints();
                            batchStart = offset;
                        }
                    }

                    @Override
                    public boolean continueLexing() {
                        return !Thread.currentThread().isInterrupted();
                    }
                }
                Batch batch = new Batch();
                lexer.lex(new Segment(text, 0, text.length), from, state, batch);
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Lexing interrupted");
                return new Scan(batch.tokens, batch.points, batch.last);
            }

            @Override
            protected void process(List<Scan> batches) {
                try {
                    if (isCancelled() || closed || revision != expectedRevision) return;
                    for (Scan batch : batches) append(batch);
                    complete = covered >= text.length;
                    fireSyntaxPropertyChange(HIGHLIGHT_PROGRESS, null, covered);
                    repaint.run();
                } finally {
                    pending.release(batches.size());
                }
            }

            @Override
            protected void done() {
                if (isCancelled() || closed || revision != expectedRevision) return;
                try {
                    Scan result = get();
                    append(result);
                    complete = covered >= text.length;
                    worker = null;
                    fireSyntaxPropertyChange(HIGHLIGHT_PROGRESS, null, covered);
                    repaint.run();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    reportFailure(ex);
                } catch (ExecutionException ex) {
                    reportFailure(ex.getCause());
                } catch (CancellationException ex) {
                    LOG.log(Level.FINE, "Background lexing cancelled", ex);
                }
            }
        };
        worker.execute();
    }

    private Scan scan(RuleLexer lexer, char[] text, int from, Object state, int target, boolean background) {
        List<Token> result = new ArrayList<>();
        SafePoints found = new SafePoints();
        int[] last = {from};
        if (from < target) {
            lexer.lex(new Segment(text, 0, text.length), from, state, new IncrementalLexer.LexSink() {
                @Override
                public boolean token(Token token) {
                    if (background && Thread.currentThread().isInterrupted()) return false;
                    result.add(token);
                    return true;
                }

                @Override
                public void safePoint(int offset, Object nextState) {
                    last[0] = offset;
                    found.add(offset, nextState);
                }

                @Override
                public boolean continueLexing() {
                    return last[0] < target && (!background || !Thread.currentThread().isInterrupted());
                }
            });
        }
        return new Scan(result, found, last[0]);
    }

    private void append(Scan scan) {
        tokens.addAll(scan.tokens());
        for (int i = 0; i < scan.points().size(); i++) {
            points.add(scan.points().offset(i), scan.points().state(i));
        }
        covered = scan.covered();
        replaceTokenCache(tokens);
    }

    private void reportFailure(Throwable cause) {
        worker = null;
        Throwable old = failure;
        failure = cause;
        LOG.log(Level.SEVERE, "Background lexing failed", cause);
        fireSyntaxPropertyChange(HIGHLIGHT_FAILURE, old, cause);
    }

    private void clearFailure() {
        Throwable old = failure;
        failure = null;
        if (old != null) fireSyntaxPropertyChange(HIGHLIGHT_FAILURE, old, null);
    }

    private int firstTokenFrom(int offset) {
        int low = 0;
        int high = tokens.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (tokens.get(mid).start() < offset) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    private int priorityEnd(int position) {
        Element root = getDefaultRootElement();
        int line = root.getElementIndex(Math.min(position, getLength()));
        Element end = root.getElement(Math.min(root.getElementCount() - 1, line + BUFFER_LINES));
        return Math.min(getLength(), end.getEndOffset());
    }

    private int foregroundEnd(int from, int target) {
        int limit = (int) Math.min((long) getLength(), (long) from + MAX_FOREGROUND_CHARS);
        Element root = getDefaultRootElement();
        int line = root.getElementIndex(from);
        int end = from;
        while (line < root.getElementCount() && end < target) {
            int next = Math.min(getLength(), root.getElement(line++).getEndOffset());
            if (next > limit) break;
            end = next;
        }
        return end;
    }

    private char[] snapshot() {
        try {
            return getText(0, getLength()).toCharArray();
        } catch (BadLocationException ex) {
            throw new IllegalStateException("Unable to snapshot document", ex);
        }
    }

    private void cancelWorker() {
        if (worker != null) {
            worker.cancel(true);
            worker = null;
        }
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("AsyncRuleDocument requires the Swing event-dispatch thread");
        }
    }

    @Override
    public void close() {
        requireEdt();
        closed = true;
        revision++;
        cancelWorker();
    }

    private record Scan(List<Token> tokens, SafePoints points, int covered) {}
}
