package jsyntaxpane;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.Properties;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicBoolean;
import jsyntaxpane.util.JarServiceProvider;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class LocalizationTest {
    private static final String[] LANGUAGES = {"cs", "fr", "es", "pt", "ru"};
    private static final String[] FIND = {"Hledat", "Rechercher", "Buscar", "Buscar", "Найти"};
    private static final String[] SURROUND = {"Obklopit", "Entourer avec", "Rodear con", "Envolver com", "Обернуть"};
    private static final String[] LINE_TITLE = {"Přejít na řádek", "Aller à la ligne",
        "Ir a la línea", "Ir para a linha", "Перейти к строке"};
    private static final String[] IGNORE_CASE = {"Ignorovat velikost písmen", "Ignorer la casse",
        "Ignorar mayúsculas", "Ignorar maiúsculas", "Без учёта регистра"};
    private static final String DEFAULT_CONFIG = "jsyntaxpane/defaultsyntaxkit/config";

    @Test
    public void translationsCoverBundleAndPreserveFormatArguments() throws Exception {
        Properties base = readBundle("Bundle.properties");
        for (int i = 0; i < LANGUAGES.length; i++) {
            String language = LANGUAGES[i];
            Properties translation = readBundle("Bundle_" + language + ".properties");
            assertEquals(base.stringPropertyNames(), translation.stringPropertyNames(), language);
            assertEquals(LINE_TITLE[i], translation.getProperty("GotoLineDialog.title"), language);
            assertEquals(IGNORE_CASE[i], translation.getProperty("QuickFindDialog.jChkIgnoreCase.text"), language);

            Locale locale = Locale.of(language);
            ResourceBundle bundle = ResourceBundle.getBundle("jsyntaxpane.Bundle", locale,
                    ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT));
            assertEquals(locale, bundle.getLocale());
            assertEquals(LINE_TITLE[i], bundle.getString("GotoLineDialog.title"), language);
            assertEquals(translation.getProperty("DocumentSearchData.Find"),
                    bundle.getString("DocumentSearchData.Find"));
            String message = new MessageFormat(bundle.getString("DocumentSearchData.SearchStringNotFound"), locale)
                    .format(new Object[]{"example"});
            assertTrue(message.contains("example"), language);
            assertEquals("2/5", new MessageFormat(bundle.getString("QuickFindDialog.MatchCount"), locale)
                    .format(new Object[]{2, 5}));
        }
        ResourceBundle fallback = ResourceBundle.getBundle("jsyntaxpane.Bundle", Locale.of("zz"),
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT));
        assertEquals(base.getProperty("DocumentSearchData.Find"), fallback.getString("DocumentSearchData.Find"));
    }

    @Test
    public void localizedConfigurationsOverrideLabelsAndRetainDefaults() throws Exception {
        Properties defaultKeys = readConfig("defaultsyntaxkit/config_de.properties");
        Properties javaKeys = readBundle("java_de.properties");
        Properties english = JarServiceProvider.readProperties(DEFAULT_CONFIG, Locale.ENGLISH);
        for (int i = 0; i < LANGUAGES.length; i++) {
            String language = LANGUAGES[i];
            assertEquals(defaultKeys.stringPropertyNames(),
                    readConfig("defaultsyntaxkit/config_" + language + ".properties").stringPropertyNames(), language);
            assertEquals(javaKeys.stringPropertyNames(),
                    readBundle("java_" + language + ".properties").stringPropertyNames(), language);

            Locale locale = Locale.of(language, "ZZ");
            Properties config = JarServiceProvider.readProperties(DEFAULT_CONFIG, locale);
            assertEquals(FIND[i], config.getProperty("Action.find.MenuText"));
            assertEquals(english.getProperty("Action.find"), config.getProperty("Action.find"));
            java.util.Map<String, String> java = GrammarConfig.compile(
                    jsyntaxpane.lexers.RuleLexer.bundled("java").header(),
                    DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class), "java", locale);
            assertEquals(SURROUND[i], java.get("Submenu_surround"));
            assertEquals(readUtf8("java_" + language + ".properties").getProperty("action.surround-try.text"),
                    java.get("Action.surround-try.MenuText"));
        }
    }

    @Test
    public void configurationResourcesAreClosedAfterReading() throws Exception {
        AtomicBoolean closed = new AtomicBoolean();
        URL resource = URL.of(java.net.URI.create("test:config"), new URLStreamHandler() {
            @Override
            protected URLConnection openConnection(URL url) {
                return new URLConnection(url) {
                    @Override public void connect() { }
                    @Override public InputStream getInputStream() {
                        return new ByteArrayInputStream("key=value\n".getBytes(StandardCharsets.UTF_8)) {
                            @Override public void close() throws IOException {
                                closed.set(true);
                                super.close();
                            }
                        };
                    }
                };
            }
        });
        URL classes = JarServiceProvider.class.getProtectionDomain().getCodeSource().getLocation();
        try (URLClassLoader loader = new URLClassLoader(new URL[]{classes}, null) {
            @Override public URL getResource(String name) {
                return name.equals("test/config.properties") ? resource : super.getResource(name);
            }
        }) {
            Class<?> provider = loader.loadClass(JarServiceProvider.class.getName());
            Properties result = (Properties) provider.getMethod("readProperties", String.class)
                    .invoke(null, "test/config");
            assertEquals("value", result.getProperty("key"));
            assertTrue(closed.get(), "Configuration stream must be closed");
        }
    }

    /** Grammar translation files are UTF-8. */
    private Properties readUtf8(String name) throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/jsyntaxpane/" + name)) {
            assertNotNull(input, name);
            Properties properties = new Properties();
            properties.load(new InputStreamReader(input, StandardCharsets.UTF_8));
            return properties;
        }
    }

    private Properties readBundle(String name) throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/jsyntaxpane/" + name)) {
            assertNotNull(input, name);
            Properties properties = new Properties();
            properties.load(input);
            return properties;
        }
    }

    private Properties readConfig(String name) throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/META-INF/services/jsyntaxpane/" + name)) {
            assertNotNull(input, name);
            Properties properties = new Properties();
            properties.load(new InputStreamReader(input, StandardCharsets.UTF_8));
            return properties;
        }
    }
}
