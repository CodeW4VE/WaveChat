package xyz.w4ve.wavemotes.client.reply;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Everything Discord writes that is not plain text, drawn like it means
 * something.
 *
 * <p>Three things live here, and they are together because they are one pass
 * over the same line:
 * <ul>
 *   <li><b>Tags</b>: the bridge marks what a message carries instead of text
 *       ({@code [sticker]}, {@code [poll]}, {@code [voice]}, {@code [file]},
 *       {@code [forwarded]}…). Painted grey and italic so they read as what
 *       they are, a label, and not as something the person typed.</li>
 *   <li><b>Markdown</b>: {@code **bold**}, {@code *italic*}, {@code ~~strike~~}
 *       and {@code `code`} arrived with their asterisks showing. The delimiters
 *       are removed and the style is applied.</li>
 *   <li><b>Spoilers</b>: {@code ||text||} used to cross the bridge in the open,
 *       which is the whole point of a spoiler ruined. Now it arrives scrambled
 *       and one click reveals it.</li>
 * </ul>
 *
 * <p>Unlike {@link ChatLinks}, this one <b>does change the text</b> (the
 * delimiters go away), so it has to run before {@code ChatMedia.expand}, which
 * locates the image tokens by position over the flat text.
 */
public final class ChatRich {
	private ChatRich() {}

	/** Marker left in the Style of a hidden run. */
	private static final String SPOILER = "wc:spoil:";
	private static final AtomicInteger NEXT_SPOILER = new AtomicInteger();
	/** Spoilers already opened, by key. Only for this session, like the chat. */
	private static final Set<String> REVEALED = ConcurrentHashMap.newKeySet();

	/** Labels the bridge sends. Anything else in brackets is left alone. */
	private static final Pattern TAG = Pattern.compile(
			"\\[(sticker|poll|voice|file|video|spoiler|forwarded|pinned|joined|left|boost"
			+ "|thread|channel|server)\\]");

	/**
	 * The first markdown delimiter of a run. Alternatives are ordered longest
	 * first, so {@code **bold**} is not read as two italics.
	 *
	 * <p>The single {@code *} and {@code _} demand a word boundary on purpose:
	 * without it, a file called {@code my_new_mod.jar} would come out half in
	 * italics, which is exactly what Discord avoids too.
	 */
	private static final Pattern MARKDOWN = Pattern.compile(
			"\\|\\|(.+?)\\|\\|"
			+ "|\\*\\*\\*(.+?)\\*\\*\\*"
			+ "|\\*\\*(.+?)\\*\\*"
			+ "|__(.+?)__"
			+ "|~~(.+?)~~"
			+ "|`([^`\\n]+)`"
			+ "|(?<![\\w*])\\*([^*\\s](?:.*?[^*\\s])?)\\*(?![\\w*])"
			+ "|(?<![\\w_])_([^_\\s](?:.*?[^_\\s])?)_(?![\\w_])",
			Pattern.DOTALL);

	private static final int MAX_DEPTH = 4;

	/**
	 * Paints one chat message. Returns the same instance when there is nothing
	 * to do, which is the common case and costs one scan.
	 */
	public static Component decorate(Component in) {
		if (in == null) {
			return in;
		}
		String flat = in.getString();
		if (!worthIt(flat)) {
			return in;
		}
		MutableComponent out = Component.empty();
		boolean[] touched = {false};
		in.visit((style, text) -> {
			// A run that already carries a mark is somebody else's: an image token,
			// a link, a quote. Those are not touched.
			if (style.getInsertion() != null || style.getClickEvent() != null) {
				out.append(Component.literal(text).withStyle(style));
			} else {
				touched[0] |= append(out, text, style, 0);
			}
			return java.util.Optional.empty();
		}, Style.EMPTY);
		return touched[0] ? out : in;
	}

	/** Cheap check before rebuilding anything. */
	private static boolean worthIt(String flat) {
		// No '>' and no '#' here any more: nothing looks at them, and every single
		// chat line carries a '>' from the name, so keeping them meant rebuilding
		// every message that came through for nothing.
		return flat.indexOf('[') >= 0 || flat.indexOf('*') >= 0 || flat.indexOf('_') >= 0
				|| flat.indexOf('|') >= 0 || flat.indexOf('~') >= 0 || flat.indexOf('`') >= 0;
	}

	/** Appends one run, splitting it by whatever markup it carries. */
	private static boolean append(MutableComponent out, String text, Style style, int depth) {
		if (depth >= MAX_DEPTH) {
			out.append(Component.literal(text).withStyle(style));
			return false;
		}
		boolean touched = false;
		Matcher matcher = MARKDOWN.matcher(text);
		int last = 0;
		while (matcher.find()) {
			touched = true;
			appendPlain(out, text.substring(last, matcher.start()), style);
			int group = firstGroup(matcher);
			String inner = matcher.group(group);
			Style inside = styleFor(group, style);
			if (group == 1) {
				// The key is what lets one click open THIS spoiler and no other.
				inside = inside.withInsertion(SPOILER + NEXT_SPOILER.incrementAndGet());
				out.append(Component.literal(inner).withStyle(inside));
			} else {
				append(out, inner, inside, depth + 1);
			}
			last = matcher.end();
		}
		if (last == 0) {
			return appendPlain(out, text, style) || touched;
		}
		appendPlain(out, text.substring(last), style);
		return true;
	}

