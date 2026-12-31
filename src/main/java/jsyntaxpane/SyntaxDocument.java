/*
 * Copyright 2008 Ayman Al-Sairafi ayman.alsairafi@gmail.com
 * Copyright 2013-2014 Hanns Holger Rutz.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); 
 * you may not use this file except in compliance with the License. 
 * You may obtain a copy of the License 
 *       at http://www.apache.org/licenses/LICENSE-2.0 
 * Unless required by applicable law or agreed to in writing, software 
 * distributed under the License is distributed on an "AS IS" BASIS, 
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. 
 * See the License for the specific language governing permissions and 
 * limitations under the License.  
 */
package jsyntaxpane;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.event.DocumentEvent;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.PlainDocument;
import javax.swing.text.Segment;
import jsyntaxpane.lexers.RuleLexer;

/**
 * A document that supports being highlighted.  The document maintains an
 * internal List of all the Tokens.  The Tokens are updated using
 * a Lexer, passed to it during construction.
 * 
 * @author Ayman Al-Sairafi, Hanns Holger Rutz
 */
public class SyntaxDocument extends PlainDocument {
    public static final String CAN_UNDO = "can-undo";
    public static final String CAN_REDO = "can-redo";
    /** Document property: set to Boolean.TRUE to indent with tab characters. */
    public static final String USE_TABS_PROPERTY = "jsyntaxpane.useTabs";

	Lexer lexer;
	List<Token> tokens;
	/** Nesting depth of each token (parallel to tokens), built lazily, dropped on any token change. */
	private byte[] depths;
	/** The outline built from the current tokens, or null if not built since the last token change. */
	private jsyntaxpane.outline.Outline outline;
	/** The local scopes built from the current tokens, or null if not built since the last token change. */
	private jsyntaxpane.outline.Scopes scopes;
	/** The folds built from the current tokens, or null if not built since the last token change. */
	private java.util.List<jsyntaxpane.fold.Fold> folds;
	CompoundUndoManager undo;

    private final PropertyChangeSupport propSupport;
    private boolean canUndoState = false;
    private boolean canRedoState = false;

	public SyntaxDocument(Lexer lexer) {
		super();
		putProperty(PlainDocument.tabSizeAttribute, 4);
		this.lexer  = lexer;
		undo        = new CompoundUndoManager(this);    // Listen for undo and redo events
        propSupport = new PropertyChangeSupport(this);
	}

	/** Safe points of an {@link IncrementalLexer}, or null when the lexer is not incremental. */
	private SafePoints safePoints;
	/** Lines before an edit that are re-lexed in case a token there depends on text after it. */
	private static final int RESTART_BACKUP_LINES = 2;
	/** Edits larger than this fraction of the document are simply lexed in full. */
	private static final int FULL_LEX_DIVISOR = 2;

	/** Statistics of the last parse, for tests and benchmarks. */
	boolean lastParseIncremental;
	int lastLexedFrom;

	private IncrementalLexer incrementalLexer() {
		return lexer instanceof IncrementalLexer il && il.isIncremental() ? il : null;
	}

	/**
	 * Lexes the entire document and replaces the token list.
	 */
	private void parse() {
		// if we have no lexer, then we must have no tokens...
		if (lexer == null) {
			tokens = null;
			safePoints = null;
			depths = null;
			outline = null;
			scopes = null;
			folds = null;
			return;
		}
		List<Token> toks = new ArrayList<Token>(getLength() / 10);
		long ts = System.nanoTime();
		int len = getLength();
		lastParseIncremental = false;
		lastLexedFrom = 0;
		try {
			Segment seg = new Segment();
			getText(0, getLength(), seg);
			IncrementalLexer il = incrementalLexer();
			if (il == null) {
				safePoints = null;
				lexer.parse(seg, 0, toks);
			} else {
				Object start = il.initialState();
				Collector collector = new Collector(seg, toks, 0, start);
				il.lex(seg, 0, start, collector);
				safePoints = collector.points;
			}
		} catch (BadLocationException ex) {
			log.log(Level.SEVERE, null, ex);
		} finally {
			if (log.isLoggable(Level.FINEST)) {
				log.finest(String.format("Parsed %d in %d ms, giving %d tokens\n",
					len, (System.nanoTime() - ts) / 1000000, toks.size()));
			}
			tokens = toks;
			depths = null;
			outline = null;
			scopes = null;
			folds = null;
		}
	}

