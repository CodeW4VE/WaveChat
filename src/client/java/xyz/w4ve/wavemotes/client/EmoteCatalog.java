package xyz.w4ve.wavemotes.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import xyz.w4ve.wavemotes.WaveMotes;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Catalog of emotes/emojis for chat autocomplete. Two sources:
 * <ul>
 *   <li><b>Community emotes</b>: name -&gt; PUA glyph, from the hub of the server
 *       being played on (see {@link EmoteSync}). The jar carries none: whose
 *       emotes they are is each community's business. {@code emotes.json} is
 *       only read if present, which is how the checks in tools/ bring theirs.</li>
 *   <li><b>Discord emojis</b> ({@code discord_emojis.json}): shortcode -&gt;
 *       Unicode character(s). These are standard emojis; they travel as text
 *       (Discord renders them once they cross the bridge). OFF by default.</li>
 * </ul>
 * Filtering honours {@link WaveMotesConfig} live.
 */
public final class EmoteCatalog {
	private EmoteCatalog() {}

	/** One ready-to-suggest entry: name, text to insert and whether it is from Discord. */
	public record Entry(String name, String insert, boolean discord) {
		/** CDN file name if this is one of the saved external emotes. */
		public String savedExternalFile() {
			java.util.regex.Matcher matcher = SAVED_INSERT.matcher(insert);
			return matcher.matches() ? matcher.group(1) : null;
		}
	}

	/** Guards the collections: the live sync runs on its own thread. */
	private static final Object LOCK = new Object();

	// Own emotes: name -> PUA glyph (String so high codepoints work).
	private static final Map<String, String> BUILTIN = new LinkedHashMap<>();
	private static final List<String> BUILTIN_NAMES = new ArrayList<>();
	// Alternative spellings of OUR emotes: lowercase name -> glyph. It is what
	// stops the same emote showing up twice when the jar and the manifest disagree
	// on capitalisation (`LieMeter` embedded vs `liemeter` published), and what
	// lets `:liemeter:` still find it.
	//
	// A name Discord also uses is deliberately LEFT OUT (see rebuildAliases): six
	// of ours collide today, `:monkey:` among them, and there a shared name means
	// two different emotes rather than two spellings of one.
	private static final Map<String, String> BUILTIN_LOWER = new LinkedHashMap<>();
	// EVERY lowercase name we carry, Discord collisions included. Kept apart from
	// BUILTIN_LOWER because the two answer different questions: this one says "do
	// we already have this emote" (to avoid adding it twice) and the other says
	// "may this spelling resolve to ours" (which a Discord name may not).
	// Sharing one map put the duplicates back for exactly the six colliding names.
	private static final java.util.Set<String> BUILTIN_KEYS = new java.util.HashSet<>();
	// Codepoints EMBEDDED in the jar (the ones emotes.json ships). The dynamic
	// pack only serves textures for codepoints that are NOT here.
	private static final java.util.Set<Integer> EMBEDDED_CP = new java.util.HashSet<>();
	// Emojis de Discord: shortcode (minuscula) -> Unicode.
	private static final Map<String, String> DISCORD = new LinkedHashMap<>();
	private static final List<String> DISCORD_NAMES = new ArrayList<>();

	/** Cap on suggestions, so typing just ":" does not blow up the popup. */
	private static final int MAX_SUGGESTIONS = 100;

	public static void load() {
		synchronized (LOCK) {
			BUILTIN.clear();
			BUILTIN_NAMES.clear();
			BUILTIN_LOWER.clear();
			BUILTIN_KEYS.clear();
			// Together with the rest: a name left in here after the catalog was
			// reloaded would be taken out of a BUILTIN that no longer has it.
			DYNAMIC_NAMES.clear();
			EMBEDDED_CP.clear();
			DISCORD.clear();
			DISCORD_NAMES.clear();
			loadBuiltin();
			loadDiscord();
			// After both: an alias cannot be decided without knowing what Discord
			// already calls its own.
			rebuildAliases();
			for (String glyph : BUILTIN.values()) {
				if (!glyph.isEmpty()) {
					EMBEDDED_CP.add(glyph.codePointAt(0));
				}
			}
		}
		WaveMotes.LOGGER.info(
				"[WaveChat] catalog loaded: {} own emotes + {} Discord emojis",
				BUILTIN_NAMES.size(), DISCORD_NAMES.size());
		logCollisions();
	}

