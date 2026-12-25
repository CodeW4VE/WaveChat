package xyz.w4ve.wavemotes.client.media;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatPaths;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The last images that went through chat, so they can be sent again.
 *
 * <p>It is what the GIF tab of the picker needs: Discord has a Tenor search
 * behind it, we do not, but in practice what people want to forward is the GIF
 * they just saw, not any random one off the internet.
 *
 * <p>Nothing has to be asked of the server: the chat token already carries the
 * id and the size, and the file was left in the disk cache when it was drawn.
 * Sending it again is writing the same token, which is plain text.
 */
public final class RecentMedia {
	private RecentMedia() {}

	/**
	 * How many we remember. Enough for "the one from a while back", without
	 * fattening the JSON.
	 */
	private static final int MAX = 60;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** One seen image: the id, its size and when it was seen. */
	public record Item(String id, int width, int height, long seen) {}

	private static final List<Item> ITEMS = new ArrayList<>();
	private static boolean loaded;
	private static boolean dirty;

	/** Null if there is no environment yet (or if the loader cannot tell us where). */
	private static Path file() {
		try {
			return WaveChatPaths.root().resolve("recent.json");
		} catch (Throwable e) {
			return null;
		}
	}

	public static synchronized void load() {
		if (loaded) {
			return;
		}
		loaded = true;
		Path p = file();
		if (p == null || !Files.isRegularFile(p)) {
			return;
		}
		try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
			List<Item> read = GSON.fromJson(r, new TypeToken<List<Item>>() {}.getType());
			if (read != null) {
				for (Item i : read) {
					if (i != null && i.id() != null && i.width() > 0 && i.height() > 0) {
						ITEMS.add(i);
					}
				}
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] unreadable recents: {}", e.toString());
		}
	}

	/**
	 * Records an image seen in chat. Called for EVERY token drawn, that is, an
	 * awful lot: if we already had it, only the date is updated and disk is untouched.
	 */
	public static synchronized void seen(String id, int width, int height) {
		load();
		long now = System.currentTimeMillis();
		for (int i = 0; i < ITEMS.size(); i++) {
			if (ITEMS.get(i).id().equals(id)) {
				// Already there: move it to the front, but do not rewrite the file over this.
				Item old = ITEMS.remove(i);
				ITEMS.add(0, new Item(old.id(), old.width(), old.height(), now));
				return;
			}
		}
		ITEMS.add(0, new Item(id, width, height, now));
		while (ITEMS.size() > MAX) {
			ITEMS.remove(ITEMS.size() - 1);
		}
		dirty = true;
	}

	/** From the most recent to the oldest. */
	public static synchronized List<Item> all() {
		load();
		return Collections.unmodifiableList(new ArrayList<>(ITEMS));
	}

	/** Saves if there is anything new. Called when chat closes, not on every message. */
	public static synchronized void saveIfDirty() {
		if (!dirty) {
			return;
		}
		try {
			Path p = file();
			if (p == null) {
				return;
			}
			Files.createDirectories(p.getParent());
			try (Writer w = Files.newBufferedWriter(p, StandardCharsets.UTF_8)) {
				GSON.toJson(ITEMS, w);
			}
			// Only after actually writing: otherwise a failure resolving the folder
			// would eat the whole session's recents.
			dirty = false;
		} catch (Exception e) {
			WaveMotes.LOGGER.warn("[WaveChat] could not save the recents: {}", e.toString());
		}
	}

	/** The token exactly as it goes into chat. */
	public static String token(Item item) {
		return "[img:" + item.id() + ":" + item.width() + "x" + item.height() + "]";
	}
}