	/** Changes the lexer without changing the text or its undo history. */
	void setLexer(Lexer newLexer) {
		writeLock();
		try {
			lexer = newLexer;
			parse();
			jsyntaxpane.fold.FoldModel.resetForSyntaxChange(this);
			DefaultDocumentEvent event = new DefaultDocumentEvent(0, getLength(), DocumentEvent.EventType.CHANGE);
			event.end();
			super.fireChangedUpdate(event);
		} finally {
			writeUnlock();
		}
	}

	/**
	 * Updates the tokens after the text in [offset, offset + removed) was replaced
	 * by {@code inserted} characters. With an {@link IncrementalLexer}, only the
	 * text from an earlier safe point until the lexer is back in step with the
	 * old tokens is lexed again.
	 */
	private void reparse(int offset, int removed, int inserted) {
		IncrementalLexer il = incrementalLexer();
		int len = getLength();
		if (il == null || tokens == null || safePoints == null || safePoints.size() == 0
				|| removed + inserted > Math.max(4096, len / FULL_LEX_DIVISOR)) {
			parse();
			return;
		}
		try {
			CharSequence text;
			if (il instanceof RuleLexer) {
				// Other incremental lexers still receive the complete Segment their API promises.
				text = incrementalText(len);
			} else {
				Segment seg = new Segment();
				getText(0, len, seg);
				text = seg;
			}
			// restart a couple of lines above the edit, at a safe point
			int back = getParagraphElement(offset).getStartOffset();
			for (int i = 0; i < RESTART_BACKUP_LINES && back > 0; i++) {
				back = getParagraphElement(back - 1).getStartOffset();
			}
			int restart = Math.max(0, safePoints.lowerBound(back) - 1);
			int restartOffset = safePoints.offset(restart);
			Object restartState = safePoints.state(restart);

			int delta = inserted - removed;
			Collector collector = new Collector(text, new ArrayList<Token>(), restartOffset, restartState);
			collector.resync = new Resync(offset + inserted, delta, safePoints, safePoints.lowerBound(offset + removed));
			long ts = System.nanoTime();
			if (text instanceof Segment seg) {
				il.lex(seg, restartOffset, restartState, collector);
			} else {
				((LineLexer) il).lexText(text, restartOffset, restartState, collector);
			}

			int firstToken = firstTokenFrom(restartOffset);
			int tailToken;
			int tailPoint;
			if (collector.resyncPoint >= 0) {
				tailPoint = collector.resyncPoint;
				tailToken = firstTokenFrom(safePoints.offset(tailPoint));
			} else {
				tailPoint = safePoints.size();
				tailToken = tokens.size();
			}
			depths = null;
			outline = null;
			scopes = null;
			folds = null;
			tokens.subList(firstToken, tailToken).clear();
			tokens.addAll(firstToken, collector.tokens);
			safePoints.replace(restart, tailPoint, collector.points);
			if (delta != 0 && collector.resyncPoint >= 0) {
				int from = firstToken + collector.tokens.size();
				for (int i = from; i < tokens.size(); i++) {
					Token t = tokens.get(i);
					tokens.set(i, new Token(t.type(), t.start() + delta, t.length(), t.pairValue(),
							t.kind(), t.symbolFlags()));
				}
				safePoints.shift(restart + collector.points.size(), delta);
			}
			lastParseIncremental = true;
			lastLexedFrom = restartOffset;
			if (log.isLoggable(Level.FINEST)) {
				log.finest(String.format("Re-lexed from %d in %d us, %d new tokens\n",
					restartOffset, (System.nanoTime() - ts) / 1000, collector.tokens.size()));
			}
		} catch (BadLocationException | RuntimeException ex) {
			log.log(Level.FINE, "Incremental lexing failed, lexing in full", ex);
			parse();
		}
	}

	/** Reads both sides of the document's gap without copying the entire text. */
	private CharSequence incrementalText(int length) throws BadLocationException {
		Segment first = new Segment();
		first.setPartialReturn(true);
		getText(0, length, first);
		if (first.count == length) {
			return first;
		}
		Segment second = new Segment();
		getText(first.count, length - first.count, second);
		return new SplitText(first, second);
	}