	/**
	 * Rebuilds the alternative spellings of our emotes. Call holding {@link #LOCK}.
	 *
	 * <p>The rule that matters: a lowercase name that <b>Discord already uses</b>
	 * is not an alias of ours. Without that, `:eyes:` quietly resolved to the
	 * MineWave `:EyEs:` and the 👀 became unreachable.
	 */
	private static void rebuildAliases() {
		BUILTIN_LOWER.clear();
		BUILTIN_KEYS.clear();
		for (Map.Entry<String, String> e : BUILTIN.entrySet()) {
			String lower = e.getKey().toLowerCase(Locale.ROOT);
			BUILTIN_KEYS.add(lower);
			if (DISCORD.containsKey(lower)) {
				continue;
			}
			BUILTIN_LOWER.putIfAbsent(lower, e.getValue());
		}
	}

	/**
	 * Says out loud which of our emotes share a name with a Discord one.
	 *
	 * <p>They work: an exact name wins, so `:EyEs:` is ours and `:eyes:` is the
	 * 👀. But the pair is a trap for whoever adds an emote later, and the only
	 * moment anybody would notice is when somebody types the wrong one, so it
	 * goes in the log where it can be found on purpose.
	 */
	private static void logCollisions() {
		List<String> clashes = new ArrayList<>();
		synchronized (LOCK) {
			for (String name : BUILTIN_NAMES) {
				if (DISCORD.containsKey(name.toLowerCase(Locale.ROOT))) {
					clashes.add(name);
				}
			}
		}
		if (!clashes.isEmpty()) {
			WaveMotes.LOGGER.info("[WaveChat] {} emote(s) share a name with a Discord emoji, "
					+ "exact spelling decides which one you get: {}",
					clashes.size(), String.join(", ", clashes));
		}
	}

	/** Replace the current community completely, including bundled MineWave names.
	 * Empty is meaningful: an empty guild must not inherit another guild's emotes.
	 */
	public static void replaceCommunity(Map<String, Integer> names) {
		synchronized (LOCK) {
			CommunityEmoteCodec.install(names);
			BUILTIN.clear(); BUILTIN_NAMES.clear(); DYNAMIC_NAMES.clear();
			for (var entry : names.entrySet()) {
				BUILTIN.put(entry.getKey(), new String(Character.toChars(entry.getValue())));
				BUILTIN_NAMES.add(entry.getKey());
				DYNAMIC_NAMES.add(entry.getKey());
			}
			BUILTIN_NAMES.sort(String.CASE_INSENSITIVE_ORDER);
			rebuildAliases();
		}
	}

	/** Codepoints embedded in the jar (so the dynamic pack does not duplicate them). */
	public static java.util.Set<Integer> embeddedCodepoints() {
		synchronized (LOCK) {
			return new java.util.HashSet<>(EMBEDDED_CP);
		}
	}

	/**
	 * Merges dynamic emotes (from the server manifest) into the own pool so they
	 * show up in autocomplete. It never overrides the embedded ones: if the name
	 * already exists, it is ignored. Thread-safe (called by the sync thread).
	 *
	 * <p>The name check is <b>case-insensitive on purpose</b>. The publisher keeps
	 * whatever capitalisation Discord had at the time, so the same emote can be
	 * embedded as {@code LieMeter} and published as {@code liemeter}: comparing
	 * exactly used to add both and the popup showed the same face twice. Skipping
	 * it here does not hide anything: the dynamic pack is built from the codepoints
	 * that are not embedded (see EmoteSync), not from this catalog, so the texture
	 * of the published one keeps downloading and any message carrying its codepoint
	 * still renders.
	 */
	/** Names that came from a manifest, so they can be dropped again. */
	private static final Set<String> DYNAMIC_NAMES = new LinkedHashSet<>();

