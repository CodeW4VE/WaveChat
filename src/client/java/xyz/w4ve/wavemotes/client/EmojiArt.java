package xyz.w4ve.wavemotes.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import xyz.w4ve.wavemotes.WaveMotes;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;

/**
 * Which Discord emojis this mod actually ships a picture for.
 *
 * <p>The catalogue lists 1913 emojis and the jar carries art for 1410 of them.
 * The other 503 have no picture anywhere: Minecraft's own font does not cover
 * emoji (checked against its unifont data, which has none of them), so they were
 * drawn as the missing-glyph box and the Discord tab showed rows of little
 * squares.
 *
 * <p>The answer is read from <b>our own font definition inside the jar</b>, not
 * asked to the font at runtime. Asking looked cleverer and was wrong twice over:
 * it depends on when it is asked and on the packs each person has, and the boxes
 * turned out to be our own glyphs anyway, so the font answered "yes, I can draw
 * that" about a square. What ships in the jar is a fact, decided when it is
 * built, and can be tested without opening the game.
 */
public final class EmojiArt {
	private EmojiArt() {}

	// No leading slash: getResources() takes a path, not a resource name.
	// The emoji live in their own font since 5.0.0 (see EmojiFont): in
	// minecraft:default they took over every ▶, ⬆ or ❤ on signs and scoreboards.
	private static final String FONT = "assets/wavechat/font/emoji.json";
	private static final String PREFIX = "wavechat:emoji/";

	private static final Set<Integer> COVERED = new HashSet<>();
	private static volatile boolean loaded;

	/** True if every character of the text has a picture in the jar. */
	public static boolean covers(String text) {
		if (text == null || text.isEmpty()) {
			return false;
		}
		load();
		// Nothing loaded means something went wrong reading our own jar; offering
		// everything is better than an empty tab.
		if (COVERED.isEmpty()) {
			return true;
		}
		return text.codePoints().allMatch(COVERED::contains);
	}

	/**
	 * Maps a regional-indicator pair (a flag: 🇨🇷 is C+R) to its cell in
	 * {@code flags.png}, for display only: what travels to Discord is still the
	 * pair. Minecraft's font has no regional indicators, so without this a flag
	 * reaction showed as two loose boxes. A pair the atlas has no flag for (two
	 * letters that are no country) comes back unchanged.
	 */
	public static String flagGlyph(String emoji) {
		if (emoji.codePointCount(0, emoji.length()) != 2) return emoji;
		int first = emoji.codePointAt(0) - 0x1F1E6;
		int second = emoji.codePointBefore(emoji.length()) - 0x1F1E6;
		if (first < 0 || first >= 26 || second < 0 || second >= 26) return emoji;
		String glyph = Character.toString(0xF1000 + first * 26 + second);
		return covers(glyph) ? glyph : emoji;
	}

	private static boolean regional(int cp) {
		return cp >= 0x1F1E6 && cp <= 0x1F1FF;
	}

	/** The same text with every flag pair swapped for its atlas glyph. */
	public static String flagsIn(String text) {
		if (text.codePoints().noneMatch(EmojiArt::regional)) {
			return text;
		}
		StringBuilder out = new StringBuilder(text.length());
		int i = 0;
		while (i < text.length()) {
			int cp = text.codePointAt(i);
			int next = i + Character.charCount(cp);
			if (regional(cp) && next < text.length() && regional(text.codePointAt(next))) {
				int end = next + Character.charCount(text.codePointAt(next));
				String pair = text.substring(i, end);
				String glyph = flagGlyph(pair);
				if (!glyph.equals(pair)) {
					out.append(glyph);
					i = end;
					continue;
				}
			}
			out.appendCodePoint(cp);
			i = next;
		}
		return out.toString();
	}

	/** Same thing for a chat line, keeping every run's style. */
	public static net.minecraft.network.chat.Component flagsIn(net.minecraft.network.chat.Component in) {
		if (in == null || in.getString().codePoints().noneMatch(EmojiArt::regional)) {
			return in;
		}
		net.minecraft.network.chat.MutableComponent out = net.minecraft.network.chat.Component.empty();
		in.visit((style, text) -> {
			out.append(net.minecraft.network.chat.Component.literal(flagsIn(text)).withStyle(style));
			return java.util.Optional.empty();
		}, net.minecraft.network.chat.Style.EMPTY);
		return out;
	}

	public static int size() {
		load();
		return COVERED.size();
	}

	private static synchronized void load() {
		if (loaded) {
			return;
		}
		loaded = true;
		try {
			// EVERY default.json on the classpath, not the first one. Minecraft ships
			// a file with exactly this name, and asking for one gets whichever comes
			// first: on the harness that was vanilla's, so this read zero codepoints
			// and quietly waved every emoji through. The name is not ours, so it
			// cannot be assumed to be ours.
			Enumeration<URL> found = EmojiArt.class.getClassLoader().getResources(FONT);
			int files = 0;
			while (found.hasMoreElements()) {
				files++;
				try (InputStream in = found.nextElement().openStream()) {
					readInto(in);
				}
			}
			WaveMotes.LOGGER.info("[WaveChat] emoji art for {} codepoints ({} font file(s))",
					COVERED.size(), files);
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not read the emoji art list: {}", e.toString());
		}
	}

	private static void readInto(InputStream in) {
		try {
			JsonObject root = JsonParser.parseReader(
					new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			JsonArray providers = root.getAsJsonArray("providers");
			if (providers == null) {
				return;
			}
			for (JsonElement element : providers) {
				JsonObject provider = element.getAsJsonObject();
				JsonElement file = provider.get("file");
				if (file == null || !file.getAsString().startsWith(PREFIX)) {
					continue;
				}
				JsonArray chars = provider.getAsJsonArray("chars");
				if (chars == null) {
					continue;
				}
				for (JsonElement row : chars) {
					row.getAsString().codePoints()
							.filter(cp -> cp != ' ')
							.forEach(COVERED::add);
				}
			}
		} catch (Exception ignored) {
			// Somebody else's default.json that we cannot parse is not our problem.
		}
	}
}