	private record SplitText(Segment first, Segment second) implements CharSequence {
		@Override
		public int length() {
			return first.count + second.count;
		}

		@Override
		public char charAt(int index) {
			Objects.checkIndex(index, length());
			return index < first.count ? first.charAt(index) : second.charAt(index - first.count);
		}

		@Override
		public CharSequence subSequence(int start, int end) {
			Objects.checkFromToIndex(start, end, length());
			if (end <= first.count) {
				return first.subSequence(start, end);
			}
			if (start >= first.count) {
				return second.subSequence(start - first.count, end - first.count);
			}
			char[] chars = new char[end - start];
			int left = first.count - start;
			System.arraycopy(first.array, first.offset + start, chars, 0, left);
			System.arraycopy(second.array, second.offset, chars, left, end - first.count);
			return new Segment(chars, 0, chars.length);
		}

		@Override
		public String toString() {
			return first.toString() + second.toString();
		}
	}

	/** Index of the first token starting at or after the offset. */
	private int firstTokenFrom(int offset) {
		int low = 0;
		int high = tokens.size();
		while (low < high) {
			int mid = (low + high) >>> 1;
			if (tokens.get(mid).start() < offset) {
				low = mid + 1;
			} else {
				high = mid;
			}
		}
		return low;
	}

	/** Where the lexing of an edit may stop because the old tokens are valid again. */
	private record Resync(int newEditEnd, int delta, SafePoints old, int firstOldIndex) {
	}

	/** Gathers tokens and a thinned-out set of safe points (the first one on each line). */
	private static final class Collector implements IncrementalLexer.LexSink {
		final CharSequence text;
		final List<Token> tokens;
		final SafePoints points = new SafePoints();
		Resync resync;
		int resyncPoint = -1;
		private int scanned;
		private boolean lineBreakSeen;

		Collector(CharSequence text, List<Token> tokens, int from, Object state) {
			this.text = text;
			this.tokens = tokens;
			this.scanned = from;
			points.add(from, state);
		}

		@Override
		public boolean token(Token token) {
			if (resyncPoint >= 0) {
				return false;
			}
			tokens.add(token);
			return true;
		}

		@Override
		public void safePoint(int offset, Object state) {
			if (resync != null && offset >= resync.newEditEnd()) {
				int old = resync.old().indexOf(offset - resync.delta());
				if (old >= resync.firstOldIndex() && Objects.equals(state, resync.old().state(old))) {
					resyncPoint = old;
					return;
				}
			}
			for (int i = scanned; i < offset; i++) {
				if (text.charAt(i) == '\n') {
					lineBreakSeen = true;
					break;
				}
			}
			scanned = offset;
			if (lineBreakSeen) {
				points.add(offset, state);
				lineBreakSeen = false;
			}
		}
	}

	@Override
	protected void fireChangedUpdate(DocumentEvent e) {
		parse();
		super.fireChangedUpdate(e);
	}

	@Override
	protected void fireInsertUpdate(DocumentEvent e) {
		reparse(e.getOffset(), 0, e.getLength());
		jsyntaxpane.fold.FoldModel.documentChanged(this, e);
		super.fireInsertUpdate(e);
	}

	@Override
	protected void fireRemoveUpdate(DocumentEvent e) {
		reparse(e.getOffset(), e.getLength(), 0);
		jsyntaxpane.fold.FoldModel.documentChanged(this, e);
		super.fireRemoveUpdate(e);
	}

	/**
	 * Replaces the token with the replacement string
	 */
	public void replaceToken(Token token, String replacement) {
		try {
			replace(token.start(), token.length(), replacement, null);
		} catch (BadLocationException ex) {
			log.log(Level.WARNING, "unable to replace token: " + token, ex);
		}
	}

	/**
	 * This class is used to iterate over tokens between two positions
	 */
	class TokenIterator implements ListIterator<Token> {

		int start;
		int end;
		int ndx = 0;

