package xyz.w4ve.wavemotes.server;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Making sure a quoted reply is quoting something that was actually said.
 *
 * <p>A reply travels as ordinary text, {@code ↪ Someone: what they said | my
 * reply}, and that is a good decision: people without the mod can read it and
 * it survives a bridge to Discord. It has one consequence, though, and it has
 * been written down as a known hole since August: <b>anybody can type it by
 * hand</b>. Nothing stops a player from writing {@code ↪ Hugo: I'll pay for
 * everyone | thanks!} and having it look exactly like Hugo said that.
 *
 * <p>The client cannot fix this. It only ever sees the finished text, and a
 * client that refused to draw unverified quotes would just be a client
 * everyone turns off. The server is the only thing that knows what was really
 * said, which is why this lives here.
 *
 * <p>What it does when a quote does not match is deliberately mild: it takes
 * the arrow off, so the line stops <i>looking</i> like a quote and becomes
 * what it always was, somebody typing. Deleting the message would punish a
 * player whose quote merely scrolled out of memory.
 */
public final class ReplyGuard {

	private ReplyGuard() {}

	/** {@code ↪ Name: quoted text | the reply}, as the client composes it. */
	private static final Pattern REPLY =
			Pattern.compile("^↪ ([^:]{1,16}): (.*?) \\| (.*)$", Pattern.DOTALL);

	/**
	 * How many recent messages are remembered.
	 *
	 * <p>Enough that replying to something a minute old works on a busy server,
	 * small enough that it is a rounding error of memory. A quote older than
	 * this is not rejected as a lie; it simply cannot be confirmed, and see
	 * {@link #check} for what happens then.
	 */
	static final int REMEMBERED = 200;

	/** The quote is cut short by the client, so a prefix is the whole test. */
	private static final int MIN_QUOTE = 4;

	private static final Deque<String[]> RECENT = new ArrayDeque<>();

	/** Remember what somebody said. Called for every chat message. */
	public static synchronized void remember(String author, String text) {
		if (author == null || text == null) {
			return;
		}
		RECENT.addLast(new String[] {author.toLowerCase(Locale.ROOT), text});
		while (RECENT.size() > REMEMBERED) {
			RECENT.removeFirst();
		}
	}

	public static synchronized void forgetAll() {
		RECENT.clear();
	}

	/** What a message turned out to be. */
	public enum Verdict {
		/** Not a reply at all. Left alone. */
		NOT_A_REPLY,
		/** A reply to something that really was said. Left alone. */
		GENUINE,
		/** A reply to something nobody said. The arrow comes off. */
		INVENTED,
		/** Looks like a reply, and the original is no longer remembered. */
		UNKNOWN,
	}

	public static synchronized Verdict check(String message) {
		if (message == null || message.indexOf('↪') < 0) {
			return Verdict.NOT_A_REPLY;
		}
		Matcher found = REPLY.matcher(message);
		if (!found.find()) {
			return Verdict.NOT_A_REPLY;
		}
		String author = found.group(1).trim().toLowerCase(Locale.ROOT);
		String quoted = strip(found.group(2).trim());
		if (quoted.length() < MIN_QUOTE) {
			// Too little to tell apart from anything else. Saying UNKNOWN
			// rather than INVENTED keeps a short real message from being
			// called a lie.
			return Verdict.UNKNOWN;
		}
		boolean sameNameSpoke = false;
		for (String[] entry : RECENT) {
			if (!entry[0].equals(author)) {
				continue;
			}
			sameNameSpoke = true;
			// The client shortens what it quotes, so what is on the wire is a
			// prefix of the real message rather than all of it.
			if (strip(entry[1]).startsWith(quoted)) {
				return Verdict.GENUINE;
			}
		}
		// A name that has not said anything at all in memory is the case that
		// cannot be told apart from a quote that scrolled away.
		return sameNameSpoke ? Verdict.INVENTED : Verdict.UNKNOWN;
	}

	/**
	 * Take the arrow off an invented quote, leaving the words intact.
	 *
	 * <p>The words are kept because they are still somebody talking, and this
	 * is a chat and not a court. What is removed is the part that made it look
	 * like a quotation of another person.
	 */
	public static String defuse(String message) {
		Matcher found = REPLY.matcher(message);
		if (!found.find()) {
			return message;
		}
		return String.format("(claiming %s said \"%s\") %s",
				found.group(1).trim(), found.group(2).trim(), found.group(3));
	}

	/** Ignore the emote glyphs when comparing: they are not typed as text. */
	private static String strip(String text) {
		StringBuilder out = new StringBuilder(text.length());
		text.codePoints().forEach(c -> {
			if (c < 0xE000 || c > 0xF8FF) {
				out.appendCodePoint(c);
			}
		});
		return out.toString().trim();
	}
}