	/** Take out everything the last server published. Caller holds LOCK. */
	private static void forgetDynamic() {
		if (DYNAMIC_NAMES.isEmpty()) {
			return;
		}
		for (String name : DYNAMIC_NAMES) {
			BUILTIN.remove(name);
			BUILTIN_NAMES.remove(name);
			BUILTIN_KEYS.remove(name.toLowerCase(Locale.ROOT));
		}
		DYNAMIC_NAMES.clear();
	}

	public static void mergeDynamic(Map<String, Integer> nameToCodepoint) {
		if (nameToCodepoint == null || nameToCodepoint.isEmpty()) {
			return;
		}
		boolean report = false;
		synchronized (LOCK) {
			// ⚠️ What another server published is dropped first, and this is the
			// point of the method rather than a detail of it. Every manifest
			// numbers its emotes from U+E000, so two servers hand out the same
			// codepoint to different pictures. Keeping the names of the last
			// server alongside the font of this one means typing `:monke:` and
			// getting somebody else's emote, with nothing to tell you.
			forgetDynamic();
			boolean added = false;
			for (Map.Entry<String, Integer> e : nameToCodepoint.entrySet()) {
				String name = e.getKey();
				if (!BUILTIN_KEYS.add(name.toLowerCase(Locale.ROOT))) {
					continue;
				}
				String glyph = new String(Character.toChars(e.getValue()));
				BUILTIN.put(name, glyph);
				BUILTIN_NAMES.add(name);
				DYNAMIC_NAMES.add(name);
				added = true;
			}
			if (added) {
				BUILTIN_NAMES.sort(String.CASE_INSENSITIVE_ORDER);
			}
			rebuildAliases();
			report = added;
		}
		// Said again after the sync: the emotes that arrive from the manifest are not
		// in the catalog when it is first loaded, and `monkey`, one of the pairs that
		// collide, is one of those. Reporting only at load listed four of the six.
		if (report) {
			logCollisions();
		}
	}

	private static void loadBuiltin() {
		try (InputStream in = EmoteCatalog.class.getResourceAsStream("/assets/wavechat/emotes.json")) {
			if (in == null) {
				return; // Normal: the emotes come from the server.
			}
			JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			JsonObject emotes = root.getAsJsonObject("emotes");
			for (Map.Entry<String, JsonElement> e : emotes.entrySet()) {
				String glyph = new String(Character.toChars(e.getValue().getAsInt()));
				BUILTIN.put(e.getKey(), glyph);
				BUILTIN_NAMES.add(e.getKey());
			}
			BUILTIN_NAMES.sort(String.CASE_INSENSITIVE_ORDER);
		} catch (Exception ex) {
			WaveMotes.LOGGER.error("[WaveChat] error loading own emotes", ex);
		}
	}

	private static void loadDiscord() {
		try (InputStream in = EmoteCatalog.class.getResourceAsStream("/assets/wavechat/discord_emojis.json")) {
			if (in == null) {
				WaveMotes.LOGGER.warn("[WaveChat] discord_emojis.json not found");
				return;
			}
			JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			for (Map.Entry<String, JsonElement> e : root.entrySet()) {
				DISCORD.put(e.getKey(), e.getValue().getAsString());
				DISCORD_NAMES.add(e.getKey());
			}
			DISCORD_NAMES.sort(String.CASE_INSENSITIVE_ORDER);
		} catch (Exception ex) {
			WaveMotes.LOGGER.error("[WaveChat] error loading Discord emojis", ex);
		}
	}

