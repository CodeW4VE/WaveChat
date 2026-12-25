package xyz.w4ve.wavemotes.client.reply;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;

/** Readable format the bridge uses to announce an edit inside the game. */
public final class ChatEdit {
	private ChatEdit() {}

	/** What the bridge writes before the new text. The old bridge says it in Spanish. */
	public static final String MARK = "✎ edited: ";
	public static final String OLD_MARK = "✎ editó: ";
	private static final String ID_PREFIX = "[wce:";

	public record Notice(String author, String replacement, String fingerprint) {}

	public static Notice noticeOf(String line) {
		if (line == null) {
			return null;
		}
		String used = MARK;
		int mark = line.indexOf(MARK);
		if (mark < 0) {
			used = OLD_MARK;
			mark = line.indexOf(OLD_MARK);
		}
		if (mark < 0) {
			return null;
		}
		String before = line.substring(0, mark);
		String author = ChatReply.authorOf(before);
		String fingerprint = null;
		int idStart = before.lastIndexOf(ID_PREFIX);
		if (idStart >= 0) {
			int idEnd = before.indexOf(']', idStart + ID_PREFIX.length());
			if (idEnd > idStart) {
				String candidate = before.substring(idStart + ID_PREFIX.length(), idEnd);
				if (candidate.matches("[0-9a-f]{12}")) {
					fingerprint = candidate;
				}
			}
		}
		String replacement = line.substring(mark + used.length()).trim();
		return author == null || replacement.isEmpty()
				? null : new Notice(author, replacement, fingerprint);
	}

	/** Short, stable identifier of the original text the bridge sends. */
	public static String fingerprint(String original) {
		try {
			String normalized = original == null ? ""
					: original.trim().replaceAll("\\s+", " ");
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(normalized.getBytes(StandardCharsets.UTF_8));
			StringBuilder hex = new StringBuilder(12);
			for (int i = 0; i < 6; i++) {
				hex.append(String.format("%02x", digest[i] & 0xff));
			}
			return hex.toString();
		} catch (Exception ignored) {
			return "";
		}
	}

	public static Component displayed(Notice notice) {
		return Component.literal("<" + notice.author() + "> " + notice.replacement())
				.append(Component.translatable("wavechat.chat.edited").withStyle(ChatFormatting.GRAY));
	}

	/**
	 * Rebuilds the body keeping the real prefix the server sent. That is where the
	 * rank colour, the icon and the player colour live; faking a literal
	 * {@code <Nick>} made an edit lose all of those styles.
	 */
	public static Component displayed(Notice notice, Component previous) {
		MutableComponent out = withBody(previous, notice.replacement());
		if (out == null) {
			return displayed(notice);
		}
		out.append(Component.translatable("wavechat.chat.edited").withStyle(ChatFormatting.GRAY));
		return out;
	}

	/**
	 * The line's own prefix, exactly as the server styled it (time, rank, the
	 * team colour of {@code <Nick>}, a head), followed by {@code body} in the
	 * style the old body had. Null if the line has no {@code <Nick>} to keep.
	 *
	 * <p>Every place that rewrites a line's text goes through here. Building
	 * {@code "<" + author + "> " + body} as a literal is what made a reply or an
	 * edit come out with a white name.
	 */
	public static MutableComponent withBody(Component previous, String body) {
		if (previous == null) {
			return null;
		}
		String flat = previous.getString();
		int close = flat.indexOf('>');
		if (close < 0) {
			return null;
		}
		int prefixEnd = close + 1;
		while (prefixEnd < flat.length() && Character.isWhitespace(flat.charAt(prefixEnd))) {
			prefixEnd++;
		}
		// If it was a reply already decorated across two lines, the quote is part
		// of the prefix too and must survive the edit of the body.
		if (flat.startsWith(ChatReply.ARROW, prefixEnd)) {
			int newline = flat.indexOf('\n', prefixEnd);
			if (newline >= 0) {
				prefixEnd = newline + 1;
			}
		}

		MutableComponent out = Component.empty();
		Style[] bodyStyle = {Style.EMPTY};
		boolean[] foundBodyStyle = {false};
		int[] offset = {0};
		int finalPrefixEnd = prefixEnd;
		previous.visit((style, text) -> {
			int start = offset[0];
			int end = start + text.length();
			int take = Math.min(end, finalPrefixEnd) - start;
			if (take > 0) {
				out.append(Component.literal(text.substring(0, take)).withStyle(style));
			}
			if (!foundBodyStyle[0] && end > finalPrefixEnd) {
				bodyStyle[0] = style;
				foundBodyStyle[0] = true;
			}
			offset[0] = end;
			return Optional.empty();
		}, Style.EMPTY);
		if (out.getString().isEmpty()) {
			return null;
		}
		out.append(Component.literal(body).withStyle(bodyStyle[0]));
		return out;
	}
}
