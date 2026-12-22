package jsyntaxpane;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import jsyntaxpane.Problem.Severity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigFolderTest {

	@TempDir Path dir;

	@AfterEach
	void restore() {
		DefaultSyntaxKit.setTheme(null);
		Themes.loadFolder(dir.resolve("no-such-folder"), new java.util.ArrayList<>()); // forget the folder's themes
		DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class).remove("ConfigFolderTest.key");
		DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class).remove("RightMarginColumn");
		DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class).remove("Theme");
	}

	@Test
	void configPropertiesOverridesDefaults() throws Exception {
		Files.writeString(dir.resolve("config.properties"), "ConfigFolderTest.key = é1\nRightMarginColumn = 77\n");
		List<Problem> problems = DefaultSyntaxKit.initKit(dir);
		assertEquals(List.of(), problems);
		assertEquals("é1", DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class).getString("ConfigFolderTest.key"));
		assertEquals("77", DefaultSyntaxKit.getConfig("java").getString("RightMarginColumn"));
	}

	@Test
	void missingFolderGetsCommentedTemplate() throws Exception {
		Path folder = dir.resolve("nested/config");
		assertEquals(List.of(), DefaultSyntaxKit.initKit(folder));
		assertEquals(List.of(), DefaultSyntaxKit.getConfigProblems());
		Path file = folder.resolve("config.properties");
		String template = Files.readString(file);
		assertTrue(template.contains("# Theme = monokai"));
		assertTrue(template.contains("# Components = "));
		Properties properties = new Properties();
		try (var reader = Files.newBufferedReader(file)) {
			properties.load(reader);
		}
		assertTrue(properties.isEmpty(), "the template must not override bundled defaults");
		assertEquals(List.of(), DefaultSyntaxKit.initKit(folder));
		assertEquals(template, Files.readString(file));
	}

	@Test
	void templateCreationFailureIsLoggedButDoesNotPreventInitialization() throws Exception {
		Path parent = Files.writeString(dir.resolve("not-a-directory"), "unchanged");
		Logger logger = Logger.getLogger(DefaultSyntaxKit.class.getName());
		List<LogRecord> records = new java.util.ArrayList<>();
		Handler handler = new Handler() {
			@Override public void publish(LogRecord record) { records.add(record); }
			@Override public void flush() {}
			@Override public void close() {}
		};
		logger.addHandler(handler);
		try {
			assertEquals(List.of(), DefaultSyntaxKit.initKit(parent.resolve("config")));
			assertTrue(records.stream().anyMatch(r -> r.getMessage().contains("Cannot create configuration template")));
			assertEquals("unchanged", Files.readString(parent));
		} finally {
			logger.removeHandler(handler);
		}
	}

	@Test
	void generatedTemplateCanBeEditedAndIsNeverOverwritten() throws Exception {
		DefaultSyntaxKit.initKit(dir);
		Path file = dir.resolve("config.properties");
		String edited = Files.readString(file).replace("# Theme = monokai", "Theme = solarized-light")
			.replace("# RightMarginColumn = 100", "RightMarginColumn = 100");
		Files.writeString(file, edited);
		assertEquals(List.of(), DefaultSyntaxKit.initKit(dir));
		assertEquals(edited, Files.readString(file));
		assertEquals("solarized-light", DefaultSyntaxKit.getTheme());
		assertEquals("100", DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class).getString("RightMarginColumn"));
	}

	@Test
	void lineWithoutEqualsIsIgnoredAndReported() throws Exception {
		Files.writeString(dir.resolve("config.properties"),
			"# c\nConfigFolderTest.key = ok\n\nstray\nlong = a \\\ncontinued\n");
		List<Problem> problems = DefaultSyntaxKit.initKit(dir);
		assertEquals(1, problems.size());
		assertEquals(4, problems.get(0).line());
		assertEquals(Severity.WARNING, problems.get(0).severity());
		assertEquals("ok", DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class).getString("ConfigFolderTest.key"));
		assertNull(DefaultSyntaxKit.getConfig(DefaultSyntaxKit.class).getString("stray"));
	}

	@Test
	void throwIfAnyCarriesAll() {
		List<Problem> ps = List.of(new Problem(dir, 1, "a", Severity.ERROR), new Problem(dir, 0, "b", Severity.WARNING));
		IllegalStateException ex = assertThrows(IllegalStateException.class, () -> Problem.throwIfAny(ps));
		assertEquals(2, ex.getSuppressed().length);
		assertTrue(Problem.format(ps).contains(dir + ":1: a"));
		Problem.throwIfAny(List.of());
	}

	private Path grammar(String name, String text) throws Exception {
		Path g = dir.resolve("grammars");
		Files.createDirectories(g);
		return Files.writeString(g.resolve(name + ".syntax"), text);
	}


	@Test
	void userGrammarRegistersAndLexes() throws Exception {
		grammar("tiny", "language \"Tiny\"\ntype text/x-tiny\nfiles tiny\nstate CODE:\n  /#.*/ -> COMMENT\n");
		assertEquals(List.of(), DefaultSyntaxKit.initKit(dir));
		assertTrue(java.util.Arrays.asList(DefaultSyntaxKit.getContentTypes()).contains("text/x-tiny"));
		assertEquals("text/x-tiny", jsyntaxpane.workspace.ContentTypes.forFile(Path.of("a.tiny")));
		var pane = new javax.swing.JEditorPane();
		pane.setContentType("text/x-tiny");
		assertTrue(pane.getEditorKit() instanceof DefaultSyntaxKit);
	}

	@Test
	void patternLibrariesCanBeImportedWithoutRegistrationWarnings() throws Exception {
		grammar("sharedpatterns", "patterns:\n  name /[a-z]+/\n");
		grammar("usespatterns", """
				type text/x-usespatterns
				import "sharedpatterns" as shared
				state CODE:
				  /{{shared.name}}/ -> IDENTIFIER
				""");
		List<Problem> problems = DefaultSyntaxKit.initKit(dir);
		assertEquals(List.of(), problems, Problem.format(problems));
		SyntaxDocument doc = new SyntaxDocument(jsyntaxpane.lexers.RuleLexer.bundled("usespatterns").newLexer());
		doc.insertString(0, "hello", null);
		assertEquals(TokenType.IDENTIFIER, doc.getTokenAt(0).type());
	}

	@Test
	void badGrammarIsAProblemWithLine() throws Exception {
		Path f = grammar("broken", "language \"B\"\ntype text/x-broken\nstate CODE:\n  bogus rule here\n");
		List<Problem> problems = DefaultSyntaxKit.initKit(dir);
		assertEquals(1, problems.size(), Problem.format(problems));
		assertEquals(f, problems.get(0).file());
		assertEquals(Severity.ERROR, problems.get(0).severity());
		assertTrue(problems.get(0).line() > 0, problems.get(0).toString());
		assertFalse(java.util.Arrays.asList(DefaultSyntaxKit.getContentTypes()).contains("text/x-broken"));
	}

	@Test
	void badReplacementKeepsBundledGrammar() throws Exception {
		grammar("java", "this is not a grammar\n");
		List<Problem> problems = DefaultSyntaxKit.initKit(dir);
		assertEquals(1, problems.size());
		assertNotNull(jsyntaxpane.lexers.RuleLexer.bundled("java").header().language());
	}

	@Test
	void extendsUnknownIsSkipped() throws Exception {
		grammar("orphan", "type text/x-orphan\nextends nosuch\nstate CODE:\n  /a/ -> KEYWORD\n");
		List<Problem> problems = DefaultSyntaxKit.initKit(dir);
		assertEquals(1, problems.size(), Problem.format(problems));
		assertTrue(problems.get(0).message().contains("nosuch"));
	}

	@Test
	void duplicateTypeIsWarned() throws Exception {
		grammar("a1", "type text/x-dup\nstate CODE:\n  /a/ -> KEYWORD\n");
		grammar("a2", "type text/x-dup\nstate CODE:\n  /b/ -> KEYWORD\n");
		List<Problem> problems = DefaultSyntaxKit.initKit(dir);
		assertEquals(1, problems.size(), Problem.format(problems));
		assertEquals(Severity.WARNING, problems.get(0).severity());
		assertTrue(problems.get(0).file().endsWith("a2.syntax"));
	}

	private Path theme(String name, String text) throws Exception {
		Path t = dir.resolve("themes");
		Files.createDirectories(t);
		return Files.writeString(t.resolve(name + ".properties"), text);
	}

	private static String kw() {
		return DefaultSyntaxKit.getConfig("java").getString("Style.KEYWORD");
	}

	@Test
	void bundledThemesAreListedAndApplied() {
		assertTrue(DefaultSyntaxKit.getThemes().containsAll(List.of("monokai", "solarized-light")));
		String before = kw();
		DefaultSyntaxKit.setTheme("solarized-light");
		assertEquals("solarized-light", DefaultSyntaxKit.getTheme());
		assertTrue(kw().toLowerCase().startsWith("0x859900"), kw());
		DefaultSyntaxKit.setTheme(null);
		assertEquals(before, kw());
		assertThrows(IllegalArgumentException.class, () -> DefaultSyntaxKit.setTheme("nope"));
	}

	@Test
	void switchingThemesRestoresWhatTheFirstReplaced() {
		String before = DefaultSyntaxKit.getConfig("java").getString("DarkStyle.KEYWORD");
		DefaultSyntaxKit.setTheme("monokai");
		DefaultSyntaxKit.setTheme("solarized-light");
		assertEquals(before, DefaultSyntaxKit.getConfig("java").getString("DarkStyle.KEYWORD"));
	}

	@Test
	void themeKeyAndFolderThemeWin() throws Exception {
		theme("monokai", "Style.KEYWORD = 0x123456, 1\n");
		theme("mine", "Style.STRING = 0x654321, 0\nStyle.BOGUS = 0x1, 0\nfont = x\nStyle.COMMENT = zz\n");
		Files.writeString(dir.resolve("config.properties"), "Theme = mine\n");
		List<Problem> problems = DefaultSyntaxKit.initKit(dir);
		assertEquals(3, problems.size(), Problem.format(problems));
		assertTrue(problems.stream().allMatch(p -> p.severity() == Severity.WARNING && p.file().endsWith("mine.properties")));
		assertEquals("mine", DefaultSyntaxKit.getTheme());
		assertTrue(DefaultSyntaxKit.getConfig("java").getString("Style.STRING").startsWith("0x654321"));
		DefaultSyntaxKit.setTheme("monokai"); // the folder's file replaces the bundled one
		assertTrue(kw().startsWith("0x123456"), kw());
	}

	@Test
	void unknownThemeKeyIsAProblem() throws Exception {
		Files.writeString(dir.resolve("config.properties"), "Theme = nosuch\n");
		List<Problem> problems = DefaultSyntaxKit.initKit(dir);
		assertEquals(1, problems.size());
		assertTrue(problems.get(0).message().contains("monokai"), problems.get(0).message());
		assertNull(DefaultSyntaxKit.getTheme());
	}

	@Test
	void themeIndexMatchesBundledFiles() throws Exception {
		for (String name : jsyntaxpane.util.JarServiceProvider.readLines("jsyntaxpane/theme-names")) {
			if (!name.isEmpty() && !name.startsWith("#")) {
				assertNotNull(ConfigFolderTest.class.getResource("/jsyntaxpane/themes/" + name + ".properties"), name);
			}
		}
	}
}
