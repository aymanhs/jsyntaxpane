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
package jsyntaxpane.components;

import jsyntaxpane.SyntaxStyles;
import jsyntaxpane.actions.ActionUtils;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.beans.PropertyChangeEvent;
import java.awt.Color;
import java.beans.PropertyChangeListener;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JEditorPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.event.CaretEvent;
import javax.swing.event.CaretListener;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Element;
import jsyntaxpane.AsyncRuleDocument;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;
import jsyntaxpane.util.Configuration;

/**
 * Highlights visible occurrences of the token at the caret.
 * 
 * @author Ayman Al-Sairafi
 */
public class TokenMarker implements SyntaxComponent, CaretListener, PropertyChangeListener {

    public static final String DEFAULT_TOKENTYPES = "IDENTIFIER, TYPE, TYPE2, TYPE3";
    public static final String PROPERTY_COLOR = "TokenMarker.Color";
    public static final String PROPERTY_TOKENTYPES = "TokenMarker.TokenTypes";
    private static final Color DEFAULT_COLOR = new Color(0xFFEE66);
    public static final String PROPERTY_DARK_COLOR = "TokenMarker.DarkColor";
    private static final Color DEFAULT_DARK_COLOR = new Color(0x5A4D1E);
    private JEditorPane pane;
    private Set<TokenType> tokenTypes = new HashSet<TokenType>();
    private Markers.SimpleMarker marker;
    private Markers.SimpleMarker darkMarker;
    private JViewport viewport;
    private Document document;
    private boolean installed;
    private boolean refreshPending;
    private final PropertyChangeListener progressListener = e -> scheduleRefresh();
    private final ChangeListener viewportListener = e -> scheduleRefresh();
    private final HierarchyListener hierarchyListener = e -> {
        if ((e.getChangeFlags() & (HierarchyEvent.PARENT_CHANGED
                | HierarchyEvent.DISPLAYABILITY_CHANGED | HierarchyEvent.SHOWING_CHANGED)) != 0) {
            updateViewport();
            scheduleRefresh();
        }
    };
    private final ComponentAdapter componentListener = new ComponentAdapter() {
        @Override public void componentResized(ComponentEvent e) { scheduleRefresh(); }
        @Override public void componentMoved(ComponentEvent e) { scheduleRefresh(); }
        @Override public void componentShown(ComponentEvent e) { scheduleRefresh(); }
        @Override public void componentHidden(ComponentEvent e) { scheduleRefresh(); }
    };
    private final DocumentListener documentListener = new DocumentListener() {
        @Override public void insertUpdate(DocumentEvent e) { scheduleRefresh(); }
        @Override public void removeUpdate(DocumentEvent e) { scheduleRefresh(); }
        @Override public void changedUpdate(DocumentEvent e) { scheduleRefresh(); }
    };

    /**
     * Constructs a new Token highlighter
     */
    public TokenMarker() {
    }

    @Override
    public void caretUpdate(CaretEvent e) {
        scheduleRefresh();
    }

    public void markTokenAt(int pos) {
        if (pane == null) {
            return;
        }
        SyntaxDocument doc = ActionUtils.getSyntaxDocument(pane);
        removeMarkers();
        if (doc != null) {
            Token token = Markers.tokenAtCaret(doc, pos);
            if (token != null && tokenTypes.contains(token.type())) {
                addMarkers(token);
            }
        }
    }

    /**
     * removes all markers from the pane.
     */
    public void removeMarkers() {
        Markers.removeMarkers(pane, marker);
    }

    /**
     * Adds highlights for the visible portions of matching tokens.
     */
    void addMarkers(Token tok) {
        SyntaxDocument sDoc = (SyntaxDocument) pane.getDocument();
        Rectangle visible = pane.getVisibleRect();
        if (visible.isEmpty()) {
            return;
        }
        sDoc.readLock();
        try {
            String text = tok.getText(sDoc).toString();
            Element lines = sDoc.getDefaultRootElement();
            int bottom = visible.y + visible.height;
            for (int y = Math.max(visible.y, pane.getInsets().top); y < bottom;) {
                int left = pane.viewToModel2D(new Point2D.Double(visible.x, y));
                int right = pane.viewToModel2D(new Point2D.Double(visible.x + visible.width - 1, y));
                if (left < 0 || right < 0) {
                    break;
                }
                Rectangle2D row = pane.modelToView2D(left);
                if (row == null || row.getMaxY() <= y) {
                    break;
                }
                Element line = lines.getElement(lines.getElementIndex(left));
                int start = Math.max(line.getStartOffset(), Math.min(left, right) - 1);
                int end = Math.min(Math.min(sDoc.getLength(), line.getEndOffset() - 1),
                        Math.max(left, right) + 1);
                Iterator<Token> it = sDoc instanceof AsyncRuleDocument async
                        ? async.getAvailableTokens(start, end) : sDoc.getTokens(start, end);
                while (it.hasNext()) {
                    Token nextToken = it.next();
                    if (nextToken.length() != tok.length()
                            || !text.contentEquals(nextToken.getText(sDoc))) {
                        continue;
                    }
                    int from = Math.max(start, nextToken.start());
                    int to = Math.min(end, nextToken.end());
                    if (from < to && intersectsVisibleRow(from, to, row, visible)) {
                        Markers.markText(pane, from, to, marker);
                    }
                }
                y = Math.max(y + 1, (int) Math.ceil(row.getMaxY()));
            }
        } catch (BadLocationException ex) {
            LOG.log(Level.WARNING, "Unable to locate visible tokens", ex);
        } finally {
            sDoc.readUnlock();
        }
    }