		private TokenIterator(int start, int end) {
			this.start = start;
			this.end = end;
			if (tokens != null && !tokens.isEmpty()) {
				Token token = new Token(TokenType.COMMENT, start, end - start);
				ndx = Collections.binarySearch(tokens, token);
				// we will probably not find the exact token...
				if (ndx < 0) {
					// so, start from one before the token where we should be...
					// -1 to get the location, and another -1 to go back..
					ndx = (-ndx - 1 - 1 < 0) ? 0 : (-ndx - 1 - 1);
					Token t = tokens.get(ndx);
					// if the prev token does not overlap, then advance one
					if (t.end() <= start) {
						ndx++;
					}

				}
			}
		}

		@Override
		public boolean hasNext() {
			if (tokens == null) {
				return false;
			}
			if (ndx >= tokens.size()) {
				return false;
			}
			Token t = tokens.get(ndx);
            return t.start() < end;
        }

		@Override
		public Token next() {
			return tokens.get(ndx++);
		}

		@Override
		public void remove() {
			throw new UnsupportedOperationException();
		}

		@Override
		public boolean hasPrevious() {
			if (tokens == null) {
				return false;
			}
			if (ndx <= 0) {
				return false;
			}
			Token t = tokens.get(ndx);
            return t.end() > start;
        }

		@Override
		public Token previous() {
			return tokens.get(ndx--);
		}

		@Override
		public int nextIndex() {
			return ndx + 1;
		}

		@Override
		public int previousIndex() {
			return ndx - 1;
		}

		@Override
		public void set(Token e) {
			throw new UnsupportedOperationException();
		}

		@Override
		public void add(Token e) {
			throw new UnsupportedOperationException();
		}
	}

	/**
	 * Returns an iterator of tokens between p0 and p1.
	 * @param start start position for getting tokens
	 * @param end position for last token
	 * @return Iterator for tokens that overall with range from start to end
	 */
	public Iterator<Token> getTokens(int start, int end) {
		return new TokenIterator(start, end);
	}

	/**
	 * Finds the token containing a character offset. The token's start is
	 * inclusive and its end is exclusive. Returns null for un-tokenized text
	 * or an offset outside the document.
	 */
	/**
	 * The outline of the document: its declarations as a tree (see docs/OUTLINE.md). Built when asked and
	 * kept until the next edit; offsets are those of the document now. For a language without an outline,
	 * {@link jsyntaxpane.outline.Outline#supported()} is false.
	 */
	public jsyntaxpane.outline.Outline getOutline() {
		readLock();
		try {
			synchronized (this) {
				if (outline == null) {
					jsyntaxpane.outline.OutlineSpec spec = lexer == null ? null : lexer.outline();
					Segment text = new Segment();
					if (spec != null) {
						try {
							getText(0, getLength(), text);
						} catch (BadLocationException ex) {
							throw new IllegalStateException(ex);
						}
					}
					outline = jsyntaxpane.outline.OutlineBuilder.build(spec, tokens, text);
				}
				return outline;
			}
		} finally {
			readUnlock();
		}
	}

	/**
	 * The local scopes of the document (see {@link jsyntaxpane.outline.Scopes}); built when asked and kept until
	 * the next edit. Empty if the language declares no locals.
	 */
	public jsyntaxpane.outline.Scopes getScopes() {
		readLock();
		try {
			synchronized (this) {
				if (scopes == null) {
					jsyntaxpane.outline.OutlineSpec spec = lexer == null ? null : lexer.outline();
					Segment text = new Segment();
					if (spec != null && spec.locals() != null) {
						try {
							getText(0, getLength(), text);
						} catch (BadLocationException ex) {
							throw new IllegalStateException(ex);
						}
					}
					scopes = jsyntaxpane.outline.Scopes.build(spec, tokens, text, getOutline());
				}
				return scopes;
			}
		} finally {
			readUnlock();
		}
	}

	/** What the language can fold, or null (see {@code jsyntaxpane.fold}). */
	public jsyntaxpane.fold.FoldSpec getFoldSpec() {
		return lexer == null ? null : lexer.fold();
	}

