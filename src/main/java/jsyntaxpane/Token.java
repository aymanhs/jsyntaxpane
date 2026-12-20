/*
 * Copyright 2008 Ayman Al-Sairafi ayman.alsairafi@gmail.com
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

import java.io.Serializable;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Segment;

/**
 * A Token in a Document.  Tokens do NOT store a reference to the
 * underlying SyntaxDocument, and must generally be obtained from
 * the SyntaxDocument methods.  The reason for not storing the
 * SyntaxDocument is simply for memory, as the number of Tokens
 * per document can be large, you may end up with twice the memory
 * in a SyntaxDocument with Tokens than a simple PlainDocument.
 *
 * Equality and ordering use type, start, length and kind, but not pairValue
 * or symbolFlags.
 *
 * @param type token type
 * @param start starting offset in the document
 * @param length token length
 * @param pairValue positive for an opening token, negative for its matching
 *                  closing token, or zero when not paired
 * @param kind language-specific subtype, or zero for the base type
 * @param symbolFlags optional, combinable symbol hints; zero means unspecified
 * @author Ayman Al-Sairafi
 */
public record Token(TokenType type, int start, int length, byte pairValue, short kind, byte symbolFlags)
        implements Serializable, Comparable<Token> {

    /** The token may declare a symbol. */
    public static final byte SYMBOL_DEFINITION = 1;
    /** The token may refer to a symbol. */
    public static final byte SYMBOL_REFERENCE = 2;
    /** The symbol may be a function. */
    public static final byte SYMBOL_FUNCTION = 4;
    /** The symbol may be a class. */
    public static final byte SYMBOL_CLASS = 8;
    /**
     * Bits 4-7 of the symbol flags hold the outline detail (1..15, 0 for none), see
     * {@link jsyntaxpane.outline.OutlineKind}.
     */
    public static final int OUTLINE_SHIFT = 4;

    /** What outline entry this token declares, or null if it is not the name of a declaration. */
    public jsyntaxpane.outline.OutlineKind outlineKind() {
        return jsyntaxpane.outline.OutlineKind.of(symbolFlags);
    }

    /**
     * Constructs a new token
     */
    public Token(TokenType type, int start, int length) {
        this(type, start, length, (byte) 0, (short) 0, (byte) 0);
    }

    /**
     * Constructs a token, optionally identifying a matching pair.
     */
    public Token(TokenType type, int start, int length, byte pairValue) {
        this(type, start, length, pairValue, (short) 0, (byte) 0);
    }

    @Override
    public boolean equals(Object obj) {
		return obj instanceof Token token
                && this.start == token.start
                && this.length == token.length
                && this.type.equals(token.type)
                && this.kind == token.kind;
    }

    @Override
    public int hashCode() {
        return start;
    }

    @Override
    public String toString() {
        String text = String.format("%s (%d, %d)", type, start, length);
        if (pairValue != 0) {
            text += String.format(" (%d)", pairValue);
        }
        if (kind != 0 || symbolFlags != 0) {
            text += String.format(" [kind=%d, symbolFlags=%d]", kind, Byte.toUnsignedInt(symbolFlags));
        }
        return text;
    }

    @Override
    public int compareTo(Token t) {
        if (this.start != t.start) {
            return (this.start - t.start);
        } else if (this.length != t.length) {
            return (this.length - t.length);
        } else {
            int typeOrder = this.type.compareTo(t.type);
            return typeOrder != 0 ? typeOrder : Short.compare(this.kind, t.kind);
        }
    }

    /**
     * return the end position of the token.
     * @return start + length
     */
    public int end() {
        return start + length;
    }

    /**
     * Get the text of the token from this document
     */
    public CharSequence getText(Document doc) {
        Segment text = new Segment();
        try {
            doc.getText(start, length, text);
        } catch (BadLocationException ex) {
            Logger.getLogger(Token.class.getName()).log(Level.SEVERE, null, ex);
        }
		return text;
    }

    public String getString(Document doc) {
        try {
			return doc.getText(start, length);
        } catch (BadLocationException ex) {
            Logger.getLogger(Token.class.getName()).log(Level.SEVERE, null, ex);
			return "";
        }
    }
}
