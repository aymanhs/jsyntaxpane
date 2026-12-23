package jsyntaxpane;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Rectangle2D;
import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.JButton;
import javax.swing.JEditorPane;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.JTextComponent;
import jsyntaxpane.components.GutterMarkers;
import jsyntaxpane.lexers.RuleLexer;

/** Edits a grammar while the tester previews its last valid definition. */
final class GrammarPlayground extends JFrame {
    private static final Pattern ERROR_LINE = Pattern.compile("^Line (\\d+):\\s*(.*)", Pattern.DOTALL);
    static final String TEMPLATE = """
            language "Example"
            initial CODE
            state CODE:
              /[ \\t]+/ -> skip
              "#" -> COMMENT, enter LINE_COMMENT
              words "if else while return function" -> KEYWORD
              /[0-9]+(?:\\.[0-9]+)?/ -> NUMBER
              name -> IDENTIFIER
              otherwise -> OPERATOR
            state LINE_COMMENT:
              exits:
                eol
              otherwise -> COMMENT
            """;

    private final JEditorPane target;
    private final JEditorPane source = new JEditorPane();
    private final GutterMarkers traceMarkers;
    private final JLabel status = new JLabel(" ");
    private final JButton errorLink = new JButton();
    private final Timer debounce;
    private final BiConsumer<String, RuleLexer.Definition> preview;
    private final Runnable closed;
    private final PropertyChangeListener appearance = e -> syncAppearance();
    private static final String[] APPEARANCE_PROPERTIES = {
        "background", "foreground", "caretColor", "selectionColor", "selectedTextColor"
    };
    private Path file;
    private String savedText;
    private String label;
    private boolean loading;
    private boolean sourceMatchesPreview;
    private Object traceHighlight;
    private int traceLine = -1;
    private long traceMarkerVersion;

