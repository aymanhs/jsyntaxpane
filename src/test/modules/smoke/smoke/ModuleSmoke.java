package smoke;

import java.util.Locale;
import java.util.ResourceBundle;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.Action;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import jsyntaxpane.DefaultSyntaxKit;
import jsyntaxpane.SyntaxDocument;
import jsyntaxpane.SyntaxTester;
import jsyntaxpane.TokenType;
import jsyntaxpane.actions.DefaultSyntaxAction;
import jsyntaxpane.fold.Fold;
import jsyntaxpane.fold.FoldModel;
import jsyntaxpane.fold.FoldSpec;
import jsyntaxpane.util.JarServiceProvider;

public class ModuleSmoke {
    public static void main(String[] args) throws Exception {
        boolean withFlatLaf = args.length != 0;
        if (!DefaultSyntaxKit.class.getModule().isNamed()
                || ModuleLayer.boot().findModule("com.formdev.flatlaf").isPresent() != withFlatLaf) {
            throw new AssertionError("Unexpected module resolution");
        }
        if (!DefaultSyntaxKit.class.getDeclaredField("lexer").trySetAccessible()
                || ResourceBundle.getBundle("jsyntaxpane.Bundle", Locale.ENGLISH,
                        DefaultSyntaxKit.class.getModule()).getString("SyntaxTester.title").isEmpty()) {
            throw new AssertionError("Reflective access or resource bundles are unavailable");
        }
        Path config = Files.createTempDirectory("jsyntaxpane-module-config");
        try {
            DefaultSyntaxKit.initKit(config);
            if (!Files.readString(config.resolve("config.properties")).contains("# Components = ")) {
                throw new AssertionError("Modular configuration template is unavailable");
            }
        } finally {
            Files.deleteIfExists(config.resolve("config.properties"));
            Files.delete(config);
        }
        SwingUtilities.invokeAndWait(() -> {
            DefaultSyntaxKit.initKit();
            JEditorPane editor = new JEditorPane();
            new JScrollPane(editor);
            editor.setContentType("text/java");
            editor.setText("public class Example {}");
            SyntaxDocument document = (SyntaxDocument) editor.getDocument();
            FoldSpec foldSpec = document.getFoldSpec();
            java.util.List<Fold> folds = document.getFolds();
            FoldModel foldModel = FoldModel.of(document);
            if (foldSpec == null || folds == null || foldModel == null) {
                throw new AssertionError("Folding API is unavailable");
            }
            if (!("text/java".equals(((DefaultSyntaxKit) editor.getEditorKit()).getContentType()))
                    || ((SyntaxDocument) editor.getDocument()).getTokenAt(0).type() != TokenType.KEYWORD) {
                throw new AssertionError("Java kit or lexer failed");
            }
            if (editor.getActionMap().get("find").getValue(Action.SMALL_ICON) == null
                    || JarServiceProvider.readProperties("jsyntaxpane/defaultsyntaxkit/config").isEmpty()) {
                throw new AssertionError("Configuration or icon resources are unavailable");
            }
            DefaultSyntaxKit kit = (DefaultSyntaxKit) editor.getEditorKit();
            kit.setProperty("Action.modular-test", CustomAction.class.getName());
            try {
                kit.addActions(editor);
                if (!(editor.getActionMap().get("modular-test") instanceof CustomAction)) {
                    throw new AssertionError("Modular extension action failed");
                }
            } finally {
                kit.getConfig().remove("Action.modular-test");
            }
            if (withFlatLaf) {
                SyntaxTester tester = new SyntaxTester();
                tester.dispose();
            }
        });
    }

    public static class CustomAction extends DefaultSyntaxAction {
        public CustomAction() {
            super("modular-test");
        }
    }
}
