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
import java.awt.Color;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.event.CaretEvent;
import javax.swing.event.CaretListener;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;
import jsyntaxpane.AsyncRuleDocument;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.Token;
import jsyntaxpane.util.Configuration;

/**
 * This class highlights any pairs of the given language.  Pairs are defined
 * with the Token.pairValue().
 *
 * @author Ayman Al-Sairafi
 */
public class PairsMarker implements CaretListener, SyntaxComponent, PropertyChangeListener {

    public static final String PROPERTY_COLOR = "PairMarker.Color";
    private JTextComponent pane;
    private Markers.SimpleMarker marker;
    private Markers.SimpleMarker darkMarker;
    public static final String PROPERTY_DARK_COLOR = "PairMarker.DarkColor";
    private Status status;
    private AsyncRuleDocument document;
    private boolean refreshPending;
    private final PropertyChangeListener progressListener = e -> scheduleRefresh();

    public PairsMarker() {
    }

    @Override
    public void caretUpdate(CaretEvent e) {
        refresh(e.getDot());
    }

    private void refresh(int pos) {
        removeMarkers();
        SyntaxDocument doc = ActionUtils.getSyntaxDocument(pane);
        if (doc == null) return;
        Token token = Markers.tokenAtCaret(doc, pos);
        if (token != null && token.pairValue() != 0) {
            Markers.markToken(pane, token, marker);
            Token other = doc instanceof AsyncRuleDocument async
                    ? async.getAvailablePairFor(token) : doc.getPairFor(token);
            if (other != null) {
                Markers.markToken(pane, other, marker);
            }
        }
    }

    private void scheduleRefresh() {
        if (refreshPending || status != Status.INSTALLING) return;
        refreshPending = true;
        SwingUtilities.invokeLater(() -> {
            refreshPending = false;
            if (status == Status.INSTALLING) refresh(pane.getCaretPosition());
        });
    }

    private void setDocument(Document next) {
        if (document != null) {
            document.removePropertyChangeListener(AsyncRuleDocument.HIGHLIGHT_PROGRESS, progressListener);
        }
        document = next instanceof AsyncRuleDocument async ? async : null;
        if (document != null) {
            document.addPropertyChangeListener(AsyncRuleDocument.HIGHLIGHT_PROGRESS, progressListener);
        }
    }

    /**
     * Remove all the highlights from the editor pane.  This should be called
     * when the editor-kit is removed.
     */
    public void removeMarkers() {
        Markers.removeMarkers(pane, marker);
    }

    @Override
    public void config(Configuration config) {
        Color markerColor = config.getColor(PROPERTY_COLOR, new Color(0xeeee33));
        this.marker = new Markers.SimpleMarker(markerColor);
        this.darkMarker = new Markers.SimpleMarker(
                config.getColor(PROPERTY_DARK_COLOR, new Color(0x6B4A1F)));
    }

    @Override
    public void install(JEditorPane editor) {
        pane = editor;
        if (SyntaxStyles.isDark(editor.getBackground())) {
            marker = darkMarker;
        }
        pane.addCaretListener(this);
        status = Status.INSTALLING;
        pane.addPropertyChangeListener(this);
        setDocument(pane.getDocument());
    }

    @Override
    public void deinstall(JEditorPane editor) {
        status = Status.DEINSTALLING;
        pane.removeCaretListener(this);
        pane.removePropertyChangeListener(this);
        setDocument(null);
        removeMarkers();
    }

    @Override
    public void propertyChange(PropertyChangeEvent evt) {
        if ("document".equals(evt.getPropertyName())) {
            setDocument((Document) evt.getNewValue());
            removeMarkers();
            scheduleRefresh();
        }
    }    
}
