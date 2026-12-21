package jsyntaxpane;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import jsyntaxpane.util.Configuration;
import jsyntaxpane.util.JarServiceProvider;

/**
 * Colour themes: properties files of {@code Style.*} / {@code DarkStyle.*} keys, bundled in
 * {@code jsyntaxpane/themes/} or in the {@code themes} folder of a configuration folder (which wins).
 * A theme is applied on top of the default configuration; applying another one first restores
 * what the previous one replaced.
 */
final class Themes {

	private static final Pattern COLOUR_KEY = Pattern.compile("(?:Dark)?Style\\.(\\w+)(?:\\.-?\\d+)?");
	private static final Map<String, Path> USER = new TreeMap<>();
	/** What the applied theme replaced: key to the previous own value (null = it had none). */
	private static final Map<String, String> SAVED = new HashMap<>();
	private static String current;

	private Themes() {
	}

	static synchronized List<String> names() {
		TreeSet<String> names = new TreeSet<>(USER.keySet());
		for (String line : JarServiceProvider.readLines("jsyntaxpane/theme-names")) {
			if (!line.isEmpty() && line.charAt(0) != '#') {
				names.add(line);
			}
		}
		return new ArrayList<>(names);
	}

	static synchronized String current() {
		return current;
	}

	/** Forgets the themes of an earlier configuration folder, then registers the files in {@code folder}. */
	static synchronized void loadFolder(Path folder, List<Problem> problems) {
		USER.clear();
		if (!Files.isDirectory(folder)) {
			return;
		}
		try (var stream = Files.list(folder)) {
			for (Path file : stream.filter(f -> f.getFileName().toString().endsWith(".properties")
					&& Files.isRegularFile(f)).sorted().toList()) {
				String name = file.getFileName().toString();
				name = name.substring(0, name.length() - ".properties".length());
				if (read(file, problems) != null) {
					USER.put(name, file);
				}
			}
		} catch (IOException ex) {
			problems.add(new Problem(folder, 0, "cannot list, ignored: " + ex.getMessage(), Problem.Severity.ERROR));
		}
	}

	/** Reads a theme file, dropping (with a WARNING each) the keys that are not valid colour keys. Null if unreadable. */
	private static Properties read(Path file, List<Problem> problems) {
		Properties p = new Properties();
		try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			p.load(in);
		} catch (IOException | IllegalArgumentException ex) {
			problems.add(new Problem(file, 0, "cannot read theme, ignored: " + ex.getMessage(), Problem.Severity.ERROR));
			return null;
		}
		return validate(p, file, problems);
	}

	private static Properties validate(Properties p, Path file, List<Problem> problems) {
		Properties ok = new Properties();
		for (String key : new TreeSet<>(p.stringPropertyNames())) {
			Matcher m = COLOUR_KEY.matcher(key);
			String why = null;
			if (!m.matches()) {
				why = "not a Style.* or DarkStyle.* key";
			} else {
				try {
					TokenType.valueOf(m.group(1));
					new SyntaxStyle(p.getProperty(key));
				} catch (RuntimeException ex) {
					why = "bad token type or value '" + p.getProperty(key) + "'";
				}
			}
			if (why == null) {
				ok.setProperty(key, p.getProperty(key));
			} else {
				problems.add(new Problem(file, 0, key + ": " + why + ", ignored", Problem.Severity.WARNING));
			}
		}
		return ok;
	}

	private static Properties load(String name) {
		Path user = USER.get(name);
		if (user != null) {
			return read(user, new ArrayList<>());
		}
		try (InputStream in = Themes.class.getResourceAsStream("/jsyntaxpane/themes/" + name + ".properties")) {
			if (in == null) {
				return null;
			}
			Properties p = new Properties();
			p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
			return p;
		} catch (IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

	/** Applies the named theme, or none for null, and tells the open editors to repaint. */
	static synchronized void apply(String name, Configuration target) {
		Properties theme = null;
		if (name != null) {
			theme = load(name);
			if (theme == null) {
				throw new IllegalArgumentException("Unknown theme '" + name + "'; available: " + names());
			}
		}
		SAVED.forEach((key, old) -> {
			if (old == null) {
				target.remove(key);
			} else {
				target.put(key, old);
			}
		});
		SAVED.clear();
		if (theme != null) {
			for (String key : theme.stringPropertyNames()) {
				SAVED.put(key, target.get(key));
				target.put(key, theme.getProperty(key));
			}
		}
		current = name;
		SyntaxStyles.changed();
	}

	/**
	 * True if the theme only colours dark editors (it has {@code DarkStyle.*} and no {@code Style.*} keys), false if
	 * it only colours light ones, null if both or unknown.
	 */
	static synchronized Boolean isDark(String name) {
		Properties theme = name == null ? null : load(name);
		if (theme == null) {
			return null;
		}
		boolean dark = theme.stringPropertyNames().stream().anyMatch(k -> k.startsWith("DarkStyle."));
		boolean light = theme.stringPropertyNames().stream().anyMatch(k -> k.startsWith("Style."));
		return dark == light ? null : dark;
	}
}
