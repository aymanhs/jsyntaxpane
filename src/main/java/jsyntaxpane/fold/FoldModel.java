/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package jsyntaxpane.fold;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.Position;
import jsyntaxpane.SyntaxDocument;

/**
 * Which folds of a document are collapsed. A collapsed fold is remembered by a {@link Position} on its header
 * line, so it survives edits; folds are recomputed after each edit (see {@link SyntaxDocument#getFolds()}) and
 * a collapsed fold that no longer exists is forgotten. Editing inside a hidden region expands it. Folds of the
 * grammar's {@code collapsed} kinds are collapsed once when the document gets its text.
 *
 * <p>Lines are 0 based. Only the outermost collapsed folds hide lines; a fold inside one stays collapsed and
 * shows again when the outer one is expanded.
 */
public final class FoldModel implements DocumentListener {
    private static final String PROPERTY = "jsyntaxpane.FoldModel";

    private final SyntaxDocument doc;
    private final List<Position> collapsed = new ArrayList<>();
    private final List<ChangeListener> listeners = new CopyOnWriteArrayList<>();
    private boolean initialDone;
    private boolean enabled = true;
    /** Hidden line ranges {first, last} of the outermost collapsed folds, ascending; null if to recompute. */
    private int[][] ranges;
    /** hiddenBefore[k]: hidden lines in ranges before k. */
    private int[] before;
    /** The collapsed folds that exist now, by header line (also those inside collapsed ones). */
    private java.util.Map<Integer, Fold> live = java.util.Map.of();
    private java.util.Map<Integer, Fold> drawn = java.util.Map.of();

    private FoldModel(SyntaxDocument doc) {
        this.doc = doc;
    }

    /** The model of the document, created when first asked. */
    public static FoldModel of(SyntaxDocument doc) {
        synchronized (doc) {
            FoldModel m = (FoldModel) doc.getProperty(PROPERTY);
            if (m == null) {
                m = new FoldModel(doc);
                doc.putProperty(PROPERTY, m);
            }
            return m;
        }
    }

    /** Clears folding state when a document changes syntax, if a model already exists. */
    public static void resetForSyntaxChange(SyntaxDocument doc) {
        FoldModel model = (FoldModel) doc.getProperty(PROPERTY);
        if (model != null) {
            model.collapsed.clear();
            model.initialDone = false;
            model.ranges = null;
            model.fire();
        }
    }

    /** Updates an existing model before document listeners observe an edit. */
    public static void documentChanged(SyntaxDocument doc, DocumentEvent event) {
        FoldModel model = (FoldModel) doc.getProperty(PROPERTY);
        if (model != null) {
            model.changed(event);
        }
    }

    public void addChangeListener(ChangeListener l) {
        listeners.add(l);
    }

    public void removeChangeListener(ChangeListener l) {
        listeners.remove(l);
    }

    private void fire() {
        ChangeEvent e = new ChangeEvent(this);
        for (ChangeListener l : listeners) {
            l.stateChanged(e);
        }
    }

    /** While disabled (the editor wraps lines) nothing is hidden, but the collapsed state is kept. */
    public void setEnabled(boolean enabled) {
        if (this.enabled != enabled) {
            this.enabled = enabled;
            ranges = null;
            fire();
        }
    }

    // ---- state

    /** The folds of the document now. */
    public List<Fold> folds() {
        return doc.getFolds();
    }