	/**
	 * The regions of the document that can be folded, ordered by header line, at most one per line; empty for
	 * a language without a {@code fold} block. Kept until the next edit.
	 */
	public java.util.List<jsyntaxpane.fold.Fold> getFolds() {
		jsyntaxpane.fold.FoldSpec spec = lexer == null ? null : lexer.fold();
		if (spec == null) {
			return java.util.List.of();
		}
		jsyntaxpane.outline.Outline o = spec.outline() ? getOutline() : null;
		readLock();
		try {
			synchronized (this) {
				if (tokens == null) {
					return java.util.List.of();
				}
				if (folds == null) {
					Segment text = new Segment();
					try {
						getText(0, getLength(), text);
					} catch (BadLocationException ex) {
						throw new IllegalStateException(ex);
					}
					folds = jsyntaxpane.fold.FoldBuilder.build(spec, tokens, text, o);
				}
				return folds;
			}
		} finally {
			readUnlock();
		}
	}

	/**
	 * Nesting depth (0 based) of a bracket token: openers get the depth of the
	 * level they open, closers the depth of the one they close. Unbalanced
	 * closers count as depth 0. Returns 0 for non-bracket tokens.
	 */
	public synchronized int getBracketDepth(Token token) {
		if (tokens == null || token.pairValue() == 0) {
			return 0;
		}
		if (depths == null || depths.length != tokens.size()) {
			byte[] d = new byte[tokens.size()];
			int depth = 0;
			int i = 0;
			for (Token t : tokens) {
				if (t.type() == TokenType.OPERATOR && t.pairValue() != 0) {
					if (t.pairValue() < 0 && depth > 0) {
						depth--;
					}
					d[i] = (byte) Math.min(depth, 127);
					if (t.pairValue() > 0) {
						depth++;
					}
				}
				i++;
			}
			depths = d;
		}
		int ndx = Collections.binarySearch(tokens, token);
		return ndx >= 0 ? depths[ndx] : 0;
	}

	public Token getTokenAt(int pos) {
		if (tokens == null || pos < 0 || pos >= getLength()) {
			return null;
		}
		int low = 0;
		int high = tokens.size() - 1;
		while (low <= high) {
			int mid = low + (high - low) / 2;
			Token token = tokens.get(mid);
			if (pos < token.start()) {
				high = mid - 1;
			} else if (pos >= token.end()) {
				low = mid + 1;
			} else {
				return token;
			}
		}
		return null;
	}

	public Token getWordAt(int offs, Pattern p) {
		Token word = null;
		try {
			Element line = getParagraphElement(offs);
			if (line == null) {
				return null;
			}
			int lineStart = line.getStartOffset();
			int lineEnd = Math.min(line.getEndOffset(), getLength());
			Segment seg = new Segment();
			getText(lineStart, lineEnd - lineStart, seg);
			if (seg.count > 0) {
				// we need to get the word using the words pattern p
				Matcher m = p.matcher(seg);
				int o = offs - lineStart;
				while (m.find()) {
					if (m.start() <= o && o <= m.end()) {
						word = new Token(TokenType.DEFAULT, m.start() + lineStart, m.end() - m.start());
						break;
					}
				}
			}
		} catch (BadLocationException ex) {
			Logger.getLogger(SyntaxDocument.class.getName()).log(Level.SEVERE, null, ex);
		}
        return word;
	}

	/**
	 * Returns the token following the current token, or null.
	 */
	public Token getNextToken(Token tok) {
		int n = indexOfToken(tok);
		if ((n >= 0) && (n < (tokens.size() - 1))) {
			return tokens.get(n + 1);
		} else {
			return null;
		}
	}

	/**
	 * Returns the token prior to the given token, or null.
	 */
	public Token getPrevToken(Token tok) {
		int n = indexOfToken(tok);
		if ((n > 0) && (!tokens.isEmpty())) {
			return tokens.get(n - 1);
		} else {
			return null;
		}
	}

	private int indexOfToken(Token token) {
		if (token == null || tokens == null) {
			return -1;
		}
		int low = 0;
		int high = tokens.size();
		while (low < high) {
			int mid = low + (high - low) / 2;
			if (tokens.get(mid).start() < token.start()) {
				low = mid + 1;
			} else {
				high = mid;
			}
		}
		while (low < tokens.size() && tokens.get(low).start() == token.start()) {
			if (tokens.get(low).equals(token)) {
				return low;
			}
			low++;
		}
		return -1;
	}