	/** True if the shortcode exists in the Discord set (to validate in the GUI). */
	public static boolean discordHas(String shortcode) {
		return DISCORD.containsKey(shortcode.toLowerCase(Locale.ROOT));
	}

	/** Texto a insertar (glifo/emoji) de un shortcode de Discord, o null. */
	public static String discordInsert(String shortcode) {
		return DISCORD.get(shortcode.toLowerCase(Locale.ROOT));
	}

	/** {@code :nombre:} escrito a mano, para carteles y libros. */
	private static final java.util.regex.Pattern SHORTCODE =
			java.util.regex.Pattern.compile(":([A-Za-z0-9_+-]{1,64}):");
	private static final java.util.regex.Pattern SAVED_INSERT =
			java.util.regex.Pattern.compile(":[A-Za-z0-9_+-]{1,64}: \\[dmo:(\\d{1,20}\\.(?:png|gif))]", java.util.regex.Pattern.CASE_INSENSITIVE);

	/**
	 * Turns the {@code :name:} in a text into its glyph.
	 *
	 * <p>For signs and books, where there is no autocomplete to do it for you.
	 * It is applied on confirm, so what gets stored in the block is already the
	 * glyph: <b>everybody sees it</b>, mod or no mod, because the font ships in
	 * the server resource pack. The mod is only needed to write it.
	 *
	 * <p>A name that does not exist is left alone: typing {@code 10:30:} on a
	 * sign can never end up as a stray glyph.
	 */
	public static String expandShortcodes(String text) {
		boolean builtin = true;
		boolean discord = false;
		Set<String> enabled = Set.of();
		try {
			WaveMotesConfig cfg = WaveMotesConfig.get();
			builtin = cfg.builtinEmotesEnabled;
			discord = cfg.discordNativeEnabled;
			enabled = cfg.enabledNativeEmotes;
		} catch (Throwable ignored) {
			// Defaults also support the offline harnesses.
		}
		return expandShortcodes(text, builtin, discord, enabled);
	}

	/** Same resolution for typing, signs and books, with explicit emote settings. */
	public static String expandShortcodes(String text, boolean builtin, boolean discord,
			Set<String> enabledNativeEmotes) {
		if (text == null || text.indexOf(':') < 0) {
			return text;
		}
		java.util.regex.Matcher m = SHORTCODE.matcher(text);
		StringBuilder out = new StringBuilder(text.length());
		int last = 0;
		synchronized (LOCK) {
			while (m.find()) {
				String name = m.group(1);
				// Order matters, and this is the whole reason it is written out:
				// `:EyEs:` is a MineWave emote and `:eyes:` is Discord's 👀. Six pairs
				// collide like that today, `:monkey:` among them. An EXACT name always
				// wins, whichever source it is in; only when nothing matches exactly do
				// we fall back to ignoring case, which is what lets `:liemeter:` still
				// find the embedded `LieMeter`.
				String glyph = null;
				if (builtin) {
					glyph = BUILTIN.get(name);
				}
				String lower = name.toLowerCase(Locale.ROOT);
				if (glyph == null && (discord || (enabledNativeEmotes != null
						&& enabledNativeEmotes.contains(lower)))) {
					glyph = DISCORD.get(lower);
				}
				if (glyph == null && builtin) {
					glyph = BUILTIN_LOWER.get(name.toLowerCase(Locale.ROOT));
				}
				if (glyph != null) {
					out.append(text, last, m.start()).append(glyph);
					last = m.end();
				}
			}
		}
		if (last == 0) {
			return text;
		}
		return out.append(text, last, text.length()).toString();
	}

	/**
	 * Variant for the chat and DM boxes. On top of the normal glyphs, it turns a
	 * saved external emote into its transportable token; the box renderer hides
	 * it and paints the image, while sending still keeps the ID.
	 */
	public static String expandChatShortcodes(String text) {
		String expanded = expandShortcodes(text);
		if (expanded == null || expanded.indexOf(':') < 0) {
			return expanded;
		}
		WaveMotesConfig cfg;
		try {
			cfg = WaveMotesConfig.get();
		} catch (Throwable ignored) {
			return expanded;
		}
		return expandSavedShortcodes(expanded, cfg.savedExternalEmotes);
	}