    /** The fold whose header is the line, or null. */
    public Fold foldAt(int headerLine) {
        List<Fold> folds = doc.getFolds();
        int lo = 0;
        int hi = folds.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int h = folds.get(mid).headerLine();
            if (h == headerLine) {
                return folds.get(mid);
            } else if (h < headerLine) {
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return null;
    }

    private Set<Integer> collapsedHeaders() {
        Set<Integer> headers = new java.util.HashSet<>();
        Element root = doc.getDefaultRootElement();
        for (Position p : collapsed) {
            headers.add(root.getElementIndex(p.getOffset()));
        }
        return headers;
    }

    public boolean isCollapsed(int headerLine) {
        compute();
        return live.containsKey(headerLine);
    }

    private void compute() {
        if (ranges != null) {
            return;
        }
        if (collapsed.isEmpty() && (initialDone || doc.getLength() == 0 || doc.getFoldSpec() == null
                || doc.getFoldSpec().collapsed().isEmpty())) {
            initialDone |= doc.getLength() > 0;
            ranges = new int[0][];
            before = new int[0];
            live = java.util.Map.of();
            drawn = java.util.Map.of();
            return;
        }
        List<Fold> folds = doc.getFolds();
        if (!initialDone && doc.getLength() > 0) {
            initialDone = true;
            Set<Fold.Kind> kinds = doc.getFoldSpec() == null ? Set.of() : doc.getFoldSpec().collapsed();
            for (Fold f : folds) {
                if (kinds.contains(f.kind())) {
                    addPosition(f.headerLine());
                }
            }
        }
        Set<Integer> headers = collapsedHeaders();
        List<Fold> existing = new ArrayList<>();
        for (Fold f : folds) {
            if (headers.contains(f.headerLine())) {
                existing.add(f);
            }
        }
        // forget collapsed folds that are gone
        if (existing.size() != headers.size()) {
            Set<Integer> exist = new java.util.HashSet<>();
            existing.forEach(f -> exist.add(f.headerLine()));
            Element root = doc.getDefaultRootElement();
            collapsed.removeIf(p -> !exist.contains(root.getElementIndex(p.getOffset())));
        }
        live = new java.util.HashMap<>();
        existing.forEach(f -> live.put(f.headerLine(), f));
        List<int[]> merged = new ArrayList<>();
        List<Fold> outer = new ArrayList<>();
        int hiddenUntil = -1;
        if (enabled) {
            for (Fold f : existing) {
                if (f.headerLine() > hiddenUntil) {
                    merged.add(new int[] {f.firstHidden(), f.lastHidden()});
                    outer.add(f);
                    hiddenUntil = f.lastHidden();
                } else if (f.lastHidden() > hiddenUntil) {
                    // overlaps without nesting (should not happen): extend
                    merged.get(merged.size() - 1)[1] = f.lastHidden();
                    hiddenUntil = f.lastHidden();
                }
            }
        }
        before = new int[merged.size()];
        int sum = 0;
        for (int k = 0; k < merged.size(); k++) {
            before[k] = sum;
            sum += merged.get(k)[1] - merged.get(k)[0] + 1;
        }
        ranges = merged.toArray(new int[0][]);
        drawn = new java.util.HashMap<>();
        outer.forEach(f -> drawn.put(f.headerLine(), f));
    }

    private void addPosition(int headerLine) {
        try {
            collapsed.add(doc.createPosition(doc.getDefaultRootElement().getElement(headerLine).getStartOffset()));
        } catch (BadLocationException ex) {
            // the line is gone: nothing to remember
        }
    }

    /** Collapses or expands the fold with the header line; false if the line has no fold. */
    public boolean toggle(int headerLine) {
        return set(headerLine, !isCollapsed(headerLine));
    }

    /** Collapses ({@code true}) or expands the fold with the header line; false if the line has no fold. */
    public boolean set(int headerLine, boolean collapse) {
        if (foldAt(headerLine) == null) {
            return false;
        }
        boolean is = isCollapsed(headerLine);
        if (collapse == is) {
            return true;
        }
        if (collapse) {
            addPosition(headerLine);
        } else {
            Element root = doc.getDefaultRootElement();
            collapsed.removeIf(p -> root.getElementIndex(p.getOffset()) == headerLine);
        }
        ranges = null;
        fire();
        return true;
    }

    /** Collapses every fold, or only those of the kinds ({@code null} for all). */
    public void collapseAll(Set<Fold.Kind> kinds) {
        Set<Integer> have = collapsedHeaders();
        for (Fold f : doc.getFolds()) {
            if ((kinds == null || kinds.contains(f.kind())) && !have.contains(f.headerLine())) {
                addPosition(f.headerLine());
            }
        }
        ranges = null;
        fire();
    }

    public void collapseAll() {
        collapseAll(null);
    }

    public void expandAll() {
        if (!collapsed.isEmpty()) {
            collapsed.clear();
            ranges = null;
            fire();
        }
    }

    /** Expands whatever hides the offset; true if something was expanded. */
    public boolean reveal(int offset) {
        compute();
        if (ranges.length == 0) {
            return false;
        }
        boolean any = false;
        Element root = doc.getDefaultRootElement();
        int line = root.getElementIndex(offset);
        while (isHidden(line)) {
            int k = rangeAt(line);
            int header = ranges[k][0] - 1;
            collapsed.removeIf(p -> root.getElementIndex(p.getOffset()) == header);
            ranges = null;
            compute();
            any = true;
            if (ranges.length == 0) {
                break;
            }
        }
        if (any) {
            fire();
        }
        return any;
    }

    // ---- geometry

    /** True if some line is hidden now. */
    public boolean hasHidden() {
        compute();
        return ranges.length > 0;
    }

    /** The index in ranges of the range holding the line, or -1. */
    private int rangeAt(int line) {
        int lo = 0;
        int hi = ranges.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (line < ranges[mid][0]) {
                hi = mid - 1;
            } else if (line > ranges[mid][1]) {
                lo = mid + 1;
            } else {
                return mid;
            }
        }
        return -1;
    }

