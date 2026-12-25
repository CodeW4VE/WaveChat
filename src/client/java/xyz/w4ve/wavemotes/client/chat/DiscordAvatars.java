package xyz.w4ve.wavemotes.client.chat;

import net.minecraft.client.gui.GuiGraphics;
import xyz.w4ve.wavemotes.client.media.ChatMediaRenderer;
import xyz.w4ve.wavemotes.client.media.MediaStore;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The Discord profile picture of whoever wrote a {@code [dc]} line, where a player
 * line has its Minecraft face.
 *
 * <p>The hub sends the avatar URL with each Discord message ({@code avatar} in the
 * chat events). It is kept by author name, not by message, so the picture also
 * shows on a line the hub has not bound yet, as long as that person wrote before.
 * Only Discord's own CDN is accepted: the URL comes from the hub, but a client never
 * downloads from wherever a chat event points.
 */
public final class DiscordAvatars {
	private DiscordAvatars() {}

	/** Prefix of a row author that wants a Discord avatar instead of a player face. */
	public static final String MARK = "\u0000dc:";

	/** cdn.discordapp.com: avatars/{user}/{hash}.png, a server avatar guilds/{g}/users/{u}/avatars/{hash}.png, or embed/avatars/{n}.png */
	private static final Pattern URL = Pattern.compile(
			"(https://cdn\\.discordapp\\.com/(?:avatars/[0-9]{1,20}|guilds/[0-9]{1,20}/users/[0-9]{1,20}/avatars|embed/avatars)/)([A-Za-z0-9_]{1,40}\\.png)(?:\\?size=[0-9]{1,4})?");
	private static final int SIDE = 32, LIMIT = 300;

	private static final Map<String, MediaStore.Source> SOURCES = new LinkedHashMap<>();
	private static final Map<String, String> FILES = new LinkedHashMap<>();

	/** Remembers the avatar of a Discord author; anything but a Discord CDN png is ignored. */
	public static synchronized void remember(String author, String url) {
		if (author == null || author.isBlank() || url == null) return;
		var match = URL.matcher(url.trim());
		if (!match.matches()) return;
		String key = author.trim().toLowerCase(Locale.ROOT);
		SOURCES.remove(key);
		FILES.remove(key);
		SOURCES.put(key, new MediaStore.Source(match.group(1), MediaStore.AVATAR_DIR, SIDE, "?size=" + SIDE));
		FILES.put(key, match.group(2));
		while (SOURCES.size() > LIMIT) {
			String oldest = SOURCES.keySet().iterator().next();
			SOURCES.remove(oldest);
			FILES.remove(oldest);
		}
	}

	/** The avatar for a {@code [dc]} line, a grey square while it loads, nothing if unknown. */
	public static void draw(GuiGraphics g, String author, int x, int y, int size, float alpha) {
		MediaStore.Source source;
		String file;
		synchronized (DiscordAvatars.class) {
			String key = author.trim().toLowerCase(Locale.ROOT);
			source = SOURCES.get(key);
			file = FILES.get(key);
		}
		if (source == null || file == null) return;
		var entry = MediaStore.get(file, source);
		if (entry.state() == MediaStore.Entry.State.READY && entry.asset() != null) {
			ChatMediaRenderer.drawWhole(g, entry.asset(), x, y, size, size, alpha);
		} else if (entry.state() == MediaStore.Entry.State.LOADING) {
			g.fill(x, y, x + size, y + size, ((int) (alpha * 255) << 24) | 0x3A3A3A);
		}
	}
}
