package jsyntaxpane;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Something wrong with a user file found by {@link DefaultSyntaxKit#initKit(Path)}. Loading goes on
 * without the item, so the application can start; the application decides how to show the list.
 *
 * @param file     the file concerned (or the folder)
 * @param line     1-based line in the file, 0 when not applicable
 * @param message  what is wrong, and what was done about it
 * @param severity {@code ERROR}: the item was skipped; {@code WARNING}: it was used with a fix-up
 */
public record Problem(Path file, int line, String message, Severity severity) {

	public enum Severity { ERROR, WARNING }

	/** {@code file:line: message}, without the line when it is 0. */
	@Override
	public String toString() {
		return file + (line > 0 ? ":" + line : "") + ": " + message;
	}

	/** One line per problem, for a dialog or a log. */
	public static String format(List<Problem> problems) {
		return problems.stream().map(Problem::toString).collect(Collectors.joining("\n"));
	}

	/**
	 * Strict mode for tooling: throws one exception when the list is not empty. Its cause is the first
	 * problem's text and the others are suppressed exceptions.
	 */
	public static void throwIfAny(List<Problem> problems) {
		if (problems.isEmpty()) {
			return;
		}
		IllegalStateException ex = new IllegalStateException(
			problems.size() + " configuration problem(s):\n" + format(problems));
		problems.forEach(p -> ex.addSuppressed(new IllegalStateException(p.toString())));
		throw ex;
	}
}