	/**
	 * {@link #expandChatShortcodes(String)} for a whole line of the chat box. Plain
	 * chat expands everywhere; a command only inside its free text (see
	 * {@link CommandMessage}), so {@code /msg Pyra :sob:} works and {@code /tp}
	 * keeps its arguments.
	 */
	public static String expandOutgoing(String line) {
		if (line == null || line.indexOf(':') < 0) {
			return line;
		}
		if (!line.stripLeading().startsWith("/")) {
			return expandChatShortcodes(line);
		}
		return CommandMessage.mapText(line, CommandMessage.inChatLine(line), EmoteCatalog::expandChatShortcodes);
	}

	/** Parte pura de {@link #expandChatShortcodes(String)}, tambien comprobable sin Fabric. */
	public static String expandSavedShortcodes(String expanded, Map<String, String> savedEmotes) {
		if (expanded == null || savedEmotes == null || savedEmotes.isEmpty()) {
			return expanded;
		}
		java.util.regex.Matcher matcher = SHORTCODE.matcher(expanded);
		StringBuilder out = new StringBuilder(expanded.length());
		int last = 0;
		while (matcher.find()) {
			String name = matcher.group(1);
			String file = savedEmotes.get(name);
			if (file != null && file.matches("[0-9]{1,20}\\.(?:png|gif)")) {
				out.append(expanded, last, matcher.start())
						.append(':').append(name).append(": [dmo:").append(file).append(']');
				last = matcher.end();
			}
		}
		return last == 0 ? expanded : out.append(expanded, last, expanded.length()).toString();
	}

	/** Names of the own emotes, ignoring the config. */
	public static List<String> builtinNames() {
		synchronized (LOCK) {
			return List.copyOf(BUILTIN_NAMES);
		}
	}

	/** Glyph of an own emote by name, or null. */
	public static String builtinInsert(String name) {
		synchronized (LOCK) {
			return builtinGlyph(name);
		}
	}

	/**
	 * Glyph of an own emote, exact name first and ignoring case after. Writing
	 * {@code :liemeter:} has to keep working even though the catalog only carries
	 * the embedded {@code LieMeter}. Call it holding {@link #LOCK}.
	 */
	private static String builtinGlyph(String name) {
		String glyph = BUILTIN.get(name);
		return glyph != null ? glyph : BUILTIN_LOWER.get(name.toLowerCase(Locale.ROOT));
	}

	public static int builtinSize() {
		return BUILTIN_NAMES.size();
	}

	public static int discordSize() {
		return DISCORD_NAMES.size();
	}

	/**
	 * All the native Discord emojis, for their own tab in the picker.
	 *
	 * <p>Kept apart from {@link #matching(String)} on purpose: there is a cap of
	 * 100 there and they are not dumped on an empty prefix, because there are
	 * almost two thousand of them and they would bury the MineWave emotes. In a
	 * tab of their own they bother nobody, so there is no cap: the panel only
	 * draws the rows that are visible.
	 *
	 * <p>It searches by "contains" and not by "starts with": nobody remembers
	 * whether the crying-with-laughter one is called {@code joy} or {@code laughing}.
	 */
	public static List<Entry> discordAll(String filter) {
		return discordAll(filter, false);
	}

	public static List<Entry> discordAll(String filter, boolean reactionPicker) {
		String f = filter.toLowerCase(Locale.ROOT);
		List<Entry> out = new ArrayList<>();
		synchronized (LOCK) {
			for (String n : DISCORD_NAMES) {
				if (f.isEmpty() || n.contains(f)) {
					String glyph = DISCORD.get(n);
					// Only the ones we ship a picture for. Minecraft's font has no
					// emoji at all, so the 503 without art used to show up as rows of
					// little empty squares.
					if (EmojiArt.covers(reactionPicker ? EmojiArt.flagGlyph(glyph) : glyph)) {
						out.add(new Entry(n, glyph, true));
					}
				}
			}
		}
		return out;
	}

