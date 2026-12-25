package xyz.w4ve.wavemotes.client.reply;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Clickable links in chat (asked for by AmISalt, 2026-08-10).
 *
 * <p>Minecraft chat does <b>not</b> detect URLs: only what carries a
 * {@link ClickEvent} is clickable, and the Discord bridge sends plain text.
 * That is why a link pasted in Discord arrives in the game as dead letters.
 *
 * <p>Here we look for URLs in the already received message and give them the
 * link style. <b>The text does not change</b>: only the {@link Style}. That
 * matters because {@code ChatMedia.expand} locates the tokens by position over
 * the plain text, so decorating first does not move a single index.
 *
 * <p><b>The delicate part:</b> the link is invented by the mod, not by the
 * server. On somebody else's server a person could write something that looks
 * trustworthy and is not, so:
 * <ul>
 * <li>the {@code wc:url:} mark in the style makes the click always go through
 * the confirmation screen, even if the player has it turned off
 * (see {@code ScreenLinkMixin});</li>
 * <li>http and https only, never {@code javascript:} nor {@code file:};</li>
 * <li>anything carrying {@code user@} in the authority or a host with
 * non-ASCII characters is dropped (the homograph trick:
 * {@code discоrd.com} has a Cyrillic o).</li>
 * </ul>
 */
public final class ChatLinks {
	private ChatLinks() {}

	/** Style mark: only carried by what the mod made clickable. */
	public static final String MARK = "wc:url:";

	/** Linkificar en todos los servidores. */
	public static final String MODE_ALL = "all";
	/** Solo dentro de MineWave. */
	public static final String MODE_MINEWAVE = "minewave";
	/** Nunca. */
	public static final String MODE_OFF = "off";

	private static final int LINK_COLOR = 0x55AAFF;

	/**
	 * Domains without an {@code http://} in front that we want to catch anyway.
	 * The list is short on purpose: without it, {@code file.txt} or
	 * {@code version.1.21} would turn into links.
	 */
	private static final String TLDS = "com|net|org|gg|io|xyz|dev|me|tv|co|es|cr|app|gl|be"
			+ "|ly|sh|to|info|link|edu|gov|moe|cc|fm|wiki|news|site|club|online|store|pro";

	private static final Pattern URL = Pattern.compile("(?i)(?<![\\w@.-])("
			+ "https?://[^\\s<>\"'\\[\\]]+"
			+ "|www\\.[^\\s<>\"'\\[\\]]+"
			+ "|(?:[a-z0-9](?:[-a-z0-9]*[a-z0-9])?\\.)+(?:" + TLDS + ")(?![a-z0-9-])"
			+ "(?:[/?#][^\\s<>\"'\\[\\]]*)?"
			+ ")");

	/** Punctuation that tends to sit at the end of a link and is not part of it. */
	private static final String TRAILING = ".,;:!?…'\"";

	/**
	 * Gives link style to the URLs in the message. Returns the same component if
	 * there is none: this runs for every line coming into chat.
	 */
	public static Component decorate(Component in) {
		if (in == null || !enabled()) {
			return in;
		}
		return apply(in);
	}

	/**
	 * The real work, without looking at settings or server. Kept apart so it can
	 * be tested outside the game ({@code tools/ChatLinksCheck}).
	 */
	public static Component apply(Component in) {
		String flat = in.getString();
		if (flat.indexOf('.') < 0 && flat.indexOf(':') < 0) {
			return in;
		}
		if (!URL.matcher(flat).find()) {
			return in;
		}
		MutableComponent out = Component.empty();
		boolean[] touched = {false};
		in.visit((style, text) -> {
			// Whatever is already clickable (mod notices, waypoints, server commands)
			// is left alone: we are not going to override anybody's intent.
			if (style.getClickEvent() != null || isMarked(style)) {
				out.append(Component.literal(text).withStyle(style));
				return Optional.empty();
			}
			Matcher m = URL.matcher(text);
			int last = 0;
			while (m.find()) {
				String raw = trimTrailing(m.group(1));
				String url = normalize(raw);
				if (url == null) {
					continue;
				}
				int end = m.start(1) + raw.length();
				if (m.start() > last) {
					out.append(Component.literal(text.substring(last, m.start())).withStyle(style));
				}
				out.append(Component.literal(raw).withStyle(linkStyle(style, url)));
				touched[0] = true;
				last = end;
			}
			if (last < text.length()) {
				out.append(Component.literal(text.substring(last)).withStyle(style));
			}
			return Optional.empty();
		}, Style.EMPTY);
		return touched[0] ? out : in;
	}

