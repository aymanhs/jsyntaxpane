package jsyntaxpane.workspace;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JEditorPane;
import javax.swing.JOptionPane;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.Token;
import jsyntaxpane.TokenType;
import jsyntaxpane.components.Navigation;
import jsyntaxpane.outline.OutlineKind;
import jsyntaxpane.outline.OutlineNode;
import jsyntaxpane.outline.SymbolSource;
import jsyntaxpane.outline.Symbols;

/**
 * What a {@link Workspace} offers its editors across files: definitions from the {@link WorkspaceIndex}
 * (F12), usages in the results list (Shift+F12), and a back history that crosses files (Alt+Left).
 * Open files are always read from their editor, so unsaved edits count and offsets are right.
 */
final class WorkspaceSymbols implements SymbolSource, Navigation.History {

    private static final int HISTORY_LIMIT = 50;
    private static final int MAX_PLACES = 30;

    private record Spot(Path file, int offset) {
    }

    private final Workspace ws;
    private final Deque<Spot> history = new ArrayDeque<>();

    WorkspaceSymbols(Workspace ws) {
        this.ws = ws;
    }

    void install(JEditorPane editor) {
        SymbolSource.install(editor, this);
        Navigation.setHistory(editor, this);
    }

    private Path pathOf(JEditorPane editor) {
        for (Map.Entry<Path, EditorTab> e : ws.openTabs().entrySet()) {
            if (e.getValue().editor == editor) {
                return e.getKey();
            }
        }
        return null;
    }

    // ---- completion

    private static final int MAX_COMPLETIONS = 200;

    @Override
    public List<jsyntaxpane.Completion> completions(JEditorPane from, String prefix) {
        WorkspaceIndex index = ws.getIndex();
        if (index == null || prefix.isEmpty()) {
            return List.of();
        }
        List<jsyntaxpane.Completion> out = new ArrayList<>();
        for (Symbol s : index.complete(prefix, from.getContentType(), MAX_COMPLETIONS)) {
            String kind = s.kind() == null ? "" : s.kind().name().toLowerCase(java.util.Locale.ROOT) + "  ";
            out.add(new jsyntaxpane.Completion(s.name(), s.name(), kind + relative(s.file())));
        }
        return out;
    }

    // ---- definitions

    @Override
    public List<Place> definitions(JEditorPane from, Symbols.Target at) {
        WorkspaceIndex index = ws.getIndex();
        Path here = pathOf(from);
        if (index == null || here == null) {
            return List.of();
        }
        String type = from.getContentType();
        String family = index.familyOf(type);
        record Candidate(Path file, int line, int start, int end, String qualified, OutlineKind kind, int score) {
        }
        List<Candidate> found = new ArrayList<>();
        Shape shape = shapeOf(from, at.token());
        // open files come from their editors, the others from the index
        Map<Path, EditorTab> open = ws.openTabs();
        for (Symbol s : index.definitions(at.name(), type)) {
            if (!open.containsKey(s.file())) {
                found.add(new Candidate(s.file(), s.line(), s.nameStart(), s.nameEnd(), s.qualifiedName(), s.kind(),
                        score(here, s.file(), s.kind(), shape)));
            }
        }
        for (Map.Entry<Path, EditorTab> e : open.entrySet()) {
            if (e.getKey().equals(here) || !(e.getValue().editor.getDocument() instanceof SyntaxDocument doc)
                    || !family.equals(index.familyOf(e.getValue().editor.getContentType()))) {
                continue;
            }
            for (OutlineNode n : Symbols.declarations(doc, at.name())) {
                int line = doc.getDefaultRootElement().getElementIndex(n.nameStart()) + 1;
                found.add(new Candidate(e.getKey(), line, n.nameStart(), n.nameEnd(), n.name(), n.kind(),
                        score(here, e.getKey(), n.kind(), shape)));
            }
        }
        // a constructor has the name of its class: the class is the definition, so do not list both
        if (found.stream().anyMatch(c -> c.kind != OutlineKind.CONSTRUCTOR)) {
            found.removeIf(c -> c.kind == OutlineKind.CONSTRUCTOR);
        }
        found.sort(Comparator.comparingInt((Candidate c) -> -c.score).thenComparing(c -> c.file.toString())
                .thenComparingInt(Candidate::start));
        List<Place> places = new ArrayList<>();
        for (Candidate c : found.subList(0, Math.min(MAX_PLACES, found.size()))) {
            String label = relative(c.file) + ":" + c.line + "  " + lineText(c.file, c.line, c.qualified);
            places.add(new Place(label, c.kind, () -> open(from, c.file, c.start, c.end)));
        }
        return places;
    }

    /** How a name is used at the place that asks, which says what kind of declaration is likely meant. */
    private enum Shape { CALL, TYPE, OTHER }