    GrammarPlayground(JEditorPane target, BiConsumer<String, RuleLexer.Definition> preview, Runnable closed)
            throws IOException {
        super("Grammar editor");
        this.target = target;
        this.preview = preview;
        this.closed = closed;
        JScrollPane sourceScroll = new JScrollPane(source);
        syncAppearance();
        source.setContentType("text/syntax");
        syncAppearance();
        traceMarkers = GutterMarkers.get(source);
        source.setName("grammarSource");
        String name = target.getEditorKit() instanceof DefaultSyntaxKit kit ? kit.getSyntaxName() : null;
        label = name == null ? "New grammar" : name;
        String text = initialText(name);
        source.setText(text);
        savedText = text;
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton open = new JButton("Open...");
        open.addActionListener(e -> open());
        JButton save = new JButton("Save");
        save.addActionListener(e -> save(false));
        JButton saveAs = new JButton("Save As...");
        saveAs.addActionListener(e -> save(true));
        buttons.add(open);
        buttons.add(save);
        buttons.add(saveAs);
        add(buttons, BorderLayout.NORTH);
        add(sourceScroll, BorderLayout.CENTER);
        JPanel message = new JPanel(new BorderLayout());
        errorLink.setName("grammarErrorLine");
        errorLink.setVisible(false);
        errorLink.addActionListener(e -> jumpToLine(Integer.parseInt(errorLink.getActionCommand())));
        status.setName("grammarStatus");
        message.add(errorLink, BorderLayout.WEST);
        message.add(status, BorderLayout.CENTER);
        add(message, BorderLayout.SOUTH);
        setSize(640, 700);
        setLocationRelativeTo(target);
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { requestClose(); }
        });
        debounce = new Timer(300, e -> apply());
        debounce.setRepeats(false);
        source.getDocument().addDocumentListener(new DocumentListener() {
            private void changed() {
                invalidateTraceMarker();
                if (!loading) {
                    updateTitle();
                    sourceMatchesPreview = false;
                    errorLink.setVisible(false);
                    status.setText("Validating...");
                    debounce.restart();
                }
            }
            public void insertUpdate(DocumentEvent e) { changed(); }
            public void removeUpdate(DocumentEvent e) { changed(); }
            public void changedUpdate(DocumentEvent e) { }
        });
        for (String property : APPEARANCE_PROPERTIES) target.addPropertyChangeListener(property, appearance);
        updateTitle();
        apply();
    }

    private void syncAppearance() {
        source.setBackground(target.getBackground());
        source.setForeground(target.getForeground());
        source.setCaretColor(target.getCaretColor());
        source.setSelectionColor(target.getSelectionColor());
        source.setSelectedTextColor(target.getSelectedTextColor());
        if (traceLine > 0) setTraceMarker(traceLine);
    }

    private String initialText(String name) throws IOException {
        if (name == null) return TEMPLATE;
        Path config = DefaultSyntaxKit.getConfigFolder();
        Path override = config == null ? null : config.resolve("grammars").resolve(name + ".syntax");
        if (override != null && Files.isRegularFile(override)) {
            file = override;
            return Files.readString(file, StandardCharsets.UTF_8);
        }
        try (InputStream in = RuleLexer.class.getResourceAsStream("/jsyntaxpane/" + name + ".syntax")) {
            if (in == null) throw new IOException("Cannot find grammar source: " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    void apply() {
        debounce.stop();
        try {
            RuleLexer.Definition definition = RuleLexer.read(new StringReader(source.getText()), name -> {
                if (name.matches("[\\w-]+")) {
                    Path parent = file == null ? null : file.toAbsolutePath().getParent();
                    Path local = parent == null ? null : parent.resolve(name + ".syntax");
                    if (local != null && Files.isRegularFile(local)) {
                        return Files.newBufferedReader(local, StandardCharsets.UTF_8);
                    }
                    Path config = DefaultSyntaxKit.getConfigFolder();
                    Path user = config == null ? null : config.resolve("grammars").resolve(name + ".syntax");
                    if (user != null && Files.isRegularFile(user)) {
                        return Files.newBufferedReader(user, StandardCharsets.UTF_8);
                    }
                }
                return RuleLexer.bundledReader(name);
            });
            errorLink.setVisible(false);
            status.setForeground(Color.GRAY);
            if (definition.isPatternLibrary()) {
                status.setText("Valid pattern library; previous preview remains active.");
                return;
            }
            SyntaxDocument test = new SyntaxDocument(definition.newLexer());
            test.insertString(0, target.getText(), null);
            preview.accept(label, definition);
            sourceMatchesPreview = true;
            status.setText("Valid - preview applied");
            status.setToolTipText(null);
        } catch (IOException | javax.swing.text.BadLocationException | IllegalArgumentException | IllegalStateException ex) {
            showError(ex);
        }
    }

    private void showError(Exception ex) {
        status.setForeground(new Color(0xB00020));
        String text = String.valueOf(ex.getMessage());
        Matcher match = ERROR_LINE.matcher(text);
        errorLink.setVisible(false);
        if (match.matches()) {
            try {
                int line = Integer.parseInt(match.group(1));
                if (line > 0 && line <= source.getDocument().getDefaultRootElement().getElementCount()) {
                    errorLink.setText("Line " + line + ":");
                    errorLink.setActionCommand(Integer.toString(line));
                    errorLink.setVisible(true);
                    text = match.group(2);
                }
            } catch (NumberFormatException ignored) {
                // Keep the full error when the line number is not navigable.
            }
        }
        status.setText(text.replace('\n', ' ').replace('\r', ' '));
        status.setToolTipText(text);
    }

    void jumpToLine(int line) {
        var root = source.getDocument().getDefaultRootElement();
        if (line > 0 && line <= root.getElementCount()) {
            int offset = root.getElement(line - 1).getStartOffset();
            source.setCaretPosition(offset);
            try {
                var location = source.modelToView2D(offset);
                if (location != null) source.scrollRectToVisible(location.getBounds());
            } catch (javax.swing.text.BadLocationException ex) {
                throw new IllegalStateException("Cannot navigate to grammar line " + line, ex);
            }
            source.requestFocusInWindow();
        }
    }

    void jumpToRule(int line) {
        if (sourceMatchesPreview && isShowing()) {
            toFront();
            requestFocus();
            jumpToLine(line);
            if (line > 0 && line <= source.getDocument().getDefaultRootElement().getElementCount()) {
                markTraceLine(line);
            }
        }
    }

    private void markTraceLine(int line) {
        clearTraceMarker();
        int offset = source.getDocument().getDefaultRootElement().getElement(line - 1).getStartOffset();
        try {
            traceHighlight = source.getHighlighter().addHighlight(offset, offset, this::paintTraceLine);
        } catch (BadLocationException ex) {
            throw new IllegalStateException("Cannot highlight grammar line " + line, ex);
        }
        traceLine = line;
        setTraceMarker(line);
        source.repaint();
    }

    private void setTraceMarker(int line) {
        Color color = SyntaxStyles.isDark(source.getBackground()) ? new Color(0x66bfff) : new Color(0x0065b3);
        traceMarkers.setMarker(line, new GutterMarkers.Marker(GutterMarkers.Shape.CIRCLE, color));
    }

    private void paintTraceLine(Graphics graphics, int start, int end, Shape bounds, JTextComponent editor) {
        try {
            Rectangle2D line = editor.modelToView2D(start);
            Rectangle clip = graphics.getClipBounds();
            if (line == null || clip == null) return;
            Color previous = graphics.getColor();
            graphics.setColor(SyntaxStyles.isDark(editor.getBackground())
                    ? new Color(0x3399ff).darker() : new Color(0x0078d7));
            Color tint = graphics.getColor();
            graphics.setColor(new Color(tint.getRed(), tint.getGreen(), tint.getBlue(), 55));
            graphics.fillRect(clip.x, (int) line.getY(), clip.width, (int) Math.ceil(line.getHeight()));
            graphics.setColor(previous);
        } catch (BadLocationException ex) {
            throw new IllegalStateException("Cannot paint traced grammar line", ex);
        }
    }

    private void invalidateTraceMarker() {
        if (traceLine < 0) return;
        traceLine = -1;
        long version = ++traceMarkerVersion;
        SwingUtilities.invokeLater(() -> {
            if (traceMarkerVersion == version) clearTraceMarker();
        });
    }

    private void clearTraceMarker() {
        traceMarkerVersion++;
        if (traceHighlight != null) {
            source.getHighlighter().removeHighlight(traceHighlight);
            traceHighlight = null;
        }
        traceMarkers.clear();
        traceLine = -1;
        source.repaint();
    }

    private boolean dirty() {
        return !source.getText().equals(savedText);
    }

    private void updateTitle() {
        setTitle("Grammar editor - " + (file == null ? label + " (bundled copy)" : file.toString())
                + (dirty() ? " *" : ""));
    }

    private boolean confirmDiscard() {
        if (!dirty()) return true;
        int answer = JOptionPane.showConfirmDialog(this, "Save changes to the grammar?", "Unsaved grammar",
                JOptionPane.YES_NO_CANCEL_OPTION);
        return answer == JOptionPane.NO_OPTION || answer == JOptionPane.YES_OPTION && save(false);
    }

    boolean requestClose() {
        if (!confirmDiscard()) return false;
        dispose();
        return true;
    }

    private void open() {
        if (!confirmDiscard()) return;
        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path selected = chooser.getSelectedFile().toPath();
        try {
            load(selected);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Cannot open grammar", JOptionPane.ERROR_MESSAGE);
        }
    }

    void load(Path selected) throws IOException {
        String text = Files.readString(selected, StandardCharsets.UTF_8);
        clearTraceMarker();
        sourceMatchesPreview = false;
        loading = true;
        try {
            source.setText(text);
        } finally {
            loading = false;
        }
        file = selected;
        label = selected.getFileName().toString();
        savedText = text;
        updateTitle();
        apply();
    }

    private boolean save(boolean saveAs) {
        Path destination = file;
        if (saveAs || destination == null) {
            JFileChooser chooser = new JFileChooser();
            if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return false;
            destination = chooser.getSelectedFile().toPath();
            if (Files.exists(destination) && JOptionPane.showConfirmDialog(this, "Replace existing file?",
                    "Save grammar", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return false;
        }
        try {
            saveTo(destination);
            return true;
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Cannot save grammar", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    void saveTo(Path destination) throws IOException {
        Files.writeString(destination, source.getText(), StandardCharsets.UTF_8);
        file = destination;
        label = destination.getFileName().toString();
        savedText = source.getText();
        updateTitle();
        apply();
    }

    @Override public void dispose() {
        debounce.stop();
        for (String property : APPEARANCE_PROPERTIES) target.removePropertyChangeListener(property, appearance);
        super.dispose();
        closed.run();
    }
}
