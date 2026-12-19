package jsyntaxpane;

import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultEditorKit;
import jsyntaxpane.actions.DefaultSyntaxAction;
import jsyntaxpane.components.SyntaxComponent;
import jsyntaxpane.util.Configuration;
import jsyntaxpane.util.JarServiceProvider;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class ReflectionConstructionTest {
    private static final IllegalStateException CONSTRUCTOR_FAILURE = new IllegalStateException("constructor failed");

    @Test
    public void actionConstructionReportsMissingAndFailingConstructors() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            TestKit kit = new TestKit();
            JEditorPane editor = new JEditorPane();
            kit.config.put("Action.test", GoodAction.class.getName());
            kit.addActions(editor);
            assertTrue(editor.getActionMap().get("test") instanceof GoodAction);

            kit.config.put("Action.test", PackageAction.class.getName());
            kit.addActions(editor);
            assertTrue(editor.getActionMap().get("test") instanceof PackageAction);

            kit.config.put("Action.test", NoDefaultAction.class.getName());
            IllegalArgumentException missing = assertThrows(IllegalArgumentException.class, () -> kit.addActions(editor));
            assertTrue(missing.getCause() instanceof NoSuchMethodException);

            kit.config.put("Action.test", PrivateAction.class.getName());
            IllegalArgumentException inaccessible = assertThrows(IllegalArgumentException.class,
                    () -> kit.addActions(editor));
            assertTrue(inaccessible.getCause() instanceof IllegalAccessException);

            kit.config.put("Action.test", FailingAction.class.getName());
            assertSame(CONSTRUCTOR_FAILURE, assertThrows(IllegalStateException.class, () -> kit.addActions(editor)));
        });
    }

    @Test
    public void componentAndEditorKitConstructionReportFailures() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            TestKit kit = new TestKit();
            JEditorPane editor = new JEditorPane();
            kit.installComponent(editor, TestComponent.class.getName());
            assertTrue(kit.isComponentInstalled(editor, TestComponent.class.getName()));
            kit.deinstallComponent(editor, TestComponent.class.getName());
            assertFalse(kit.isComponentInstalled(editor, TestComponent.class.getName()));
            assertSame(CONSTRUCTOR_FAILURE, assertThrows(IllegalStateException.class,
                    () -> kit.installComponent(editor, FailingComponent.class.getName())));

            IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
                    () -> DefaultSyntaxKit.registerContentType("text/test-missing", NoDefaultKit.class.getName()));
            assertTrue(missing.getCause() instanceof NoSuchMethodException);
            IllegalArgumentException failed = assertThrows(IllegalArgumentException.class,
                    () -> DefaultSyntaxKit.registerContentType("text/test-failed", FailingKit.class.getName()));
            assertSame(CONSTRUCTOR_FAILURE, failed.getCause());
        });
    }

    @Test
    public void serviceProvidersContinueAfterConstructorFailures() throws Exception {
        Logger logger = Logger.getLogger(JarServiceProvider.class.getName());
        List<LogRecord> records = new ArrayList<>();
        Handler handler = new Handler() {
            @Override public void publish(LogRecord record) { records.add(record); }
            @Override public void flush() { }
            @Override public void close() { }
        };
        boolean useParentHandlers = logger.getUseParentHandlers();
        logger.setUseParentHandlers(false);
        logger.addHandler(handler);
        try {
            List<Object> providers = JarServiceProvider.getServiceProviders(TestService.class);
            assertEquals(1, providers.size());
            assertTrue(providers.get(0) instanceof GoodProvider);
            assertTrue(records.stream().anyMatch(record -> record.getThrown() == CONSTRUCTOR_FAILURE));
            assertTrue(records.stream().anyMatch(record -> record.getThrown() instanceof NoSuchMethodException));
        } finally {
            logger.removeHandler(handler);
            logger.setUseParentHandlers(useParentHandlers);
        }
    }

    private static final class TestKit extends DefaultSyntaxKit {
        final Configuration config = new Configuration(TestKit.class);
        TestKit() { super((Lexer) null); }
        @Override public Configuration getConfig() { return config; }
    }

    public static class GoodAction extends DefaultSyntaxAction {
        public GoodAction() { super("test"); }
    }

    public static class NoDefaultAction extends DefaultSyntaxAction {
        public NoDefaultAction(String name) { super(name); }
    }

    public static class PackageAction extends DefaultSyntaxAction {
        PackageAction() { super("test"); }
    }

    public static class PrivateAction extends DefaultSyntaxAction {
        private PrivateAction() { super("test"); }
    }

    public static class FailingAction extends DefaultSyntaxAction {
        public FailingAction() { super("test"); throw CONSTRUCTOR_FAILURE; }
    }

    public static class TestComponent implements SyntaxComponent {
        @Override public void config(Configuration config) { }
        @Override public void install(JEditorPane editor) { }
        @Override public void deinstall(JEditorPane editor) { }
    }

    public static class FailingComponent extends TestComponent {
        public FailingComponent() { throw CONSTRUCTOR_FAILURE; }
    }

    public static class NoDefaultKit extends DefaultEditorKit {
        public NoDefaultKit(String name) { }
    }

    public static class FailingKit extends DefaultEditorKit {
        public FailingKit() { throw CONSTRUCTOR_FAILURE; }
    }

    public interface TestService { }
    public static class GoodProvider implements TestService { }
    public static class NoDefaultProvider implements TestService {
        public NoDefaultProvider(String name) { }
    }
    public static class FailingProvider implements TestService {
        public FailingProvider() { throw CONSTRUCTOR_FAILURE; }
    }
}
