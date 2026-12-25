package xyz.w4ve.wavemotes.client.media;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The chat image token and its translation into "marker lines".
 *
 * <p>The bridge sends something like {@code [img:a1b2c3.gif:640x360]} inside the
 * message. Before chat splits the message into lines, we swap that token for as
 * many lines as the image is going to be tall, each one with a mark hidden in
 * its {@link Style} ({@code insertion}). The mark survives the wrap and the
 * re-wrap, so at render time we know each line is slice {@code k} of a given
 * image and we draw that piece instead of the text.
 *
 * <p>The point of splitting the image into one-line slices is that the fade,
 * the scroll, the background and the chat clipping keep working untouched.
 */
public final class ChatMedia {
	private ChatMedia() {}

	/**
	 * {@code [img:<id>:<ancho>x<alto>]}, or {@code [spoil:...]} for a picture sent
	 * as a spoiler in Discord: same thing, drawn covered until clicked. A mod older
	 * than 5.1 does not know {@code [spoil:} and shows it as text, never the picture.
	 */
	public static final Pattern TOKEN =
			Pattern.compile("\\[(?:img|spoil):([A-Za-z0-9][A-Za-z0-9_.-]{0,63}):(\\d{1,5})x(\\d{1,5})\\]");

	/**
	 * URL pasted right before a token. The bridge puts the token behind the URL
	 * that produced it, so hiding it leaves only the image for whoever has the mod,
	 * and the usual clickable link for whoever does not.
	 */
	private static final Pattern TRAILING_URL = Pattern.compile("(?:^|\\s)https?://\\S+\\s*$");

	/**
	 * A preview of a video: the bridge cuts the first seconds into a GIF and names
	 * it {@code <hash>-v<seconds>.gif}, with the length of the whole video (0 if
	 * ffmpeg could not tell). When ffmpeg fails it falls back to one still frame,
	 * {@code <hash>-v0.png}, which is still a video to open. Plain media names are
	 * a bare hash, so "-v" never shows up in them by accident. The name is the only channel that older mods ignore
	 * without breaking: to them it is just another GIF.
	 *
	 * <p>Asked for by PyraLeft (13-dec-2026): a screen recording came through as a
	 * bare link, and even a short clip looked like any GIF, with no way to watch
	 * the rest.
	 */
	private static final Pattern VIDEO_ID = Pattern.compile("-v(\\d{1,5})\\.[a-z]{3,4}$");