    public boolean isHidden(int line) {
        compute();
        return ranges.length > 0 && rangeAt(line) >= 0;
    }

    /** The collapsed fold that is drawn on the line (as its header), or null. */
    public Fold collapsedHeader(int line) {
        compute();
        return drawn.get(line);
    }

    /** Number of hidden lines before the line (a hidden line counts the ones before its range). */
    private int hiddenBefore(int line) {
        int lo = 0;
        int hi = ranges.length - 1;
        int k = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (ranges[mid][0] <= line) {
                k = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        if (k < 0) {
            return 0;
        }
        return before[k] + (line > ranges[k][1] ? ranges[k][1] - ranges[k][0] + 1 : 0);
    }

    /** Row (among the visible lines) of a line; a hidden line is on the row of its header. */
    public int rowOf(int line) {
        compute();
        if (ranges.length == 0) {
            return line;
        }
        int k = rangeAt(line);
        if (k >= 0) {
            return ranges[k][0] - 1 - before[k];
        }
        return line - hiddenBefore(line);
    }

    /** The line shown on a row. */
    public int lineOfRow(int row) {
        compute();
        if (ranges.length == 0) {
            return row;
        }
        int lo = 0;
        int hi = ranges.length - 1;
        int k = -1;
        // range k starts (hides) at row ranges[k][0] - before[k]
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (ranges[mid][0] - before[mid] <= row) {
                k = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        if (k < 0) {
            return row;
        }
        return row + before[k] + (ranges[k][1] - ranges[k][0] + 1);
    }

    /** Number of rows (visible lines) in a document of that many lines. */
    public int rows(int lines) {
        compute();
        return ranges.length == 0 ? lines : lines - before[ranges.length - 1]
                - (ranges[ranges.length - 1][1] - ranges[ranges.length - 1][0] + 1);
    }

    // ---- document events

    private void changed(DocumentEvent e) {
        boolean wasHidden = false;
        boolean had = ranges != null ? ranges.length > 0 : !collapsed.isEmpty();
        if (ranges != null && ranges.length > 0) {
            wasHidden = isHidden(doc.getDefaultRootElement().getElementIndex(e.getOffset()));
        }
        if (e.getType() == DocumentEvent.EventType.REMOVE && doc.getLength() == 0) {
            initialDone = false;
            collapsed.clear();
        }
        ranges = null;
        if (wasHidden) {
            // an edit inside a collapsed region (a replace, an undo): show it
            int offset = e.getOffset();
            ranges = null;
            Element root = doc.getDefaultRootElement();
            int line = root.getElementIndex(offset);
            for (Fold f : doc.getFolds()) {
                if (f.firstHidden() <= line && line <= f.lastHidden()) {
                    int h = f.headerLine();
                    collapsed.removeIf(p -> root.getElementIndex(p.getOffset()) == h);
                }
            }
        }
        // initial collapse of a fresh document
        boolean fresh = !initialDone && doc.getLength() > 0 && doc.getFoldSpec() != null;
        if (fresh) {
            compute();
        }
        // nothing is hidden before or after an ordinary edit: the views have nothing to redo
        if (had || wasHidden || fresh && !collapsed.isEmpty()) {
            fire();
        }
    }

    @Override
    public void insertUpdate(DocumentEvent e) {
        changed(e);
    }

    @Override
    public void removeUpdate(DocumentEvent e) {
        changed(e);
    }

    @Override
    public void changedUpdate(DocumentEvent e) {
        // attributes only
    }
}
