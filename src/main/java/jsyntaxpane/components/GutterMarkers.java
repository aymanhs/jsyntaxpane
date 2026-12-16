/*
 * Copyright 2026 JSyntaxPane contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.components;

import java.awt.Color;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.EventListenerList;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.JTextComponent;

/**
 * Application-owned gutter markers for a text component. Lines are one-based.
 * All access and callbacks must occur on the Swing event dispatch thread.
 * When reacting to document events, schedule marker changes after the event
 * with {@code SwingUtilities.invokeLater} so tracking completes first.
 */
public final class GutterMarkers {
    static final String PROPERTY_KEY = "jsyntaxpane.gutterMarkers";

    public enum Shape { CIRCLE, SQUARE }

    /** Immutable marker appearance. */
    public static final class Marker {
        private final Shape shape;
        private final Color color;

        public Marker(Shape shape, Color color) {
            this.shape = Objects.requireNonNull(shape, "shape");
            this.color = Objects.requireNonNull(color, "color");
        }

        public Shape getShape() {
            return shape;
        }

        public Color getColor() {
            return color;
        }
    }

    private static final class Entry {
        private final Marker marker;
        private int line;
        private int start;
        private int end;
        private boolean last;

        private Entry(Marker marker) {
            this.marker = marker;
        }
    }

    private Document document;
    private int documentLength;
    private final List<Entry> entries = new ArrayList<Entry>();
    private final EventListenerList changeListeners = new EventListenerList();
    private final List<BiConsumer<Integer, MouseEvent>> clickListeners =
            new ArrayList<BiConsumer<Integer, MouseEvent>>();
    private final DocumentListener documentListener = new DocumentListener() {
        @Override public void insertUpdate(DocumentEvent e) { documentChanged(e, false); }
        @Override public void removeUpdate(DocumentEvent e) { documentChanged(e, true); }
        @Override public void changedUpdate(DocumentEvent e) { }
    };

    private GutterMarkers(JTextComponent editor) {
        setDocument(editor.getDocument());
        editor.addPropertyChangeListener("document", e -> setDocument((Document) e.getNewValue()));
    }

    /**
     * Gets or creates the marker model and enables the marker lane in an
     * installed {@link LineNumbersRuler}. The model remains with the editor
     * when its editor kit or ruler is replaced.
     */
    public static GutterMarkers get(JTextComponent editor) {
        Objects.requireNonNull(editor, "editor");
        GutterMarkers markers = (GutterMarkers) editor.getClientProperty(PROPERTY_KEY);
        if (markers == null) {
            markers = new GutterMarkers(editor);
            editor.putClientProperty(PROPERTY_KEY, markers);
        }
        return markers;
    }

    /** Sets or replaces the marker on an existing line. */
    public void setMarker(int line, Marker marker) {
        Objects.requireNonNull(marker, "marker");
        Element root = document.getDefaultRootElement();
        if (line < 1 || line > root.getElementCount()) {
            throw new IllegalArgumentException("Invalid line: " + line);
        }
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).line == line) {
                entries.remove(i);
                break;
            }
        }
        Entry entry = new Entry(marker);
        updateLine(entry, line - 1);
        entries.add(entry);
        Collections.sort(entries, (a, b) -> Integer.compare(a.line, b.line));
        fireChanged();
    }

    /** Removes the marker on a line, if present. */
    public void removeMarker(int line) {
        if (line < 1 || line > document.getDefaultRootElement().getElementCount()) {
            throw new IllegalArgumentException("Invalid line: " + line);
        }
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).line == line) {
                entries.remove(i);
                fireChanged();
                return;
            }
        }
    }

    /** Removes all markers. */
    public void clear() {
        if (!entries.isEmpty()) {
            entries.clear();
            fireChanged();
        }
    }

    /** Returns an immutable snapshot, ordered by one-based line number. */
    public Map<Integer, Marker> getMarkers() {
        Map<Integer, Marker> result = new LinkedHashMap<Integer, Marker>();
        for (Entry entry : entries) {
            result.put(entry.line, entry.marker);
        }
        return Collections.unmodifiableMap(result);
    }

    /** Notifies listeners when markers are added, removed, or moved by edits. */
    public void addChangeListener(ChangeListener listener) {
        changeListeners.add(ChangeListener.class, listener);
    }

    public void removeChangeListener(ChangeListener listener) {
        changeListeners.remove(ChangeListener.class, listener);
    }

    /** Reports marker-lane clicks as a one-based line and the original mouse event. */
    public void addClickListener(BiConsumer<Integer, MouseEvent> listener) {
        clickListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    public void removeClickListener(BiConsumer<Integer, MouseEvent> listener) {
        clickListeners.remove(listener);
    }

    void clicked(int line, MouseEvent event) {
        for (BiConsumer<Integer, MouseEvent> listener : new ArrayList<BiConsumer<Integer, MouseEvent>>(clickListeners)) {
            listener.accept(line, event);
        }
    }

    private void setDocument(Document newDocument) {
        if (document != null) {
            document.removeDocumentListener(documentListener);
        }
        document = Objects.requireNonNull(newDocument, "document");
        documentLength = document.getLength();
        document.addDocumentListener(documentListener);
        clear();
    }

    private void documentChanged(DocumentEvent event, boolean removal) {
        int offset = event.getOffset();
        int length = event.getLength();
        int previousLine = -1;
        boolean changed = false;
        Element root = document.getDefaultRootElement();
        for (int i = 0; i < entries.size();) {
            Entry entry = entries.get(i);
            int position = entry.start;
            if (removal) {
                int end = offset + length;
                boolean deleted = entry.last
                        ? entry.line > 1 && offset <= entry.start - 1 && end >= documentLength
                        : offset <= entry.start && end >= entry.end;
                if (deleted) {
                    entries.remove(i);
                    changed = true;
                    continue;
                }
                if (position >= end) {
                    position -= length;
                } else if (position >= offset) {
                    position = offset;
                }
            } else if (offset <= position) {
                position += length;
            }
            int line = root.getElementIndex(Math.min(position, document.getLength()));
            if (line == previousLine) {
                entries.remove(i);
                changed = true;
                continue;
            }
            changed |= entry.line != line + 1;
            updateLine(entry, line);
            previousLine = line;
            i++;
        }
        documentLength = document.getLength();
        if (changed) {
            fireChanged();
        }
    }

    private void updateLine(Entry entry, int line) {
        Element root = document.getDefaultRootElement();
        Element element = root.getElement(line);
        entry.line = line + 1;
        entry.start = element.getStartOffset();
        entry.end = element.getEndOffset();
        entry.last = line == root.getElementCount() - 1;
    }

    private void fireChanged() {
        ChangeEvent event = new ChangeEvent(this);
        for (ChangeListener listener : changeListeners.getListeners(ChangeListener.class)) {
            listener.stateChanged(event);
        }
    }
}
