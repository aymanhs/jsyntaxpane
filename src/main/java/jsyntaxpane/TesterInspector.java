package jsyntaxpane;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.IntConsumer;
import javax.swing.JButton;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Document;
import javax.swing.text.Highlighter;
import jsyntaxpane.lexers.RuleLexer;

/** On-demand inspection of the tester's current document and lexer. */
final class TesterInspector extends JPanel {
    private final JEditorPane editor;
    private final IntConsumer navigateRule;
    private final TokenModel tokens = new TokenModel();
    private final TraceModel trace = new TraceModel();
    private final JTable tokenTable = new JTable(tokens);
    private final JTable traceTable = new JTable(trace) {
        @Override public String getToolTipText(MouseEvent event) {
            int row = rowAtPoint(event.getPoint());
            int column = columnAtPoint(event.getPoint());
            return row < 0 || column < 0 ? null : String.valueOf(getValueAt(row, column));
        }
    };
    private final JLabel status = new JLabel("Trace has not been run.");
    private final JButton run = new JButton(ToolIcons.run());
    private final JToolBar traceToolbar = new JToolBar();
    private final JPanel tracePanel = new JPanel(new BorderLayout());
    private final JTabbedPane tabs = new JTabbedPane();
    private final JScrollPane tokenScroll = new JScrollPane(tokenTable);
    private final JScrollPane traceScroll = new JScrollPane(traceTable);
    private final Timer refresh;
    private RuleLexer.TraceResult snapshot;
    private String snapshotText;
    private String tokenText = "";
    private long revision;
    private boolean tracing;
    private boolean selectingToken;
    private boolean selectingTrace;
    private Highlighter sampleHighlighter;
    private Object sampleHighlight;
    private final DocumentListener changes = new DocumentListener() {
        private void changed() {
            clearSampleHighlight();
            revision++;
            tokens.items.clear();
            tokens.fireTableDataChanged();
            snapshot = null;
            trace.fireTableDataChanged();
            status.setText("Trace is stale. Click play to run it again.");
            if (isVisible()) refresh.restart();
        }
        public void insertUpdate(DocumentEvent e) { changed(); }
        public void removeUpdate(DocumentEvent e) { changed(); }
        public void changedUpdate(DocumentEvent e) { changed(); }
    };

