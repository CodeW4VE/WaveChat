package xyz.w4ve.wavemotes.server;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import xyz.w4ve.wavemotes.WaveMotes;

/**
 * Turning {@code :shortcode:} into the emote on the way through the server.
 *
 * <p>Why this is worth having, when the client already does it: the client
 * only does it for <b>the person typing</b>. Everybody else sees whatever
 * arrives. Doing it here means a player with no mod at all can type
 * {@code :monke:} and have it come out as the picture, for everyone.
 *
 * <p>Off by default, and that is not caution for its own sake. What travels is
 * a glyph in the Private Use Area, and a glyph only becomes a picture if the
 * font that draws it reached that player, which normally means a resource
 * pack. Turn this on without one and everybody without the mod trades a
 * readable {@code :monke:} for an empty square.
 *
 * <p>Deliberately a separate, smaller reader from the client's
 * {@code EmoteCatalog}: this one knows the emotes the owner lists in
 * {@code config/wavechat/server-emotes.json} (the hub's {@code manifest.json}
 * can be copied there as it is) and nothing else. No config to read, no Discord set, no aliases. A server has no
 * business guessing what a player meant.
 */
public final class ServerEmotes {

	private ServerEmotes() {}

	private static final Pattern SHORTCODE = Pattern.compile(":([A-Za-z0-9_+-]{1,32}):");

	/** name -> glyph, and the same map lowercased for a forgiving second look. */
	private static final Map<String, String> BY_NAME = new LinkedHashMap<>();
	private static final Map<String, String> BY_LOWER = new LinkedHashMap<>();

	private static boolean loaded;

	public static synchronized void load(Path file) {
		if (loaded) {
			return;
		}
		loaded = true;
		if (!Files.isRegularFile(file)) {
			WaveMotes.LOGGER.warn("[WaveChat] :shortcodes: are on but there is no {}: copy your hub's "
					+ "emotes manifest.json there", file);
			return;
		}
		try {
			JsonElement emotes = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
					.getAsJsonObject().get("emotes");
			if (emotes.isJsonArray()) {
				// The hub's manifest: [{"name": "monke", "codepoint": "U+E012", ...}]
				for (JsonElement element : emotes.getAsJsonArray()) {
					JsonObject emote = element.getAsJsonObject();
					boolean gone = emote.has("retired") && emote.get("retired").getAsBoolean()
							|| emote.has("active") && !emote.get("active").getAsBoolean();
					if (!gone) {
						add(emote.get("name").getAsString(), Integer.parseInt(
								emote.get("codepoint").getAsString().replace("U+", ""), 16));
					}
				}
			} else {
				// By hand: {"monke": 57362}
				for (var emote : emotes.getAsJsonObject().entrySet()) {
					add(emote.getKey(), emote.getValue().getAsInt());
				}
			}
			WaveMotes.LOGGER.info("[WaveChat] server side: {} emotes", BY_NAME.size());
		} catch (Exception bad) {
			WaveMotes.LOGGER.warn("[WaveChat] could not read the emotes: {}",
					bad.toString());
		}
	}

	private static void add(String name, int codepoint) {
		String glyph = new String(Character.toChars(codepoint));
		BY_NAME.putIfAbsent(name, glyph);
		BY_LOWER.putIfAbsent(name.toLowerCase(Locale.ROOT), glyph);
	}

	/** How many emotes are known. Zero means nothing will be rewritten. */
	public static int size() {
		return BY_NAME.size();
	}

	/**
	 * Rewrite one message, up to {@code max} emotes.
	 *
	 * <p>The cap is not a detail. A message made of two hundred emotes is not
	 * a message, it is a way to make the chat unusable for everybody in it, and
	 * a limit that lives on the server is the only kind a client cannot ignore.
	 * Past the cap the rest are left as text, which is readable and honest.
	 */
	public static String expand(String text, int max) {
		if (text == null || max <= 0 || BY_NAME.isEmpty() || text.indexOf(':') < 0) {
			return text;
		}
		Matcher matcher = SHORTCODE.matcher(text);
		StringBuilder out = new StringBuilder(text.length());
		int last = 0;
		int used = 0;
		while (matcher.find()) {
			if (used >= max) {
				break;
			}
			String name = matcher.group(1);
			// An exact name wins. Only if nothing matches exactly is case
			// ignored, which is what lets `:liemeter:` find `LieMeter` without
			// letting a lowercase name quietly become a different emote.
			String glyph = BY_NAME.get(name);
			if (glyph == null) {
				glyph = BY_LOWER.get(name.toLowerCase(Locale.ROOT));
			}
			if (glyph == null) {
				continue;
			}
			out.append(text, last, matcher.start()).append(glyph);
			last = matcher.end();
			used++;
		}
		if (last == 0) {
			return text;
		}
		return out.append(text, last, text.length()).toString();
	}
}