	/**
	 * Preview id to the video it came from: the URL the bridge pastes right before
	 * the token, the same one that gets hidden. Kept apart because the marker
	 * lines only carry the id. Bounded: a long session sees many.
	 */
	private static final Map<String, String> VIDEO_SOURCES = Collections.synchronizedMap(
			new LinkedHashMap<>(64, 0.75F, true) {
				@Override
				protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
					return size() > 256;
				}
			});

	/** Length of the video a preview came from, in seconds, or -1 if it is not one. */
	public static int videoSeconds(String id) {
		Matcher m = id == null ? null : VIDEO_ID.matcher(id);
		return m != null && m.find() ? parseInt(m.group(1)) : -1;
	}

	/** The full video behind a preview, or null if it is not one or the link never came. */
	@Nullable
	public static String videoSource(String id) {
		return videoSeconds(id) < 0 ? null : VIDEO_SOURCES.get(id);
	}

	/** 25 -> "0:25", 3725 -> "62:05". */
	public static String clock(int seconds) {
		return (seconds / 60) + ":" + String.format(java.util.Locale.ROOT, "%02d", seconds % 60);
	}

	/**
	 * {@code [emo:<file>]}: an emote from ANOTHER Discord server, one of those that
	 * are not in our manifest and until now showed up as {@code <:pepe:123>}.
	 * It does not take up lines of its own like an image: it is drawn inside the
	 * line, one letter tall.
	 */
	public static final Pattern EMOTE_TOKEN =
			Pattern.compile("\\[emo:([A-Za-z0-9][A-Za-z0-9_.-]{0,63})(?::(\\d{1,20}))?\\]");

	/** An emote somebody saved: the CDN ID and the extension, no free-form URLs. */
	public static final Pattern SAVED_EMOTE_TOKEN =
			Pattern.compile("\\[dmo:(\\d{1,20}\\.(?:png|gif))\\]");

	private static final Pattern ANY_EXTERNAL_EMOTE = Pattern.compile(
			"\\[emo:([A-Za-z0-9][A-Za-z0-9_.-]{0,63})(?::(\\d{1,20}))?\\]"
			+ "|\\[dmo:(\\d{1,20}\\.(?:png|gif))\\]");

	/**
	 * {@code :name:} pasted right before an emote token. The bridge sends the
	 * readable name and the token behind it, so the name is hidden for whoever has
	 * the mod and left in place for whoever does not.
	 */
	private static final Pattern TRAILING_SHORTCODE =
			Pattern.compile("(?:^|\\s):[A-Za-z0-9_]{1,64}:\\s*$");

	/** Mark that goes in the Style of the emote gap. */
	public static final String EMOTE_MARK = "wc:emo:";
	public static final String SAVED_EMOTE_MARK = "wc:dmo:";

	public record ExternalEmote(String name, String id, boolean animated) {}

	/**
	 * The emote gap: four spaces, 16 px with the vanilla font. Pack emotes measure
	 * 14 (see {@code EmoteSync.HEIGHT}) and there is no way to hit 14 with 4-px
	 * spaces, so it rounds up: better a hair of extra air than eating the next
	 * letter. They are real spaces, which means the chat wrap breaks them like any
	 * other word, with nothing to maintain.
	 */
	private static final String GAP = "    ";

	private static final String MARK = "wc:img:";
	/** Same as {@link #MARK}, same length, for a spoiler picture. */
	private static final String SPOILER_MARK = "wc:spo:";
	/** Text of the marker line: invisible, but not empty (the wrap could eat it). */
	private static final String MARKER_TEXT = "  ";

	/** One image slice: which image, at what size, and which piece it is. */
	public record Marker(String id, int width, int height, int line, int lines, boolean spoiler) {
		/** A plain picture, as every Marker was before spoilers. */
		public Marker(String id, int width, int height, int line, int lines) {
			this(id, width, height, line, lines, false);
		}
	}
	private record ImageToken(int removeStart, int tokenStart, int tokenEnd,
			String id, int width, int height, boolean spoiler) {}

	public static boolean hasToken(String s) {
		return ((s.indexOf("[img:") >= 0 || s.indexOf("[spoil:") >= 0) && TOKEN.matcher(s).find())
				|| (s.indexOf("[emo:") >= 0 && EMOTE_TOKEN.matcher(s).find())
				|| (s.indexOf("[dmo:") >= 0 && SAVED_EMOTE_TOKEN.matcher(s).find());
	}

	/**
	 * Returns the component with the tokens already turned into marker lines, or
	 * the same component if there were none.
	 *
	 * @param chatWidth  usable chat width, in chat units
	 * @param lineHeight height of a chat line
	 * @param scalePct   scale chosen by the player (50 to 200)
	 * @param maxLines   cap on the lines one image may take up
	 */
	public static Component expand(Component in, int chatWidth, int lineHeight, int scalePct, int maxLines) {
		in = xyz.w4ve.wavemotes.client.EmojiArt.flagsIn(in);
		String flat = in.getString();
		if (!hasToken(flat)) {
			return in;
		}
		// Two passes and not one: external emotes are text inside the line and images
		// are whole lines. Mixing them in the same walk means dodging the marker
		// lines all the way, which is exactly the mess we are avoiding.
		in = expandEmotes(in);
		flat = in.getString();
		if (flat.indexOf("[img:") < 0 && flat.indexOf("[spoil:") < 0) {
			return in;
		}
		List<ImageToken> images = imageTokens(flat);
		if (images.isEmpty()) {
			return in;
		}
		MutableComponent out = Component.empty();
		int[] global = {0};
		in.visit((style, text) -> {
			int segmentStart = global[0];
			int segmentEnd = segmentStart + text.length();
			int cursor = segmentStart;
			for (ImageToken image : images) {
				if (image.tokenEnd() <= segmentStart || image.removeStart() >= segmentEnd) {
					continue;
				}
				int visibleEnd = Math.max(cursor, Math.min(image.removeStart(), segmentEnd));
				if (visibleEnd > cursor) {
					out.append(Component.literal(text.substring(
							cursor - segmentStart, visibleEnd - segmentStart)).withStyle(style));
				}
				if (image.tokenStart() >= segmentStart && image.tokenStart() < segmentEnd) {
					// Inserted right where the token started, even if the clickable URL
					// was in a different Style run.
					// A spoiler does not go to the recent pictures: from there it
					// would be one click from showing, uncovered, somewhere else.
					if (!image.spoiler()) RecentMedia.seen(image.id(), image.width(), image.height());
					appendImage(out, style, image.id(), image.width(), image.height(),
							chatWidth, lineHeight, scalePct, maxLines, image.spoiler());
				}
				cursor = Math.max(cursor, Math.min(image.tokenEnd(), segmentEnd));
			}
			if (cursor < segmentEnd) {
				out.append(Component.literal(text.substring(cursor - segmentStart)).withStyle(style));
			}
			global[0] = segmentEnd;
			return Optional.empty();
		}, Style.EMPTY);
		return out;
	}

	/** Locates tokens and the immediately preceding URL over the whole text. */
	private static List<ImageToken> imageTokens(String flat) {
		List<ImageToken> images = new ArrayList<>();
		Matcher token = TOKEN.matcher(flat);
		int previousEnd = 0;
		while (token.find()) {
			int removeStart = token.start();
			boolean spoiler = flat.startsWith("[spoil:", token.start());
			Matcher url = TRAILING_URL.matcher(flat.substring(previousEnd, token.start()));
			if (!spoiler && url.find()) {
				removeStart = previousEnd + url.start();
				if (videoSeconds(token.group(1)) >= 0) {
					VIDEO_SOURCES.put(token.group(1),
							flat.substring(previousEnd + url.start(), previousEnd + url.end()).trim());
				}
			}
			images.add(new ImageToken(removeStart, token.start(), token.end(), token.group(1),
					parseInt(token.group(2)), parseInt(token.group(3)), spoiler));
			previousEnd = token.end();
		}
		return images;
	}

	/**
	 * Turns the {@code [emo:file]} into a gap one emote wide, with the file hidden
	 * in the {@code Style}.
	 *
	 * <p>The file goes in the style and not in the text because an external emote
	 * has no glyph of its own: there is no codepoint to recognise it by at draw
	 * time. The gap is made of normal spaces, so the chat wrap treats them like any
	 * other word and there is nothing special to maintain.
	 */
	public static Component expandEmotes(Component in) {
		String flat = in.getString();
		if ((flat.indexOf("[emo:") < 0 && flat.indexOf("[dmo:") < 0)
				|| !ANY_EXTERNAL_EMOTE.matcher(flat).find()) {
			return in;
		}
		String gap = GAP;

		MutableComponent out = Component.empty();
		boolean[] touched = {false};
		in.visit((style, text) -> {
			Matcher m = ANY_EXTERNAL_EMOTE.matcher(text);
			int last = 0;
			while (m.find()) {
				if (m.start() > last) {
					String rawBefore = text.substring(last, m.start());
					String name = trailingShortcodeName(rawBefore);
					String before = stripTrailingShortcode(rawBefore);
					if (!before.isEmpty()) {
						out.append(Component.literal(before).withStyle(style));
					}
					String mark;
					if (m.group(3) != null) {
						mark = SAVED_EMOTE_MARK + m.group(3) + ":" + safeEmoteName(name);
					} else {
						mark = EMOTE_MARK + m.group(1);
						if (m.group(2) != null) {
							mark += ":" + m.group(2) + ":" + safeEmoteName(name);
						}
					}
					out.append(Component.literal(gap).withStyle(style.withInsertion(mark)));
				} else {
					String mark = m.group(3) != null
							? SAVED_EMOTE_MARK + m.group(3) + ":emote"
							: EMOTE_MARK + m.group(1);
					out.append(Component.literal(gap).withStyle(style.withInsertion(mark)));
				}
				touched[0] = true;
				last = m.end();
			}
			if (last < text.length()) {
				out.append(Component.literal(text.substring(last)).withStyle(style));
			}
			return Optional.empty();
		}, Style.EMPTY);
		return touched[0] ? out : in;
	}

	/**
	 * Strips the trailing URL off a piece of text, if there is one. It only looks
	 * inside the same style run: if the URL ended up in another run it is left
	 * alone, which is ugly but never eats somebody else's text.
	 */
	static String stripTrailingUrl(String before) {
		Matcher u = TRAILING_URL.matcher(before);
		return u.find() ? before.substring(0, u.start()) : before;
	}

	/** Same as the previous one, but for the {@code :name:} of an external emote. */
	static String stripTrailingShortcode(String before) {
		Matcher m = TRAILING_SHORTCODE.matcher(before);
		return m.find() ? before.substring(0, m.start()) : before;
	}

	private static String trailingShortcodeName(String before) {
		Matcher matcher = TRAILING_SHORTCODE.matcher(before);
		if (!matcher.find()) {
			return "emote";
		}
		String token = before.substring(matcher.start(), matcher.end()).trim();
		return token.length() > 2 ? token.substring(1, token.length() - 1) : "emote";
	}

	private static String safeEmoteName(String name) {
		return name != null && name.matches("[A-Za-z0-9_]{1,64}") ? name : "emote";
	}

	/** Source/file the renderer needs: local media or Discord CDN. */
	public static String externalRenderKey(Style style) {
		String insertion = style.getInsertion();
		if (insertion == null) return null;
		if (insertion.startsWith(SAVED_EMOTE_MARK)) {
			String body = insertion.substring(SAVED_EMOTE_MARK.length());
			int cut = body.indexOf(':');
			String file = cut < 0 ? body : body.substring(0, cut);
			return file.matches("[0-9]{1,20}\\.(?:png|gif)") ? "discord/" + file : null;
		}
		if (insertion.startsWith(EMOTE_MARK)) {
			String body = insertion.substring(EMOTE_MARK.length());
			int cut = body.indexOf(':');
			String file = cut < 0 ? body : body.substring(0, cut);
			return file.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,63}") ? "media/" + file : null;
		}
		return null;
	}

	/** Saveable metadata of the exact emote under the cursor. */
	@Nullable
	public static ExternalEmote externalEmoteOf(Style style) {
		String insertion = style == null ? null : style.getInsertion();
		if (insertion == null) return null;
		if (insertion.startsWith(SAVED_EMOTE_MARK)) {
			String[] parts = insertion.substring(SAVED_EMOTE_MARK.length()).split(":", 2);
			if (parts[0].matches("[0-9]{1,20}\\.(?:png|gif)")) {
				String id = parts[0].substring(0, parts[0].lastIndexOf('.'));
				return new ExternalEmote(parts.length > 1 ? parts[1] : "emote", id,
						parts[0].endsWith(".gif"));
			}
		}
		if (insertion.startsWith(EMOTE_MARK)) {
			String[] parts = insertion.substring(EMOTE_MARK.length()).split(":", 3);
			if (parts.length == 3 && parts[1].matches("[0-9]{1,20}")) {
				return new ExternalEmote(parts[2], parts[1], parts[0].endsWith(".gif"));
			}
		}
		return null;
	}

	private static void appendImage(MutableComponent out, Style style, String id, int srcW, int srcH,
			int chatWidth, int lineHeight, int scalePct, int maxLines, boolean spoiler) {
		if (srcW <= 0 || srcH <= 0) {
			out.append(Component.literal("[img]").withStyle(style));
			return;
		}
		int lh = Math.max(1, lineHeight);
		int maxH = Math.max(lh, maxLines * lh);

		// Base: fits the chat width without going over the height.
		double scale = Math.min(1.0, (double) chatWidth / srcW);
		if (srcH * scale > maxH) {
			scale = (double) maxH / srcH;
		}
		// Player preference, without going outside the caps.
		scale *= Math.max(50, Math.min(200, scalePct)) / 100.0;
		int dw = Math.max(1, (int) Math.round(srcW * scale));
		int dh = Math.max(1, (int) Math.round(srcH * scale));
		if (dw > chatWidth) {
			dh = Math.max(1, dh * chatWidth / dw);
			dw = chatWidth;
		}
		if (dh > maxH) {
			dw = Math.max(1, dw * maxH / dh);
			dh = maxH;
		}
		ChatImageControls.Size preferred = ChatImageControls.preferredSize(id, dw, dh);
		if (preferred.hidden()) {
			return;
		}
		dw = preferred.width();
		dh = preferred.height();
		if (dw > chatWidth) {
			dh = Math.max(1, dh * chatWidth / dw);
			dw = chatWidth;
		}
		if (dh > maxH) {
			dw = Math.max(1, dw * maxH / dh);
			dh = maxH;
		}

		int lines = Math.max(1, (dh + lh - 1) / lh);
		String mark = spoiler ? SPOILER_MARK : MARK;
		for (int k = 0; k < lines; k++) {
			out.append(Component.literal("\n"));
			out.append(Component.literal(MARKER_TEXT).withStyle(
					Style.EMPTY.withInsertion(mark + id + ":" + dw + ":" + dh + ":" + k + ":" + lines)));
		}
		// So that text coming after the image starts on a line of its own.
		out.append(Component.literal("\n"));
	}

	/** Reads the mark hidden in an already wrapped line, if it has one. */
	@Nullable
	public static Marker markerOf(FormattedCharSequence line) {
		String[] found = {null};
		line.accept((index, style, codePoint) -> {
			String ins = style.getInsertion();
			if (ins != null && (ins.startsWith(MARK) || ins.startsWith(SPOILER_MARK))) {
				found[0] = ins;
			}
			return false; // con el primer caracter alcanza
		});
		return found[0] == null ? null : parse(found[0]);
	}

	/** Marker line ready to be inserted into the chat visual list. */
	public static FormattedCharSequence markerLine(String id, int width, int height,
			int line, int lines) {
		return markerLine(id, width, height, line, lines, false);
	}

	/** The same, keeping a spoiler a spoiler when the picture is resized. */
	public static FormattedCharSequence markerLine(String id, int width, int height,
			int line, int lines, boolean spoiler) {
		return Component.literal(MARKER_TEXT).withStyle(Style.EMPTY.withInsertion(
				(spoiler ? SPOILER_MARK : MARK) + id + ":" + width + ":" + height + ":" + line + ":" + lines))
				.getVisualOrderText();
	}

	/**
	 * Spoiler pictures opened this session, by id. Like Discord: one click opens
	 * it and it stays open; a new session starts covered again.
	 */
	private static final java.util.Set<String> OPENED = java.util.concurrent.ConcurrentHashMap.newKeySet();

	/** True while this slice belongs to a spoiler nobody has opened yet. */
	public static boolean covered(@Nullable Marker marker) {
		return marker != null && marker.spoiler() && !OPENED.contains(marker.id());
	}

	/** Opens a covered spoiler picture. True if there was one to open (the click is spent). */
	public static boolean reveal(@Nullable Marker marker) {
		return covered(marker) && OPENED.add(marker.id());
	}

	@Nullable
	private static Marker parse(String ins) {
		// wc:img:<id>:<dw>:<dh>:<k>:<n>, or wc:spo:... for a spoiler
		boolean spoiler = ins.startsWith(SPOILER_MARK);
		String body = ins.substring((spoiler ? SPOILER_MARK : MARK).length());
		String[] p = body.split(":");
		if (p.length != 5) {
			return null;
		}
		int dw = parseInt(p[1]);
		int dh = parseInt(p[2]);
		int k = parseInt(p[3]);
		int n = parseInt(p[4]);
		if (dw <= 0 || dh <= 0 || k < 0 || n <= 0 || k >= n) {
			return null;
		}
		return new Marker(p[0], dw, dh, k, n, spoiler);
	}

	private static int parseInt(String s) {
		try {
			return Integer.parseInt(s);
		} catch (NumberFormatException e) {
			return -1;
		}
	}
}