	/**
	 * Text with no markdown left: only the bridge labels.
	 *
	 * <p>Discord quotes ({@code > like this}) and headings used to be painted here
	 * and <b>they are not any more, on purpose</b>. A chat line is
	 * {@code <name> message}, and the name carries its own colour, so the run right
	 * after it starts with "> " exactly like a quote does. Painting it ate the
	 * bracket that closes every name in chat: {@code <lucasdr88> hi} was drawn as
	 * {@code <lucasdr88hi}. There is no way to tell them apart looking at one run,
	 * and quotes are worth far less than the chat being readable: in eleven days of
	 * the real channel there was not a single one.
	 */
	private static boolean appendPlain(MutableComponent out, String text, Style style) {
		if (text.isEmpty()) {
			return false;
		}
		return appendTags(out, text, style);
	}

	/** Splits out the bridge labels so they can be painted apart. */
	private static boolean appendTags(MutableComponent out, String text, Style style) {
		Matcher matcher = TAG.matcher(text);
		int last = 0;
		boolean touched = false;
		while (matcher.find()) {
			touched = true;
			if (matcher.start() > last) {
				out.append(Component.literal(text.substring(last, matcher.start())).withStyle(style));
			}
			out.append(Component.literal(matcher.group())
					.withStyle(style.applyFormat(ChatFormatting.DARK_GRAY).withItalic(true)));
			last = matcher.end();
		}
		if (last < text.length()) {
			out.append(Component.literal(text.substring(last)).withStyle(style));
		}
		return touched;
	}

	/** Index of the alternative that matched. */
	private static int firstGroup(Matcher matcher) {
		for (int i = 1; i <= matcher.groupCount(); i++) {
			if (matcher.group(i) != null) {
				return i;
			}
		}
		return 1;
	}

	private static Style styleFor(int group, Style style) {
		switch (group) {
			case 1: return style.applyFormat(ChatFormatting.DARK_GRAY);   // spoiler
			case 2: return style.withBold(true).withItalic(true);         // ***both***
			case 3: return style.withBold(true);                          // **bold**
			case 4: return style.withUnderlined(true);                    // __underline__
			case 5: return style.withStrikethrough(true);                 // ~~strike~~
			case 6: return style.applyFormat(ChatFormatting.GRAY);        // `code`
			default: return style.withItalic(true);                       // *italic* / _italic_
		}
	}

	/**
	 * Scrambles the spoilers that have not been opened, at draw time.
	 *
	 * <p>It is done here and not while decorating because chat keeps the message
	 * it was given: re-laying it out (a resize, a scroll) never runs the
	 * decorator again, so a spoiler decided there could never be opened.
	 */
	public static FormattedCharSequence mask(FormattedCharSequence line) {
		if (line == null) {
			return line;
		}
		boolean[] any = {false};
		line.accept((index, style, codePoint) -> {
			if (hidden(style)) {
				any[0] = true;
				return false;
			}
			return true;
		});
		if (!any[0]) {
			return line;
		}
		return sink -> line.accept((index, style, codePoint) ->
				sink.accept(index, hidden(style) ? style.withObfuscated(true) : style, codePoint));
	}

	/** Opens the spoilers of a line. True if there was one to open. */
	public static boolean reveal(FormattedCharSequence line) {
		if (line == null) {
			return false;
		}
		boolean[] found = {false};
		line.accept((index, style, codePoint) -> {
			String key = keyOf(style);
			if (key != null && REVEALED.add(key)) {
				found[0] = true;
			}
			return true;
		});
		return found[0];
	}

	/** True if the line still carries something hidden (for the click hook). */
	public static boolean hasHidden(FormattedCharSequence line) {
		if (line == null) {
			return false;
		}
		boolean[] any = {false};
		line.accept((index, style, codePoint) -> {
			if (hidden(style)) {
				any[0] = true;
				return false;
			}
			return true;
		});
		return any[0];
	}

	private static boolean hidden(Style style) {
		String key = keyOf(style);
		return key != null && !REVEALED.contains(key);
	}

	private static String keyOf(Style style) {
		String insertion = style.getInsertion();
		return insertion != null && insertion.startsWith(SPOILER) ? insertion : null;
	}

	/** Only for the harness: the session forgets nothing on its own. */
	public static void forgetRevealed() {
		REVEALED.clear();
	}
}
