package xyz.w4ve.wavemotes.client;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

/**
 * The font that draws Discord emoji in colour: {@code wavechat:emoji}.
 *
 * <p>Until 5.0.0 the emoji pictures lived inside {@code minecraft:default}, and
 * that font is the whole game's. Every ▶, ⬆, ❤, ✔ or © that anybody wrote on a
 * sign, a scoreboard or a server message turned into a coloured emoji for
 * whoever had the mod, and people found emoji on their signs that they never put
 * there. Vanilla already has a (monochrome) glyph for all of them, so the
 * emoji are now opt-in: they live in their own font, which ends with a
 * reference to {@code minecraft:default}, and only WaveChat's own text asks for
 * it (chat, reactions, the picker, the chat and DM boxes).
 *
 * <p>Because of the reference, putting a whole message in this font changes
 * nothing but the emoji: letters, MineWave emotes and anything a resource pack
 * adds to the default font still come from there.
 *
 * <p>On MineWave the chain is one step longer: {@code wavechat:emoji_minewave}
 * is the one the emotes its hub publishes are put in front of.
 * Our emotes start at U+E000, where every resource pack puts its icons, and a
 * pack the player installs wins over the jar inside {@code minecraft:default}.
 * Redstone Tweaks puts its container guides on U+E001-U+E015, so AmISalt saw
 * the hopper's timing table where {@code :flyingstone:} should be (8-dic-2026).
 * Only chat goes through the longer chain: the pack's guides in a hopper's
 * title still come from {@code minecraft:default}, where the pack wins. On any
 * other server the short chain stays, so their icons on the same codepoints
 * stay theirs.
 */
public final class EmojiFont {
	private EmojiFont() {}

	public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("wavechat", "emoji");

	/** The same font with MineWave's emotes in front of any resource pack. */
	public static final ResourceLocation MINEWAVE_ID =
			ResourceLocation.fromNamespaceAndPath("wavechat", "emoji_minewave");

	/**
	 * The edit boxes ask once per character and per frame, and the answer only
	 * changes when you join or leave a server: half a second of cache is plenty.
	 */
	private static final long RECHECK_NANOS = 500_000_000L;
	private static volatile long checkedAt;
	private static volatile boolean minewave;
	/** Tests only: forces the answer instead of asking the connection. */
	static volatile Boolean forced;

	/**
	 * True while playing on MineWave: one of its hosts, a server whose hub is
	 * MineWave's, or one the player listed for WaveChat (an IP or a tunnel to
	 * the same server). Never on "everywhere" alone: there the server can be
	 * anybody's, and so can its icons.
	 */
	public static boolean onMineWave() {
		Boolean f = forced;
		if (f != null) {
			return f;
		}
		long now = System.nanoTime();
		if (now - checkedAt < RECHECK_NANOS && checkedAt != 0) {
			return minewave;
		}
		boolean answer;
		try {
			answer = askMineWave();
		} catch (Throwable ignored) {
			// Outside the game (harness) there is no server.
			answer = false;
		}
		minewave = answer;
		checkedAt = now;
		return answer;
	}

	private static boolean askMineWave() {
		String host = WaveChatScope.currentHost();
		if (host == null) {
			return false;
		}
		if (Preset.owns(host)) {
			return true;
		}
		xyz.w4ve.wavemotes.client.hub.Hub hub = xyz.w4ve.wavemotes.client.hub.HubDirectory.of(host);
		if (hub != null) {
			return Preset.owns(hostOf(hub.base()));
		}
		return WaveChatScope.active()
				&& WaveChatScope.matches(WaveMotesConfig.get().enabledServers, host);
	}

	private static String hostOf(String url) {
		try {
			return java.net.URI.create(url).getHost();
		} catch (Exception e) {
			return null;
		}
	}

	/** True if the style is still on the default font (and so may get emoji). */
	private static boolean isDefault(Style style) {
		return Style.DEFAULT_FONT.equals(style.getFont());
	}

	/** True if the style is on this font, with or without MineWave's emotes. */
	private static boolean isEmoji(Style style) {
		return isFont(style, ID) || isFont(style, MINEWAVE_ID);
	}

	private static boolean isFont(Style style, ResourceLocation id) {
		return id.equals(style.getFont());
	}

	/**
	 * True if a character in this style is drawn by the font MineWave's emotes
	 * live in: the default one, or this one, which ends by referring to it. Any
	 * other font is somebody's resource pack, and its Private Use Area characters
	 * are its own icons even when they share a codepoint with one of our emotes.
	 */
	public static boolean drawsEmotes(Style style) {
		return isDefault(style) || isEmoji(style);
	}

	// The one place that names the font type: 1.21.9 wrapped it in a
	// FontDescription, and tools/multiversion.py rewrites only these three lines.
	private static Style withEmoji(Style style) {
		return style.withFont(onMineWave() ? MINEWAVE_ID : ID);
	}

	/** The style moved to the emoji font, unless it already chose another font. */
	public static Style style(Style style) {
		return isDefault(style) ? withEmoji(style) : style;
	}

	/**
	 * The same component with emoji on. Only the root style changes: children
	 * without a font of their own inherit it, and the ones that picked one (the
	 * reply arrow in {@code uniform}, for example) keep it.
	 */
	public static Component apply(Component component) {
		if (component == null || !isDefault(component.getStyle())) {
			return component;
		}
		MutableComponent copy = component.copy();
		copy.setStyle(withEmoji(component.getStyle()));
		return copy;
	}

	public static MutableComponent literal(String text) {
		return Component.literal(text).withStyle(style(Style.EMPTY));
	}

	/** Same thing for text that is already laid out (edit boxes, chat lines). */
	public static FormattedCharSequence apply(FormattedCharSequence text) {
		if (text == null) {
			return null;
		}
		return sink -> text.accept((index, style, codepoint) ->
				sink.accept(index, style(style), codepoint));
	}
}
