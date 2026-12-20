package jsyntaxpane;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import javax.script.AbstractScriptEngine;
import javax.script.Bindings;
import javax.script.ScriptContext;
import javax.script.ScriptEngine;
import javax.script.ScriptEngineFactory;
import javax.script.ScriptException;
import javax.script.SimpleBindings;
import javax.swing.text.Segment;
import jsyntaxpane.actions.ScriptAction;
import jsyntaxpane.lexers.SimpleRegexLexer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class ResourceCleanupTest {
    private static final String SCRIPT = "test-script.js";
    private static final String ENGINE_SERVICE = "META-INF/services/javax.script.ScriptEngineFactory";
    private static boolean failEvaluation;

    @Test
    public void scriptStreamClosesOnSuccessAndEvaluationFailure() throws Exception {
        AtomicBoolean closed = new AtomicBoolean();
        URL script = resource("test:script", "example", closed);
        URL service = resource("test:engine", TestEngineFactory.class.getName(), new AtomicBoolean());
        URL classes = ScriptAction.class.getProtectionDomain().getCodeSource().getLocation();
        ClassLoader original = Thread.currentThread().getContextClassLoader();

        try (URLClassLoader loader = new URLClassLoader(new URL[]{classes}, original) {
            @Override
            protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (!name.equals(ScriptAction.class.getName())) {
                    return super.loadClass(name, resolve);
                }
                Class<?> type = findLoadedClass(name);
                if (type == null) {
                    type = findClass(name);
                }
                if (resolve) {
                    resolveClass(type);
                }
                return type;
            }

            @Override
            public URL getResource(String name) {
                return name.equals(SCRIPT) ? script : super.getResource(name);
            }

            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                return name.equals(ENGINE_SERVICE)
                        ? Collections.enumeration(List.of(service)) : super.getResources(name);
            }
        }) {
            Thread.currentThread().setContextClassLoader(loader);
            Class<?> type = loader.loadClass(ScriptAction.class.getName());
            Object action = type.getConstructor().newInstance();

            failEvaluation = false;
            type.getMethod("getScriptFromURL", String.class).invoke(action, SCRIPT);
            assertTrue(closed.get(), "Script stream must close after evaluation");

            closed.set(false);
            failEvaluation = true;
            InvocationTargetException failure = assertThrows(InvocationTargetException.class,
                    () -> type.getMethod("getScriptFromURL", String.class).invoke(action, SCRIPT));
            assertTrue(failure.getCause() instanceof IllegalStateException);
            assertTrue(closed.get(), "Script stream must close when evaluation fails");
        } finally {
            failEvaluation = false;
            Thread.currentThread().setContextClassLoader(original);
        }
    }

    @Test
    public void regexPropertiesFileClosesOnSuccessAndMalformedInput() throws Exception {
        Path descriptors = Path.of("/proc/self/fd");
        Path file = Files.createTempFile("jsyntaxpane-regex-", ".properties");
        try {
            Files.writeString(file, "KEYWORD=hello\n");
            SimpleRegexLexer lexer = new SimpleRegexLexer(file.toString());
            List<Token> tokens = new ArrayList<>();
            lexer.parse(new Segment("hello".toCharArray(), 0, 5), 0, tokens);
            assertEquals(List.of(new Token(TokenType.KEYWORD, 0, 5)), tokens);
            if (Files.isDirectory(descriptors)) {
                assertEquals(0, openHandles(descriptors, file), "Properties file must close after loading");
            }

            Files.writeString(file, "KEYWORD=\\uInvalid\n");
            assertThrows(IllegalArgumentException.class, () -> new SimpleRegexLexer(file.toString()));
            if (Files.isDirectory(descriptors)) {
                assertEquals(0, openHandles(descriptors, file), "Properties file must close after a parse error");
            }
        } finally {
            Files.delete(file);
        }
    }

    private static long openHandles(Path descriptors, Path file) throws IOException {
        try (Stream<Path> entries = Files.list(descriptors)) {
            return entries.filter(entry -> {
                try {
                    return Files.readSymbolicLink(entry).equals(file);
                } catch (NoSuchFileException ex) {
                    return false;
                } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                }
            }).count();
        }
    }

    private static URL resource(String name, String content, AtomicBoolean closed) throws Exception {
        return URL.of(java.net.URI.create(name), new URLStreamHandler() {
            @Override
            protected URLConnection openConnection(URL url) {
                return new URLConnection(url) {
                    @Override public void connect() { }
                    @Override public InputStream getInputStream() {
                        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)) {
                            @Override public void close() throws IOException {
                                closed.set(true);
                                super.close();
                            }
                        };
                    }
                };
            }
        });
    }

    public static class TestEngineFactory implements ScriptEngineFactory {
        @Override public String getEngineName() { return "Test"; }
        @Override public String getEngineVersion() { return "1"; }
        @Override public List<String> getExtensions() { return List.of("js"); }
        @Override public List<String> getMimeTypes() { return List.of(); }
        @Override public List<String> getNames() { return List.of("test"); }
        @Override public String getLanguageName() { return "Test"; }
        @Override public String getLanguageVersion() { return "1"; }
        @Override public Object getParameter(String key) { return null; }
        @Override public String getMethodCallSyntax(String obj, String method, String... args) { return ""; }
        @Override public String getOutputStatement(String text) { return ""; }
        @Override public String getProgram(String... statements) { return ""; }

        // a public service provider must expose the script types; the test module does not export them to clients
        @SuppressWarnings("exports")
        @Override
        public ScriptEngine getScriptEngine() {
            return new AbstractScriptEngine() {
                @Override public Object eval(String script, ScriptContext context) { throw new UnsupportedOperationException(); }
                @Override public Object eval(Reader reader, ScriptContext context) throws ScriptException {
                    if (failEvaluation) {
                        throw new IllegalStateException("evaluation failed");
                    }
                    try {
                        assertEquals('e', reader.read());
                    } catch (IOException ex) {
                        throw new ScriptException(ex);
                    }
                    return null;
                }
                @Override public Bindings createBindings() { return new SimpleBindings(); }
                @Override public ScriptEngineFactory getFactory() { return TestEngineFactory.this; }
            };
        }
    }
}