    private boolean intersectsVisibleRow(int start, int end, Rectangle2D row, Rectangle visible)
            throws BadLocationException {
        Rectangle2D first = pane.modelToView2D(start);
        Rectangle2D last = pane.modelToView2D(end);
        if (first == null || last == null) {
            return false;
        }
        if (first.getY() != last.getY()) {
            return first.getY() <= row.getY() && last.getY() >= row.getY();
        }
        return first.getY() == row.getY()
                && Math.max(first.getX(), last.getX()) > visible.getMinX()
                && Math.min(first.getX(), last.getX()) < visible.getMaxX();
    }

    private void updateViewport() {
        JViewport next = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, pane);
        if (viewport != next) {
            if (viewport != null) {
                viewport.removeChangeListener(viewportListener);
            }
            viewport = next;
            if (viewport != null) {
                viewport.addChangeListener(viewportListener);
            }
        }
    }

    private void setDocument(Document next) {
        if (document != null) {
            document.removeDocumentListener(documentListener);
            if (document instanceof AsyncRuleDocument async) {
                async.removePropertyChangeListener(AsyncRuleDocument.HIGHLIGHT_PROGRESS, progressListener);
            }
        }
        document = next;
        if (document != null) {
            document.addDocumentListener(documentListener);
            if (document instanceof AsyncRuleDocument async) {
                async.addPropertyChangeListener(AsyncRuleDocument.HIGHLIGHT_PROGRESS, progressListener);
            }
        }
    }

    private void scheduleRefresh() {
        if (!installed || refreshPending) {
            return;
        }
        refreshPending = true;
        SwingUtilities.invokeLater(() -> {
            refreshPending = false;
            if (installed) {
                markTokenAt(pane.getCaretPosition());
            }
        });
    }

    @Override
    public void config(Configuration config) {
        Color markerColor = config.getColor(
                PROPERTY_COLOR, DEFAULT_COLOR);
        this.marker = new Markers.SimpleMarker(markerColor);
        this.darkMarker = new Markers.SimpleMarker(
                config.getColor(PROPERTY_DARK_COLOR, DEFAULT_DARK_COLOR));
        String types = config.getString(
                PROPERTY_TOKENTYPES, DEFAULT_TOKENTYPES);

        for (String type : types.split("\\s*,\\s*")) {
            try {
                TokenType tt = TokenType.valueOf(type);
                tokenTypes.add(tt);
            } catch (IllegalArgumentException e) {
                LOG.warning("Error in setting up TokenMarker " +
                        " - Invalid TokenType: " + type);
            }

        }
    }

    @Override
    public void install(JEditorPane editor) {
        this.pane = editor;
        if (SyntaxStyles.isDark(editor.getBackground())) {
            marker = darkMarker;
        }
        installed = true;
        pane.addCaretListener(this);
        pane.addPropertyChangeListener(this);
        pane.addHierarchyListener(hierarchyListener);
        pane.addComponentListener(componentListener);
        setDocument(pane.getDocument());
        updateViewport();
        scheduleRefresh();
    }

    @Override
    public void deinstall(JEditorPane editor) {
        installed = false;
        removeMarkers();
        pane.removeCaretListener(this);
        pane.removePropertyChangeListener(this);
        pane.removeHierarchyListener(hierarchyListener);
        pane.removeComponentListener(componentListener);
        setDocument(null);
        if (viewport != null) {
            viewport.removeChangeListener(viewportListener);
            viewport = null;
        }
    }
    private static final Logger LOG = Logger.getLogger(TokenMarker.class.getName());

    @Override
    public void propertyChange(PropertyChangeEvent evt) {
        if ("document".equals(evt.getPropertyName())) {
            setDocument((Document) evt.getNewValue());
            removeMarkers();
            scheduleRefresh();
        } else if ("font".equals(evt.getPropertyName()) || "UI".equals(evt.getPropertyName())
                || "highlighter".equals(evt.getPropertyName())
                || "componentOrientation".equals(evt.getPropertyName())) {
            scheduleRefresh();
        }
    }
}
