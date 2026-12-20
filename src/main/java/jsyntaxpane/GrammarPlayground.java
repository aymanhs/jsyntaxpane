package jsyntaxpane;

import java.awt.BorderLayout;
import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JButton;
import javax.swing.JEditorPane;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import jsyntaxpane.lexers.RuleLexer;

/**
 * A live grammar editor for the {@link SyntaxTester}: edit a {@code .syntax} grammar and the
 * target editor is re-highlighted as you type. It starts with the grammar of the target's current
 * language (a copy to tweak) or with a small template for a language of your own.
 */
final class GrammarPlayground extends JFrame {

    static final String TEMPLATE = """
            language "Example"
            initial CODE

            # Rules are tried in order at the current position; the first match wins.
            state CODE:
              /[ \\t]+/ -> skip
              "#" -> COMMENT, push LINE_COMMENT
              "\\"" -> STRING, push STRING
              words "if else while return function" -> KEYWORD
              /[A-Za-z_]\\w*/ -> IDENTIFIER
              /[0-9]+(?:\\.[0-9]+)?/ -> NUMBER
              "{" -> OPERATOR, pair 1
              "}" -> OPERATOR, pair -1
              otherwise -> OPERATOR

            state LINE_COMMENT:
              otherwise -> COMMENT
              eol -> pop

            state STRING:
              "\\"" -> STRING, pop
              /\\\\./ -> STRING2
              otherwise -> STRING
            """;

    private final JEditorPane target;
    private final JEditorPane source = new JEditorPane();
    private final JLabel status = new JLabel(" ");
    private final Timer debounce;
    /** Names the kits made from the edited grammar; the language being edited when the window opened. */
    private final String name;

    GrammarPlayground(JEditorPane target) {
        super("Grammar playground");
        this.target = target;
        this.name = target.getEditorKit() instanceof DefaultSyntaxKit kit && kit.getSyntaxName() != null
                ? kit.getSyntaxName() : "playground";
        source.setContentType("text/syntax");
        source.setText(initialText());

        JButton template = new JButton("Template");
        template.setToolTipText("Start a new language from a small example");
        template.addActionListener(e -> source.setText(TEMPLATE));
        JButton load = new JButton("Open...");
        load.addActionListener(e -> open());
        JButton save = new JButton("Save...");
        save.addActionListener(e -> save());
        JPanel buttons = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT));
        buttons.add(template);
        buttons.add(load);
        buttons.add(save);

        setLayout(new BorderLayout());
        add(buttons, BorderLayout.NORTH);
        add(new JScrollPane(source), BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        setSize(640, 700);
        setLocationRelativeTo(target);

        debounce = new Timer(300, e -> apply());
        debounce.setRepeats(false);
        source.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { debounce.restart(); }
            public void removeUpdate(DocumentEvent e) { debounce.restart(); }
            public void changedUpdate(DocumentEvent e) { }
        });
        apply();
    }

    private String initialText() {
        if (target.getEditorKit() instanceof DefaultSyntaxKit kit && kit.getSyntaxName() != null) {
            try (InputStream in = RuleLexer.class.getResourceAsStream("/jsyntaxpane/" + kit.getSyntaxName() + ".syntax")) {
                if (in != null) {
                    return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            } catch (IOException ex) {
                // fall through to the template
            }
        }
        return TEMPLATE;
    }

    /** Compiles the grammar and, when it is valid, shows the target's text with it. */
    private void apply() {
        RuleLexer.Definition definition;
        try {
            definition = RuleLexer.read(new StringReader(source.getText()));
        } catch (IOException | RuntimeException ex) {
            status.setForeground(new Color(0xB00020));
            status.setText(String.valueOf(ex.getMessage()));
            return;
        }
        status.setForeground(Color.GRAY);
        status.setText("OK - applied to the editor in the main window");
        try {
            String text = target.getText();
            int caret = Math.min(target.getCaretPosition(), text.length());
            DefaultSyntaxKit kit = new DefaultSyntaxKit(name, definition);
            target.setEditorKit(kit);
            Document doc = kit.createDefaultDocument();
            doc.insertString(0, text, null);
            target.setDocument(doc);
            target.setCaretPosition(caret);
        } catch (BadLocationException ex) {
            status.setText(ex.getMessage());
        }
    }

    private void open() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                source.setText(Files.readString(fc.getSelectedFile().toPath(), StandardCharsets.UTF_8));
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage());
            }
        }
    }

    private void save() {
        JFileChooser fc = new JFileChooser();
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                Files.writeString(Path.of(fc.getSelectedFile().getPath()), source.getText(), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage());
            }
        }
    }
}