    TesterInspector(JEditorPane editor, IntConsumer navigateRule) {
        super(new BorderLayout());
        this.editor = editor;
        this.navigateRule = navigateRule;
        setName("testerInspector");
        tokenTable.setName("inspectorTokens");
        traceTable.setName("inspectorTrace");
        int[] traceWidths = {70, 130, 470, 160, 160};
        for (int i = 0; i < traceWidths.length; i++) {
            traceTable.getColumnModel().getColumn(i).setPreferredWidth(traceWidths[i]);
        }
        traceTable.setToolTipText("");
        status.setName("inspectorTraceStatus");
        tokenTable.getSelectionModel().addListSelectionListener(e -> {
            int row = tokenTable.getSelectedRow();
            if (!selectingToken && !e.getValueIsAdjusting() && row >= 0) {
                Token token = tokens.items.get(tokenTable.convertRowIndexToModel(row));
                selectingToken = true;
                try {
                    editor.select(token.start(), token.end());
                } finally {
                    selectingToken = false;
                }
            }
        });
        traceTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) navigateTrace(traceTable.getSelectedRow());
        });
        traceTable.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int row = traceTable.rowAtPoint(e.getPoint());
                if (SwingUtilities.isLeftMouseButton(e) && row == traceTable.getSelectedRow()) {
                    navigateTrace(row);
                }
            }
        });
        run.setName("inspectorRunTrace");
        run.setToolTipText("Run trace");
        run.getAccessibleContext().setAccessibleName("Run trace");
        run.addActionListener(e -> runTrace());
        traceToolbar.setFloatable(false);
        traceToolbar.add(run);
        tracePanel.add(traceToolbar, BorderLayout.NORTH);
        tracePanel.add(traceScroll, BorderLayout.CENTER);
        tracePanel.add(status, BorderLayout.SOUTH);
        tabs.addTab("Tokens", tokenScroll);
        tabs.addTab("Trace", tracePanel);
        tabs.addChangeListener(e -> {
            if (tabs.getSelectedIndex() == 0) selectCaretToken();
        });
        add(tabs, BorderLayout.CENTER);
        refresh = new Timer(250, e -> refresh());
        refresh.setRepeats(false);
        editor.getDocument().addDocumentListener(changes);
        editor.addPropertyChangeListener("document", e -> {
            if (e.getOldValue() instanceof Document old) old.removeDocumentListener(changes);
            if (e.getNewValue() instanceof Document next) next.addDocumentListener(changes);
            changes.changedUpdate(null);
        });
        editor.addPropertyChangeListener("highlighter", e -> clearSampleHighlight());
        for (String property : new String[] {"background", "foreground", "selectionColor", "selectedTextColor"}) {
            editor.addPropertyChangeListener(property, e -> applyColors());
        }
        editor.addCaretListener(e -> {
            if (!selectingTrace) clearSampleHighlight();
            if (isVisible()) {
                if (!selectingToken) selectCaretToken();
            }
        });
        applyColors();
        setVisible(false);
    }

    private void applyColors() {
        Color back = editor.getBackground();
        Color fore = editor.getForeground();
        Color chrome = SyntaxStyles.blend(back, fore, 0.08f);
        Color border = SyntaxStyles.blend(back, fore, 0.25f);
        setBackground(back);
        tabs.setBackground(chrome);
        tabs.setForeground(fore);
        for (int i = 0; i < tabs.getTabCount(); i++) {
            tabs.setBackgroundAt(i, chrome);
            tabs.setForegroundAt(i, fore);
        }
        for (JTable table : new JTable[] {tokenTable, traceTable}) {
            table.setBackground(back);
            table.setForeground(fore);
            table.setSelectionBackground(editor.getSelectionColor());
            table.setSelectionForeground(editor.getSelectedTextColor());
            table.setGridColor(border);
            table.getTableHeader().setBackground(chrome);
            table.getTableHeader().setForeground(fore);
        }
        for (JScrollPane scroll : new JScrollPane[] {tokenScroll, traceScroll}) {
            scroll.setBackground(back);
            scroll.getViewport().setBackground(back);
        }
        tracePanel.setBackground(back);
        traceToolbar.setBackground(chrome);
        run.setBackground(chrome);
        run.setForeground(fore);
        status.setForeground(fore);
        repaint();
    }

    @Override public void setVisible(boolean visible) {
        super.setVisible(visible);
        if (!visible) clearSampleHighlight();
        if (visible && refresh != null) refresh();
    }

    void refresh() {
        tokens.items.clear();
        tokenText = editor.getText();
        if (editor.getDocument() instanceof SyntaxDocument doc) {
            doc.getTokens(0, doc.getLength()).forEachRemaining(tokens.items::add);
        }
        tokens.fireTableDataChanged();
        selectCaretToken();
    }

    private void selectCaretToken() {
        Token token = editor.getDocument() instanceof SyntaxDocument doc
                ? doc.getTokenAt(editor.getCaretPosition()) : null;
        int modelRow = token == null ? -1 : Collections.binarySearch(tokens.items, token);
        int row = modelRow < 0 ? -1 : tokenTable.convertRowIndexToView(modelRow);
        selectingToken = true;
        try {
            if (row < 0) {
                tokenTable.clearSelection();
            } else {
                tokenTable.setRowSelectionInterval(row, row);
                tokenTable.scrollRectToVisible(tokenTable.getCellRect(row, 0, true));
            }
        } finally {
            selectingToken = false;
        }
    }

    void invalidateTrace() {
        changes.changedUpdate(null);
    }

    private void navigateTrace(int row) {
        if (snapshot != null && row >= 0) {
            RuleLexer.TraceStep step = snapshot.steps().get(traceTable.convertRowIndexToModel(row));
            clearSampleHighlight();
            selectingTrace = true;
            try {
                editor.setCaretPosition(step.start() + step.length());
                editor.moveCaretPosition(step.start());
            } finally {
                selectingTrace = false;
            }
            try {
                if (step.length() > 0) {
                    sampleHighlighter = editor.getHighlighter();
                    sampleHighlight = sampleHighlighter.addHighlight(step.start(), step.start() + step.length(),
                            new DefaultHighlighter.DefaultHighlightPainter(editor.getSelectionColor()));
                }
                var location = editor.modelToView2D(step.start());
                if (location != null) editor.scrollRectToVisible(location.getBounds());
            } catch (BadLocationException ex) {
                throw new IllegalStateException("Cannot navigate to trace match", ex);
            }
            if (step.grammar().isEmpty() && step.line() > 0) navigateRule.accept(step.line());
        }
    }

    private void clearSampleHighlight() {
        if (sampleHighlighter != null && sampleHighlight != null) sampleHighlighter.removeHighlight(sampleHighlight);
        sampleHighlighter = null;
        sampleHighlight = null;
    }

    private void runTrace() {
        if (tracing) {
            status.setText("Trace is already running.");
            return;
        }
        if (!(editor.getDocument() instanceof SyntaxDocument doc) || !(doc.lexer instanceof RuleLexer lexer)) {
            status.setText("Tracing is available for rule grammars only.");
            return;
        }
        String text = editor.getText();
        int from = editor.getSelectionStart();
        int to = editor.getSelectionEnd();
        boolean selection = from != to;
        long started = revision;
        tracing = true;
        status.setText(selection ? "Running trace for selection..." : "Running trace...");
        new javax.swing.SwingWorker<RuleLexer.TraceResult, Void>() {
            @Override protected RuleLexer.TraceResult doInBackground() {
                return selection ? lexer.definition().trace(text, from, to) : lexer.definition().trace(text);
            }
            @Override protected void done() {
                tracing = false;
                if (revision != started || editor.getDocument() != doc) {
                    status.setText("Trace is stale. Click play to run it again.");
                    return;
                }
                try {
                    snapshot = get();
                    snapshotText = text;
                    trace.fireTableDataChanged();
                    String scope = selection ? "selection " + position(from) + "-" + position(to) : "document";
                    status.setText(snapshot.truncated() ? "Trace (" + scope + ") truncated at 50,000 steps."
                            : "Trace is current (" + scope + ").");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    status.setText("Trace interrupted.");
                } catch (java.util.concurrent.ExecutionException ex) {
                    snapshot = null;
                    trace.fireTableDataChanged();
                    status.setText("Trace failed: " + ex.getCause().getMessage());
                }
            }
        }.execute();
    }

    private String position(int offset) {
        var root = editor.getDocument().getDefaultRootElement();
        int line = root.getElementIndex(offset);
        return (line + 1) + ":" + (offset - root.getElement(line).getStartOffset() + 1);
    }

    private static String excerpt(String text, int start, int length) {
        return text.substring(start, start + Math.min(length, 100))
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
                + (length > 100 ? "..." : "");
    }

    private final class TokenModel extends AbstractTableModel {
        private final String[] columns = {"Position", "Text", "Type", "Kind", "Pair", "Flags"};
        private final List<Token> items = new ArrayList<>();
        public int getRowCount() { return items.size(); }
        public int getColumnCount() { return columns.length; }
        public String getColumnName(int column) { return columns[column]; }
        public Object getValueAt(int row, int column) {
            Token token = items.get(row);
            return switch (column) {
                case 0 -> position(token.start());
                case 1 -> excerpt(tokenText, token.start(), token.length());
                case 2 -> token.type();
                case 3 -> token.kind();
                case 4 -> token.pairValue();
                default -> Byte.toUnsignedInt(token.symbolFlags());
            };
        }
    }

    private final class TraceModel extends AbstractTableModel {
        private final String[] columns = {"Position", "Text", "Rule", "Before", "After"};
        public int getRowCount() { return snapshot == null ? 0 : snapshot.steps().size(); }
        public int getColumnCount() { return columns.length; }
        public String getColumnName(int column) { return columns[column]; }
        public Object getValueAt(int row, int column) {
            RuleLexer.TraceStep step = snapshot.steps().get(row);
            return switch (column) {
                case 0 -> position(step.start());
                case 1 -> excerpt(snapshotText, step.start(), step.length());
                case 2 -> (step.grammar().isEmpty() ? "" : step.grammar()) + step.line() + ": " + step.rule();
                case 3 -> step.beforeState().equals(step.afterState()) ? "" : step.beforeState();
                default -> step.beforeState().equals(step.afterState()) ? "" : step.afterState();
            };
        }
    }
}