	/**
	 * Suggestions for a prefix, honouring the config: own emotes if they are on;
	 * Discord emojis if they are ALL on or the shortcode is whitelisted.
	 * Case-insensitive.
	 * With an EMPTY prefix (just ":") the list only carries the own emotes
	 * (+ the whitelisted Discord ones); the full Discord set only shows up once
	 * you type at least one character, so the clean list is not flooded.
	 */
	public static List<Entry> matching(String prefix) {
		return matching(prefix, MAX_SUGGESTIONS);
	}

	/**
	 * The same, with a cap of your choosing.
	 *
	 * <p>The 100 belongs to the popup that opens while typing, where more rows
	 * than that is noise. The emote picker is a grid with a scrollbar and has to
	 * offer <b>every</b> emote: with the 100 cap and 148 emotes in alphabetical
	 * order, everything from {@code :RIZZ:} to {@code :YesYes:} (48 of them) could
	 * not be picked at all (8-dec-2026).
	 */
	public static List<Entry> matching(String prefix, int limit) {
		WaveMotesConfig cfg = WaveMotesConfig.get();
		String p = prefix.toLowerCase(Locale.ROOT);
		List<Entry> out = new ArrayList<>();
		// Two spellings of the SAME emote must not show up twice (`LieMeter` embedded
		// and `liemeter` published). Discord is deliberately left out of this: there,
		// a shared name means two DIFFERENT emotes (`:EyEs:` ours, `:eyes:` the 👀),
		// and hiding one of them would be losing an emote, not removing a duplicate.
		java.util.Set<String> seen = new java.util.HashSet<>();

		synchronized (LOCK) {
		// The saved ones go first: they have no static glyph, but the popup and the
		// picker already know how to paint their real texture. That also keeps them
		// out of the 100 cap that the embedded emotes would eat.
		for (Map.Entry<String, String> saved : cfg.savedExternalEmotes.entrySet()) {
			String name = saved.getKey();
			String file = saved.getValue();
			if (name.toLowerCase(Locale.ROOT).startsWith(p)
					&& file.matches("[0-9]{1,20}\\.(?:png|gif)")
					&& seen.add(name.toLowerCase(Locale.ROOT))) {
				out.add(new Entry(name, ":" + name + ": [dmo:" + file + "]", true));
				if (out.size() >= limit) {
					return out;
				}
			}
		}
		if (cfg.builtinEmotesEnabled) {
			for (String n : BUILTIN_NAMES) {
				if (n.toLowerCase(Locale.ROOT).startsWith(p)
						&& seen.add(n.toLowerCase(Locale.ROOT))) {
					out.add(new Entry(n, BUILTIN.get(n), false));
					if (out.size() >= limit) {
						return out;
					}
				}
			}
		}

		boolean allAllowed = cfg.discordNativeEnabled;
		boolean typedPrefix = !p.isEmpty();
		for (String n : DISCORD_NAMES) {
			// With a bare ":" (empty prefix) we do NOT dump the ~1900 Discord emojis:
			// the clean list shows the own emotes only. The Discord ones show up once
			// something is typed (":sku"). Whitelisted ones (added on purpose) do
			// always show.
			boolean wanted = cfg.enabledNativeEmotes.contains(n) || (allAllowed && typedPrefix);
			if (!wanted) {
				continue;
			}
			if (n.startsWith(p) && EmojiArt.covers(DISCORD.get(n))) {
				out.add(new Entry(n, DISCORD.get(n), true));
				if (out.size() >= limit) {
					return out;
				}
			}
		}
		} // synchronized
		return out;
	}
}