    private static Shape shapeOf(JEditorPane editor, Token token) {
        try {
            Document doc = editor.getDocument();
            int i = token.end();
            int length = doc.getLength();
            while (i < length && doc.getText(i, 1).charAt(0) == ' ') {
                i++;
            }
            if (i < length && doc.getText(i, 1).charAt(0) == '(') {
                return Shape.CALL;
            }
        } catch (BadLocationException ex) {
            return Shape.OTHER;
        }
        TokenType t = token.type();
        return t == TokenType.TYPE || t == TokenType.TYPE2 || t == TokenType.TYPE3 ? Shape.TYPE : Shape.OTHER;
    }

    /** The nearer the file and the likelier the kind, the higher. */
    private static int score(Path from, Path file, OutlineKind kind, Shape shape) {
        int score = 0;
        if (from.getParent() != null && from.getParent().equals(file.getParent())) {
            score += 20;
        }
        int shared = 0;
        for (int i = 0; i < Math.min(from.getNameCount(), file.getNameCount())
                && from.getName(i).equals(file.getName(i)); i++) {
            shared++;
        }
        score += shared * 3;
        if (shape == Shape.CALL && kind.function() || shape == Shape.TYPE && kind.container()) {
            score += 50;
        } else if (shape == Shape.CALL && kind.container()) {
            score += 10; // new Foo(...) and Foo(...) construct
        }
        return score;
    }

    private String relative(Path p) {
        Path root = ws.getRoot();
        return (root != null && p.startsWith(root) ? root.relativize(p) : p).toString().replace('\\', '/');
    }

    /** The declaration's line, trimmed, from the open editor or the disk; the name if it cannot be read. */
    private String lineText(Path file, int line, String fallback) {
        try {
            EditorTab tab = ws.openTabs().get(file);
            String text = tab != null ? tab.editor.getText() : TextFiles.normalize(TextFiles.read(file, ws.maxFileSize()));
            int start = 0;
            for (int i = 1; i < line && start >= 0; i++) {
                start = text.indexOf('\n', start) + 1;
                if (start == 0) {
                    return fallback;
                }
            }
            int end = text.indexOf('\n', start);
            String s = text.substring(start, end < 0 ? text.length() : end).strip();
            return s.isEmpty() ? fallback : s.length() > 120 ? s.substring(0, 120) + "..." : s;
        } catch (IOException | RuntimeException ex) {
            return fallback;
        }
    }

    /** Opens the file and selects the name, remembering where we came from. */
    void open(JEditorPane from, Path file, int start, int end) {
        if (from != null) {
            remember(from);
        }
        try {
            JEditorPane target = ws.openFile(file);
            Navigation.select(target, start, end);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(ws, ex.getMessage(), "Cannot open file", JOptionPane.WARNING_MESSAGE);
        }
    }

    /**
     * Where a symbol is now: the index offsets, unless the file is open, where its editor's outline says (the
     * text may have changed since the index was made). Returns {start, end}.
     */
    int[] locate(Symbol s) {
        EditorTab tab = ws.openTabs().get(s.file());
        if (tab != null && tab.editor.getDocument() instanceof SyntaxDocument doc) {
            OutlineNode best = null;
            for (OutlineNode n : Symbols.declarations(doc, s.name())) {
                if (best == null || n.kind() == s.kind() && best.kind() != s.kind()
                        || n.kind() == best.kind() && Math.abs(n.nameStart() - s.nameStart())
                        < Math.abs(best.nameStart() - s.nameStart())) {
                    best = n;
                }
            }
            if (best != null) {
                return new int[]{best.nameStart(), best.nameEnd()};
            }
        }
        return new int[]{s.nameStart(), s.nameEnd()};
    }

    // ---- usages

    @Override
    public boolean findUsages(JEditorPane from, Symbols.Target at) {
        WorkspaceIndex index = ws.getIndex();
        if (index == null || pathOf(from) == null) {
            return false;
        }
        Map<Path, String> text = new HashMap<>();
        ws.openTabs().forEach((path, tab) -> text.put(path, tab.editor.getText()));
        ws.findUsages(at.name(), from.getContentType(), text);
        return true;
    }

    // ---- history

    @Override
    public void remember(JEditorPane editor) {
        Path file = pathOf(editor);
        if (file == null) {
            return;
        }
        Spot spot = new Spot(file, editor.getCaretPosition());
        if (!spot.equals(history.peek())) {
            history.push(spot);
            while (history.size() > HISTORY_LIMIT) {
                history.removeLast();
            }
        }
    }

    @Override
    public boolean back(JEditorPane editor) {
        while (!history.isEmpty()) {
            Spot spot = history.pop();
            if (!java.nio.file.Files.isRegularFile(spot.file) && !ws.openTabs().containsKey(spot.file)) {
                continue;
            }
            try {
                JEditorPane target = ws.openFile(spot.file);
                Navigation.moveTo(target, spot.offset);
                target.requestFocusInWindow();
                return true;
            } catch (IOException ex) {
                // the file cannot be opened any more: try the next place
            }
        }
        return false;
    }
}
