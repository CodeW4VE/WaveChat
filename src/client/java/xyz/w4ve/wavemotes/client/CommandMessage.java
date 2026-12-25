package xyz.w4ve.wavemotes.client;

import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Finds the free text inside a chat command, so {@code /msg Pyra :sob:} gets its
 * emote and {@code /tp :sob:} does not.
 *
 * <p>Every other command is left alone on purpose: a glyph in a coordinate or a
 * player name would only break the command. These are the vanilla commands
 * whose last argument is a greedy message (plus WaveChat's {@code /r}), with how
 * many arguments come before it. Brigadier separates arguments with exactly one space, so that is the only
 * separator recognised here: anything else is a command still being typed, and
 * we wait.
 *
 * <p>No game dependency, so the checks in {@code tools/} can run it as is.
 */
public final class CommandMessage {
	private CommandMessage() {}

	private static final Map<String, Integer> ARGUMENTS_BEFORE_TEXT = Map.of(
			"msg", 1, "tell", 1, "w", 1, "r", 0,
			"teammsg", 0, "tm", 0,
			"me", 0, "say", 0);

	/**
	 * Where the free text starts in a line of the chat box ({@code /msg Pyra hi}).
	 * The index may be the length of the line (the text is still empty); -1 means
	 * there is no free text here, or not yet.
	 */
	public static int inChatLine(String line) {
		if (line == null) {
			return -1;
		}
		int lead = 0;
		while (lead < line.length() && Character.isWhitespace(line.charAt(lead))) {
			lead++;
		}
		return line.startsWith("/", lead) ? find(line, lead + 1) : -1;
	}

	/** The same, for what {@code sendCommand} receives: the line without its slash. */
	public static int inCommand(String command) {
		return command == null ? -1 : find(command, 0);
	}

	private static final Pattern CLOSED_SHORTCODE =
			Pattern.compile("(?s).*?(?:^|\\s):[A-Za-z0-9_+\\-]{1,64}:$");

	/**
	 * Whether the text ends in a finished {@code :name:}. That is no longer a
	 * query, so the popup closes instead of listing every emote again.
	 */
	public static boolean endsWithShortcode(String text) {
		return text != null && CLOSED_SHORTCODE.matcher(text).matches();
	}

	/** Applies {@code change} to the text from {@code start} on, and to nothing else. */
	public static String mapText(String line, int start, UnaryOperator<String> change) {
		if (line == null || start < 0 || start >= line.length()) {
			return line;
		}
		String text = line.substring(start);
		String changed = change.apply(text);
		return changed == null || changed.equals(text) ? line : line.substring(0, start) + changed;
	}

	private static int find(String s, int from) {
		int pos = wordEnd(s, from);
		Integer before = ARGUMENTS_BEFORE_TEXT.get(s.substring(from, pos));
		if (before == null) {
			return -1;
		}
		for (int i = 0; i < before; i++) {
			if (pos >= s.length() || s.charAt(pos) != ' ') {
				return -1;
			}
			pos = argumentEnd(s, pos + 1);
			if (pos < 0) {
				return -1;
			}
		}
		return pos < s.length() && s.charAt(pos) == ' ' ? pos + 1 : -1;
	}

	/**
	 * End of a player argument: a name, a UUID or a selector. A selector may carry
	 * spaces and quotes inside its brackets ({@code @a[name="x y", limit=1]}), so
	 * it ends at the bracket that closes it, not at the first space.
	 */
	private static int argumentEnd(String s, int from) {
		if (from >= s.length() || s.charAt(from) == ' ') {
			return -1;
		}
		if (s.charAt(from) != '@') {
			return wordEnd(s, from);
		}
		int pos = from + 1;
		while (pos < s.length() && Character.isLetter(s.charAt(pos))) {
			pos++;
		}
		if (pos >= s.length() || s.charAt(pos) != '[') {
			return pos;
		}
		int depth = 0;
		char quote = 0;
		for (; pos < s.length(); pos++) {
			char c = s.charAt(pos);
			if (quote != 0) {
				if (c == '\\') {
					pos++;
				} else if (c == quote) {
					quote = 0;
				}
			} else if (c == '"' || c == '\'') {
				quote = c;
			} else if (c == '[' || c == '{') {
				depth++;
			} else if ((c == ']' || c == '}') && --depth == 0) {
				return pos + 1;
			}
		}
		return -1; // the selector is still open
	}

	private static int wordEnd(String s, int from) {
		int pos = from;
		while (pos < s.length() && s.charAt(pos) != ' ') {
			pos++;
		}
		return pos;
	}
}