	/** Did the mod make this style clickable? Used by the click mixin. */
	public static boolean isMarked(Style style) {
		String insertion = style == null ? null : style.getInsertion();
		return insertion != null && insertion.startsWith(MARK);
	}

	/** The URL stored in the mark, to confirm it before opening. */
	public static String urlOf(Style style) {
		return isMarked(style) ? style.getInsertion().substring(MARK.length()) : null;
	}

	private static Style linkStyle(Style base, String url) {
		return base.withColor(LINK_COLOR)
				.withUnderlined(true)
				.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url))
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
						Component.translatable("chat.link.open")
								.append(Component.literal("\n" + url)
										.withStyle(ChatFormatting.GRAY))))
				.withInsertion(MARK + url);
	}

	/**
	 * Leaves the URL ready to open, or {@code null} if it should not be touched.
	 * Mind what gets rejected: that is the part that avoids trouble.
	 */
	public static String normalize(String raw) {
		if (raw == null || raw.length() < 4 || raw.length() > 2000) {
			return null;
		}
		String candidate = raw;
		String lower = candidate.toLowerCase(Locale.ROOT);
		if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
			if (lower.indexOf("://") >= 0) {
				return null; // otro esquema: ni javascript:, ni file:, ni data:
			}
			candidate = "https://" + candidate;
		}
		try {
			URI uri = new URI(candidate);
			String scheme = uri.getScheme();
			String host = uri.getHost();
			if (scheme == null || host == null || host.isEmpty()) {
				return null;
			}
			if (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https")) {
				return null;
			}
			// getHost() returns null when there is a user@ or odd characters, but the
			// raw authority gives it away just as well and is easier to read than to trust.
			String authority = uri.getRawAuthority();
			if (authority == null || authority.indexOf('@') >= 0) {
				return null;
			}
			if (!isAscii(host) || host.indexOf('.') < 0) {
				return null;
			}
			return uri.toASCIIString();
		} catch (Exception e) {
			return null;
		}
	}

	/** Strips the punctuation stuck to the end and the closers with no opener. */
	public static String trimTrailing(String url) {
		String out = url;
		while (!out.isEmpty()) {
			char c = out.charAt(out.length() - 1);
			if (TRAILING.indexOf(c) >= 0
					|| (c == ')' && count(out, '(') < count(out, ')'))
					|| (c == ']' && count(out, '[') < count(out, ']'))
					|| (c == '}' && count(out, '{') < count(out, '}'))) {
				out = out.substring(0, out.length() - 1);
			} else {
				break;
			}
		}
		return out;
	}

	private static int count(String s, char c) {
		int n = 0;
		for (int i = 0; i < s.length(); i++) {
			if (s.charAt(i) == c) {
				n++;
			}
		}
		return n;
	}

	private static boolean isAscii(String s) {
		for (int i = 0; i < s.length(); i++) {
			if (s.charAt(i) > 127) {
				return false;
			}
		}
		return true;
	}

	/** Should we linkify here? Depends on the setting and on the connected server. */
	static boolean enabled() {
		try {
			String mode = WaveMotesConfig.get().chatLinksMode;
			if (MODE_OFF.equals(mode)) {
				return false;
			}
			if (!Minecraft.getInstance().options.chatLinks().get()) {
				return false; // el jugador ya dijo que no quiere links en el chat
			}
			return !MODE_MINEWAVE.equals(mode) || onMineWave();
		} catch (Throwable e) {
			return false; // sin juego (harness) no hay nada que decorar
		}
	}

	/** The connected server, for the "MineWave only" mode. */
	static boolean onMineWave() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.hasSingleplayerServer()) {
			return true;
		}
		ServerData data = mc.getCurrentServer();
		if (data == null || data.ip == null) {
			return false;
		}
		String host = data.ip.toLowerCase(Locale.ROOT);
		int port = host.indexOf(':');
		if (port >= 0) {
			host = host.substring(0, port);
		}
		return xyz.w4ve.wavemotes.client.Preset.owns(host);
	}
}
