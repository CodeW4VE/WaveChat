package xyz.w4ve.wavemotes.client;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

import xyz.w4ve.wavemotes.WaveMotes;

/**
 * What to say when something breaks that was not supposed to.
 *
 * <p>There are two kinds of thing that can go wrong, and telling them apart is
 * the whole job here. <b>Expected</b> ones have an answer a person can act on:
 * nobody has added that song, YouTube will not talk to this computer, there are
 * no results. Those get said plainly and that is the end of it.
 *
 * <p><b>Unexpected</b> ones are bugs, and the person reading them cannot do
 * anything except tell somebody. So the message says exactly that, and carries a
 * <b>code</b>: four characters that name the spot in the code and the kind of
 * failure. "WC·JOIN-3F1A" is worth a hundred words of "it did not work",
 * because it comes back as the one thing that identifies where to look.
 *
 * <p>The same code goes into the log next to the full stack trace, so a log and
 * a message from Discord can be lined up without asking anybody to reproduce
 * anything.
 *
 * <p>Clicking the message copies the code, because a player who has to retype
 * "WC·JOIN-3F1A" from a screenshot will retype it wrong.
 */
public final class WaveOops {
	private WaveOops() {}

	/**
	 * Whether this is something a person can do anything about.
	 *
	 * <p>The line between the two kinds. Everything here has an answer that
	 * makes sense to whoever is reading it, so it gets said in plain words and
	 * nobody is asked to report anything. Anything else is a bug, and pretending
	 * otherwise buries it.
	 */
	public static boolean expected(Throwable why) {
		if (why == null) {
			return false;
		}
		if (why instanceof xyz.w4ve.wavemotes.client.music.MusicService.NotOnServer) {
			return true;
		}
		String message = why.getMessage();
		if (message == null) {
			return false;
		}
		String lower = message.toLowerCase(java.util.Locale.ROOT);
		return lower.contains("youtube is not answering")
				|| lower.contains("not available")
				|| lower.contains("could not find")
				|| lower.contains("nobody has added")
				|| lower.contains("no encontre")
				|| lower.contains("yt-dlp is not installed")
				|| lower.contains("audio tool is missing")
				|| lower.contains("no estas en esa jam")
				|| lower.contains("ya no existe")
				|| lower.contains("you are not in that jam")
				|| lower.contains("no longer exists");
	}

	/**
	 * The right thing to say about a failure, whichever kind it turns out to be.
	 *
	 * @param where a short tag for the spot: "JOIN", "PLAY", "CHAT"
	 */
	public static Component about(String where, Throwable why) {
		if (expected(why)) {
			return Component.translatable("wavechat.music.failed", reason(why));
		}
		return of(where, why);
	}

	/** The last thing that broke, for {@code /wc oops}. */
	private static volatile String lastCode = "";
	private static volatile String lastDetail = "";

	/**
	 * Turns a failure into something worth showing a player.
	 *
	 * @param where a short tag for the spot: "JOIN", "PLAY", "CHAT"
	 * @param why   what actually went wrong
	 */
	/**
	 * The code alone, without building anything to show.
	 *
	 * <p>Its own method because it is the part worth being sure about: two people
	 * hitting the same bug have to report the same code, and that can be checked
	 * without a game running.
	 */
	public static String code(String where, Throwable why) {
		String tag = tag(where);
		return tag + "-" + fingerprint(tag, why);
	}

	public static Component of(String where, Throwable why) {
		String reason = reason(why);
		String code = code(where, why);
		lastCode = code;
		lastDetail = reason;
		// Logged with the same code, so somebody's log file and somebody's
		// screenshot can be lined up without a word of guesswork.
		WaveMotes.LOGGER.warn("[WaveChat] [{}] unexpected: {}", code, reason, why);
		return Component.translatable("wavechat.oops", code)
				.withStyle(style -> style
						.withColor(ChatFormatting.RED)
						.withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD,
								code + "  (" + reason + ")"))
						.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
								Component.translatable("wavechat.oops.hover", reason))));
	}

	/**
	 * The same, for a screen that can only draw plain text.
	 *
	 * <p>Screens have no click events and no hover, so the code has to be on
	 * screen where it can be read off a screenshot.
	 */
	public static Component flat(String where, Throwable why) {
		Component full = of(where, why);
		return Component.literal(full.getString());
	}

	/** What {@code /wc oops} hands back: the last code, with its reason. */
	public static String last() {
		return lastCode.isEmpty() ? "" : lastCode + "  (" + lastDetail + ")";
	}

	/**
	 * Four characters that stand for this exact failure.
	 *
	 * <p>Built from the spot and the kind of exception rather than from its
	 * message: the message often carries a file name or an id, and a code that
	 * changes with the song would group nothing. Two people hitting the same bug
	 * report the same code, which is the point.
	 */
	private static String fingerprint(String tag, Throwable why) {
		String kind = why == null ? "none" : why.getClass().getName();
		int hash = (tag + "|" + kind).hashCode();
		return String.format("%04X", hash & 0xFFFF);
	}

	private static String tag(String where) {
		String clean = where == null ? "" : where.trim().toUpperCase(java.util.Locale.ROOT);
		return clean.isEmpty() ? "WC" : clean.replaceAll("[^A-Z0-9]", "");
	}

	private static String reason(Throwable why) {
		if (why == null) {
			return "no reason given";
		}
		String message = why.getMessage();
		String text = message == null || message.isBlank()
				? why.getClass().getSimpleName() : message;
		// Long enough to mean something, short enough to fit on one chat line.
		return text.length() > 120 ? text.substring(0, 117) + "..." : text;
	}
}
