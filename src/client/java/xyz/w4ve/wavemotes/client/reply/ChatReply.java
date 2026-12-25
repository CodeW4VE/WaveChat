package xyz.w4ve.wavemotes.client.reply;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replying to a chat message, Discord style.
 *
 * <p>Minecraft chat is single-line plain text, so the reply travels as text:
 * {@code ↪ Someone: what they said | my reply}. This is on purpose:
 * <b>anyone without the mod can read perfectly well who is being answered</b>,
 * and it looks just as good in Discord. The mod only draws it nicer, putting
 * the quote above in grey and the message underneath.
 *
 * <p>This text format remains the compatibility path. When metadata is available,
 * ChatSync sends the exact target ID to the existing webhook bridge.
 */
public final class ChatReply {
	private ChatReply() {}

	/** The reply arrow. A character nobody types by accident. */
	public static final String ARROW = "↪";
	/** Separates the quote from the message. */
	public static final String SEP = " | ";

	/** How much gets quoted: just enough to recognise the message. */
	public static final int QUOTE_LEN = 40;
	/** Minecraft names: up to 16, plus the Discord ones, which can be long. */
	private static final int NAME_LEN = 32;

	private static final Pattern REPLY = Pattern.compile(
			Pattern.quote(ARROW) + " ([^:]{1," + NAME_LEN + "}): (.*?) \\| (.*)",
			Pattern.DOTALL);
	/**
	 * Reply that came from Discord: the native quote goes between «», followed by
	 * the body.
	 */
	private static final Pattern DISCORD_REPLY = Pattern.compile(
			"^" + Pattern.quote(ARROW) + " ([^:]{1," + NAME_LEN + "}): «.*?»\\s+(.*)$",
			Pattern.DOTALL);
	private static final Pattern DISCORD_RENDER = Pattern.compile(
			Pattern.quote(ARROW) + " ([^:]{1," + NAME_LEN + "}): «(.*?)»\\s+(.*)", Pattern.DOTALL);

	public static boolean has(String flat) {
		return flat.contains(ARROW) && REPLY.matcher(flat).find();
	}

	/** True if the message is a reply aimed at the given player. */
	public static boolean repliesTo(String line, String username) {
		if (line == null || username == null || line.indexOf(ARROW) < 0) {
			return false;
		}
		Matcher transported = REPLY.matcher(line);
		if (transported.find() && transported.group(1).trim().equalsIgnoreCase(username)) {
			return true;
		}
		Matcher discord = DISCORD_REPLY.matcher(bodyOf(line));
		return discord.find() && discord.group(1).trim().equalsIgnoreCase(username);
	}

	/** What Minecraft chat accepts in one message. */
	public static final int MAX_MESSAGE = 256;

	/** Builds the prefix that travels in front of the message when replying. */
	public static String prefixFor(String author, String quoted) {
		return prefixFor(author, quoted, QUOTE_LEN);
	}

	/**
	 * The whole message ready to send. If the prefix plus what was typed does not
	 * fit into the 256 characters of chat, <b>the quote</b> is shortened and never
	 * what the player wrote: losing their sentence to a quote is worse than
	 * quoting too little.
	 */
	public static String compose(String author, String quoted, String body) {
		if (author == null || author.isBlank()) {
			return body;
		}
		for (int len = QUOTE_LEN; len >= 8; len -= 4) {
			String prefix = prefixFor(author, quoted, len);
			if (prefix.length() + body.length() <= MAX_MESSAGE) {
				return prefix + body;
			}
		}
		String composed = prefixFor(author, quoted, 8) + body;
		return composed.length() <= MAX_MESSAGE ? composed : composed.substring(0, MAX_MESSAGE);
	}

	/**
	 * How many characters the player has left with this reply set. Used to lower
	 * the limit of the input box: better that the letter does not go in than that
	 * it gets cut off on send.
	 */
	public static int budgetFor(String author, String quoted) {
		if (author == null || author.isBlank()) {
			return MAX_MESSAGE;
		}
		return Math.max(16, MAX_MESSAGE - prefixFor(author, quoted, QUOTE_LEN).length());
	}