	/**
	 * This is used to return the other part of a paired token in the document.
	 * A paired part has token.pairValue() <> 0, and the paired token will
	 * have the negative of t.pairValue().
	 * This method properly handles nestings of same pairValues, but overlaps
	 * are not checked.
	 * if the document does not contain a paired token, then null is returned.
     *
	 * @return the other pair's token, or null if nothing is found.
	 */
	public Token getPairFor(Token t) {
		if (t == null || t.pairValue() == 0) {
			return null;
		}
		Token p = null;
		int ndx = indexOfToken(t);
		if (ndx < 0) {
			return null;
		}
		// w will be similar to a stack. The openners weght is added to it
		// and the closers are subtracted from it (closers are already negative)
		int w = t.pairValue();
		int direction = (t.pairValue() > 0) ? 1 : -1;
		boolean done = false;
		int v = Math.abs(t.pairValue());
		while (!done) {
			ndx += direction;
			if (ndx < 0 || ndx >= tokens.size()) {
				break;
			}
			Token current = tokens.get(ndx);
			if (Math.abs(current.pairValue()) == v) {
				w += current.pairValue();
				if (w == 0) {
					p = current;
					done = true;
				}
			}
		}

		return p;
	}

    // public boolean isDirty() { return dirty; }

    public void setCanUndo(boolean value) {
        if (canUndoState != value) {
            canUndoState = value;
            propSupport.firePropertyChange(CAN_UNDO, !value, value);
        }
    }

    public void setCanRedo(boolean value) {
        if (canRedoState != value) {
            canRedoState = value;
            propSupport.firePropertyChange(CAN_REDO, !value, value);
        }
    }

    public void addPropertyChangeListener(String property, PropertyChangeListener listener) {
        propSupport.addPropertyChangeListener(property, listener);
    }

    public void removePropertyChangeListener(String property, PropertyChangeListener listener) {
        propSupport.removePropertyChangeListener(property, listener);
    }

	/**
	 * Performs an undo action, if possible
	 */
	public void doUndo() {
		if (undo.canUndo()) {
			undo.undo();
			parse();
		}
	}

    public boolean canUndo() {
        return canUndoState; // undo.canUndo();
    }

	/**
	 * Performs a redo action, if possible.
	 */
	public void doRedo() {
		if (undo.canRedo()) {
			undo.redo();
			parse();
		}
	}

    public boolean canRedo() {
        return canRedoState; // undo.canRedo();
    }

    /**
     * Discards all undoable edits
     */
    public void clearUndos() {
        undo.discardAllEdits();
    }

    /**
	 * Returns a matcher that matches the given pattern on the entire document
     *
	 * @return matcher object
	 */
	public Matcher getMatcher(Pattern pattern) {
		return getMatcher(pattern, 0, getLength());
	}

	/**
	 * Returns a matcher that matches the given pattern in the part of the
	 * document starting at offset start.  Note that the matcher will have
	 * offset starting from <code>start</code>
	 *
	 * @return  matcher that <b>MUST</b> be offset by start to get the proper
	 *          location within the document
	 */
	public Matcher getMatcher(Pattern pattern, int start) {
		return getMatcher(pattern, start, getLength() - start);
	}

	/**
	 * Returns a matcher that matches the given pattern in the part of the
	 * document starting at offset start and ending at start + length.
	 * Note that the matcher will have
	 * offset starting from <code>start</code>
	 *
	 * @return matcher that <b>MUST</b> be offset by start to get the proper location within the document
	 */
	public Matcher getMatcher(Pattern pattern, int start, int length) {
		Matcher matcher = null;
		if (getLength() == 0) {
			return null;
		}
		if (start >= getLength()) {
			return null;
		}
		try {
			if (start < 0) {
				start = 0;
			}
			if (start + length > getLength()) {
				length = getLength() - start;
			}
			Segment seg = new Segment();
			getText(start, length, seg);
			matcher = pattern.matcher(seg);
		} catch (BadLocationException ex) {
			log.log(Level.SEVERE, "Requested offset: " + ex.offsetRequested(), ex);
		}
		return matcher;
	}