	private static String prefixFor(String author, String quoted, int quoteLen) {
		String q = replyTargetBody(quoted);
		if (q.length() > quoteLen) {
			q = q.substring(0, Math.max(1, quoteLen - 1)).trim() + "…";
		}
		// A ':' or a '|' inside the quote would break the format when read back.
		q = q.replace('|', '/');
		String name = author.replace(':', ' ').trim();
		return ARROW + " " + name + ": " + q + SEP;
	}

	/**
	 * If the target is already a reply, only the new answer is quoted and the
	 * previous quote is not put back in. It understands both the transported
	 * format with {@code |} and the two-line decorated format the client chat keeps.
	 */
	public static String replyTargetBody(String quoted) {
		String q = quoted == null ? "" : quoted.trim();
		int newline = q.lastIndexOf('\n');
		if (q.startsWith(ARROW) && newline >= 0 && newline + 1 < q.length()) {
			return q.substring(newline + 1).trim();
		}
		Matcher discordReply = DISCORD_REPLY.matcher(q);
		if (discordReply.find()) {
			return discordReply.group(2).trim();
		}
		Matcher nested = REPLY.matcher(q);
		if (nested.find()) {
			return nested.group(3).trim();
		}
		return q;
	}

	/** Undoes the two-line decoration to compare against what was sent to the bot. */
	public static String wireBodyOf(String line) {
		int split = line.indexOf('\n');
		if (split >= 0 && line.startsWith(ARROW))
			return line.substring(0, split).trim() + SEP + bodyOf(line.substring(split + 1));
		String body = bodyOf(line);
		int newline = body.indexOf('\n');
		if (body.startsWith(ARROW) && newline >= 0) {
			return body.substring(0, newline).trim() + SEP + body.substring(newline + 1).trim();
		}
		return body;
	}

	/**
	 * Turns the quoted part into a grey line above the message. If the message is
	 * not a reply it returns the same component.
	 */
	public static Component decorate(Component in) {
		String flat = in.getString();
		Matcher match = DISCORD_RENDER.matcher(flat);
		if (!match.find() || match.group(3).startsWith("| ")) {
			match = REPLY.matcher(flat);
			if (!match.find()) return in;
		}
		String quote = match.group(2).replace('<', '‹').replace('>', '›');
		// The quote is above the message; the real server/player prefix stays
		// attached to the body, retaining its original style and click actions.
		return Component.empty().append(quote(match.group(1) + ": " + quote)).append("\n")
				.append(slice(in, 0, match.start()))
				.append(slice(in, match.start(3), match.end(3)));
	}
	/** Text presentation, independent of the default font's colored emoji art. */
	public static MutableComponent quote(String text) {
		return Component.empty().append(Component.literal(ARROW).withStyle(style -> style
			.withFont(net.minecraft.resources.ResourceLocation.withDefaultNamespace("uniform"))
			.withColor(ChatFormatting.GRAY)))
			.append(Component.literal(" " + text).withStyle(ChatFormatting.GRAY));
	}

	private static Component slice(Component in, int from, int to) {
		MutableComponent out = Component.empty();
		int[] at = {0};
		in.visit((style, text) -> {
			int start = Math.max(0, from - at[0]);
			int end = Math.min(text.length(), to - at[0]);
			if (end > start) out.append(Component.literal(text.substring(start, end)).withStyle(style));
			at[0] += text.length();
			return Optional.empty();
		}, Style.EMPTY);
		return out;
	}

	/**
	 * Pulls out the name of whoever wrote a chat line. It understands the usual
	 * {@code <Nick>} and the {@code [dc] <Name>} of the Discord bridge.
	 * Returns null if the line does not look like anyone's (server messages).
	 */
	public static String authorOf(String line) {
		int open = line.indexOf('<');
		int close = line.indexOf('>', open + 1);
		if (open < 0 || close < 0 || close - open > NAME_LEN) {
			return null;
		}
		String name = line.substring(open + 1, close).trim();
		return name.isEmpty() ? null : name;
	}

	/** The body of the line, without the {@code <Nick>} or the bridge prefix. */
	public static String bodyOf(String line) {
		int close = line.indexOf('>');
		String body = close >= 0 ? line.substring(close + 1) : line;
		return body.trim();
	}
}