	/**
	 * Gets the line at given position.  The line returned will NOT include
	 * the line terminator '\n'
	 * @param pos Position (usually from text.getCaretPosition()
	 * @return the STring of text at given position
	 * @throws BadLocationException
	 */
	public String getLineAt(int pos) throws BadLocationException {
		Element e = getParagraphElement(pos);
		Segment seg = new Segment();
		getText(e.getStartOffset(), e.getEndOffset() - e.getStartOffset(), seg);
		char last = seg.last();
		if (last == '\n' || last == '\r') {
			seg.count--;
		}
		return seg.toString();
	}

	/**
	 * Deletes the line at given position
     *
	 * @throws javax.swing.text.BadLocationException
	 */
	public void removeLineAt(int pos)
		throws BadLocationException {
		Element e = getParagraphElement(pos);
		remove(e.getStartOffset(), getElementLength(e));
	}

	/**
	 * Replaces the line at given position with the given string, which can span
	 * multiple lines
     *
	 * @throws javax.swing.text.BadLocationException
	 */
	public void replaceLineAt(int pos, String newLines)
		throws BadLocationException {
		Element e = getParagraphElement(pos);
		replace(e.getStartOffset(), getElementLength(e), newLines, null);
	}

	/*
	 * Helper method to get the length of an element and avoid getting
	 * a too long element at the end of the document
	 */
	private int getElementLength(Element e) {
		int end = e.getEndOffset();
		if (end >= (getLength() - 1)) {
			end--;
		}
		return end - e.getStartOffset();
	}

	/**
	 * Gets the text without the comments. For example for the string
	 * <code>{ // it's a comment</code> this method will return "{ ".
	 * @param aStart start of the text.
	 * @param anEnd end of the text.
	 * @return String for the line without comments (if exists).
	 */
	public String getUncommentedText(int aStart, int anEnd) {
		readLock();
		try {
			StringBuilder result = new StringBuilder();
			Iterator<Token> iter = getTokens(aStart, anEnd);
			while (iter.hasNext()) {
				Token t = iter.next();
				if (!TokenType.isComment(t)) {
					result.append(t.getText(this));
				}
			}
			return result.toString();
		} finally {
			readUnlock();
		}
	}

	/**
	 * Returns the starting position of the line at pos
     *
	 * @return starting position of the line
	 */
	public int getLineStartOffset(int pos) {
		return getParagraphElement(pos).getStartOffset();
	}

	/**
	 * Returns the end position of the line at pos.
	 * Does a bounds check to ensure the returned value does not exceed
	 * document length
	 */
	public int getLineEndOffset(int pos) {
		int end = 0;
		end = getParagraphElement(pos).getEndOffset();
		if (end >= getLength()) {
			end = getLength();
		}
		return end;
	}

	/**
	 * Returns the number of lines in this document
	 */
	public int getLineCount() {
		Element e = getDefaultRootElement();
        return e.getElementCount();
	}

	/**
	 * Returns the line number at given position.  The line numbers are zero based
	 */
	public int getLineNumberAt(int pos) {
        return getDefaultRootElement().getElementIndex(pos);
	}

	@Override
	public String toString() {
		return "SyntaxDocument(" + lexer + ", " + ((tokens == null) ? 0 : tokens.size()) + " tokens)@" +
			hashCode();
	}

	/**
	 * We override this here so that the replace is treated as one operation
	 * by the undomanager
     *
	 * @throws BadLocationException
	 */
	@Override
	public void replace(int offset, int length, String text, AttributeSet attrs) throws BadLocationException {
		remove(offset, length);
		undo.startCombine();
		insertString(offset, text, attrs);
	}

	/**
	 * Runs the edits made by the given action as one undo step.
	 *
	 * @param edits the code that modifies this document
	 */
	public void runAsSingleUndo(Runnable edits) {
		undo.beginGroup();
		try {
			edits.run();
		} finally {
			undo.endGroup();
		}
	}

	/**
	 * Appends the given string to the text of this document.
     *
	 * @return this document
	 */
	public SyntaxDocument append(String str) {
		try {
			insertString(getLength(), str, null);
		} catch (BadLocationException ex) {
			log.log(Level.WARNING, "Error appending str", ex);
		}
		return this;
	}

    // our logger instance...
	private static final Logger log = Logger.getLogger(SyntaxDocument.class.getName());
}
