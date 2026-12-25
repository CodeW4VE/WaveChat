package xyz.w4ve.wavemotes.client.media;

import org.jetbrains.annotations.Nullable;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.NetDiagnostics;
import xyz.w4ve.wavemotes.client.WaveChatPaths;
import xyz.w4ve.wavemotes.client.WaveHttp;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Cache of the chat images: disk, RAM and GPU.
 *
 * <p>Life of a new image: the renderer asks for it by id, the download is queued
 * here (background thread), it is saved into {@code config/wavechat/media/} and
 * decoded; the result waits in a queue until the render thread uploads it to the
 * GPU. Meanwhile chat draws the gap with a frame.
 *
 * <p><b>The id never leaves chat as a URL.</b> It is validated against a
 * character whitelist and pasted under the configured base, so a message cannot
 * make your client hit an arbitrary host.
 */
public final class MediaStore {
	private MediaStore() {}

	private static final Pattern SAFE_ID = Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,63}");

	private static final Path CACHE_DIR = WaveChatPaths.root().resolve("media");

	private static final AtomicInteger THREAD_SEQ = new AtomicInteger();
	private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
		Thread t = new Thread(r, "WaveChat-Media-" + THREAD_SEQ.incrementAndGet());
		t.setDaemon(true);
		return t;
	});

	private static final Map<String, Entry> ENTRIES = new ConcurrentHashMap<>();

	/** State of a chat image. */
	public static final class Entry {
		public enum State { LOADING, READY, ERROR }

		volatile State state = State.LOADING;
		volatile MediaAsset asset;
		volatile DecodedMedia pendingUpload;
		volatile String error;

		public State state() {
			return state;
		}

		public MediaAsset asset() {
			return asset;
		}

		public String error() {
			return error;
		}
	}

	/**
	 * Where a file comes from. There are two sources: chat images (configurable
	 * base, large) and animated emotes (emote base, small). They go into the same
	 * cache so they share the GPU budget, but with the key and the folder kept
	 * apart so a repeated name cannot overwrite the other one.
	 *
	 * @param baseUrl  where to download from; null = the chat one, taken from config
	 * @param dir      cache subfolder on disk
	 * @param maxPixels maximum side when decoding
	 * @param query    fixed text after the file name in the URL (e.g. {@code ?size=64}); empty for none
	 */
	public record Source(String baseUrl, String dir, int maxPixels, String query) {
		public Source(String baseUrl, String dir, int maxPixels) {
			this(baseUrl, dir, maxPixels, "");
		}
	}

	/** The usual source: chat images. */
	public static final Source CHAT = new Source(null, "media", 0);

	/** Cache folder for the animated emotes (the base is given by the caller). */
	public static final String EMOTE_DIR = "emotes";

	/** Cache folder for Discord profile pictures beside [dc] lines. */
	public static final String AVATAR_DIR = "discord-avatars";

	/**
	 * Returns the state of the image, starting the download the first time.
	 * Meant to be called from the renderer: it never blocks.
	 */
	public static Entry get(String id) {
		return get(id, CHAT);
	}

	/** Same, but from another source (animated emotes). */
	public static Entry get(String id, Source source) {
		String key = source.dir() + "/" + id;
		Entry existing = ENTRIES.get(key);
		if (existing != null) {
			if (existing.asset != null) {
				existing.asset.touch();
			}
			return existing;
		}
		Entry entry = new Entry();
		if (!SAFE_ID.matcher(id).matches()) {
			entry.state = Entry.State.ERROR;
			entry.error = "id invalido";
			ENTRIES.put(key, entry);
			return entry;
		}
		Entry raced = ENTRIES.putIfAbsent(key, entry);
		if (raced != null) {
			return raced;
		}
		POOL.submit(() -> fetch(id, source, entry));
		return entry;
	}

	/**
	 * Uploads to the GPU whatever has finished decoding. <b>Render thread.</b>
	 * Called once per chat frame, before drawing.
	 */
	public static void pumpUploads() {
		for (Entry e : ENTRIES.values()) {
			DecodedMedia pending = e.pendingUpload;
			if (pending == null) {
				continue;
			}
			e.pendingUpload = null;
			try {
				e.asset = MediaAsset.upload(pending);
				e.state = Entry.State.READY;
			} catch (Exception ex) {
				pending.close();
				e.state = Entry.State.ERROR;
				e.error = ex.toString();
				WaveMotes.LOGGER.warn("[WaveChat] could not upload the image to the GPU: {}", ex.toString());
			}
		}
		trim();
	}

	/**
	 * Releases the least used images when we go over the count or the memory.
	 * The memory cap is the one that really matters: a long GIF can take up as
	 * much as forty still images.
	 */
	private static void trim() {
		WaveMotesConfig cfg = WaveMotesConfig.get();
		int maxCount = Math.max(4, cfg.mediaCacheSize);
		long maxBytes = Math.max(16, cfg.mediaCacheMb) * 1024L * 1024L;

		List<Map.Entry<String, Entry>> ready = new ArrayList<>();
		long bytes = 0;
		for (Map.Entry<String, Entry> e : ENTRIES.entrySet()) {
			MediaAsset asset = e.getValue().asset;
			if (asset != null) {
				ready.add(e);
				bytes += asset.gpuBytes();
			}
		}
		if (ENTRIES.size() <= maxCount && bytes <= maxBytes) {
			return;
		}
		// From least recently used to most recently used.
		ready.sort(Comparator.comparingLong(e -> e.getValue().asset.lastUsed()));
		int count = ENTRIES.size();
		for (Map.Entry<String, Entry> victim : ready) {
			if (count <= maxCount && bytes <= maxBytes) {
				break;
			}
			MediaAsset asset = victim.getValue().asset;
			ENTRIES.remove(victim.getKey());
			bytes -= asset.gpuBytes();
			count--;
			asset.close();
		}
	}

	private static void fetch(String id, Source source, Entry entry) {
		try {
			byte[] data = readCached(id, source);
			if (data == null) {
				data = download(id, source);
				writeCached(id, source, data);
			}
			WaveMotesConfig cfg = WaveMotesConfig.get();
			int maxPixels = source.maxPixels() > 0 ? source.maxPixels() : cfg.mediaMaxPixels;
			DecodedMedia decoded = MediaDecoder.decode(data, maxPixels, cfg.mediaMaxFrames,
					cfg.mediaMaxMegapixels);
			entry.pendingUpload = decoded;
		// Throwable and not Exception on purpose: an OutOfMemoryError from the decoder
		// was escaping and leaving the entry PENDING forever, with the grey gap in
		// chat and not one line in the log. Better to mark it and let it show.
		} catch (Throwable e) {
			entry.state = Entry.State.ERROR;
			entry.error = e.getMessage() != null ? e.getMessage() : e.toString();
			// urlOf and not baseUrl()+id: the chat source carries a null base (the
			// config supplies it), so this printed "nullfoto.jpg", with no host, and
			// the diagnostic tiptoed away without writing anything.
			String url = urlOf(id, source);
			if (url != null) {
				NetDiagnostics.report(url, e);
			}
			WaveMotes.LOGGER.warn("[WaveChat] image {} failed: {}", id, e.toString());
		}
	}

	/**
	 * The raw file, from the disk cache or downloaded (and cached). <b>Blocks</b>:
	 * background threads only. Used by {@link AnimatedGlyphs}, which needs the
	 * frames in RAM and not the GPU texture {@link #get} ends in.
	 */
	public static byte[] bytes(String id, Source source) throws Exception {
		if (!SAFE_ID.matcher(id).matches()) {
			throw new IllegalArgumentException("id invalido");
		}
		byte[] data = readCached(id, source);
		if (data == null) {
			data = download(id, source);
			writeCached(id, source, data);
		}
		return data;
	}

	private static byte[] readCached(String id, Source source) {
		try {
			Path p = cacheDir(source).resolve(id);
			if (Files.isRegularFile(p)) {
				return Files.readAllBytes(p);
			}
		} catch (Exception e) {
			WaveMotes.LOGGER.debug("[WaveChat] unreadable disk cache for {}: {}", id, e.toString());
		}
		return null;
	}

	private static void writeCached(String id, Source source, byte[] data) {
		try {
			Path dir = cacheDir(source);
			Files.createDirectories(dir);
			Path dest = dir.resolve(id);
			Path tmp = dest.resolveSibling(id + ".tmp");
			Files.write(tmp, data);
			Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (Exception e) {
			WaveMotes.LOGGER.debug("[WaveChat] could not cache {} on disk: {}", id, e.toString());
		}
	}

	/** Each source caches in its own folder: names cannot collide. */
	private static Path cacheDir(Source source) {
		return CACHE_DIR.resolveSibling(source.dir());
	}

	/**
	 * The URL a file comes from. It is built the same way as in the download and
	 * with the id already validated, so it can be shown to the player: it is all
	 * they have left when the mod could not fetch the image and their browser can.
	 * Returns null if the id is not trustworthy.
	 */
	@Nullable
	public static String urlOf(String id, Source source) {
		if (!SAFE_ID.matcher(id).matches()) {
			return null;
		}
		return base(source) + id + query(source);
	}

	private static String base(Source source) {
		String raw = source.baseUrl() != null ? source.baseUrl()
				: xyz.w4ve.wavemotes.client.hub.Hubs.media();
		return raw.endsWith("/") ? raw : raw + "/";
	}

	/** Fixed query after the file name (a size for Discord avatars); empty for the rest. */
	private static String query(Source source) {
		return source.query() == null ? "" : source.query();
	}

	private static byte[] download(String id, Source source) throws Exception {
		WaveMotesConfig cfg = WaveMotesConfig.get();
		String base = base(source);
		HttpRequest req = HttpRequest.newBuilder(URI.create(base + id + query(source)))
				.header("User-Agent", "WaveChat/" + WaveMotes.MOD_ID)
				.timeout(Duration.ofSeconds(30))
				.GET()
				.build();
		HttpResponse<byte[]> res = WaveHttp.send(req, HttpResponse.BodyHandlers.ofByteArray());
		if (res.statusCode() != 200) {
			throw new IllegalStateException("HTTP " + res.statusCode());
		}
		byte[] body = res.body();
		int limit = Math.max(1, cfg.mediaMaxKb) * 1024;
		if (body.length > limit) {
			throw new IllegalStateException("file of " + (body.length / 1024) + " KB, limit " + cfg.mediaMaxKb + " KB");
		}
		return body;
	}

	/** Empties the RAM/GPU cache (the disk one is cleared separately). */
	public static void clearMemory() {
		for (Entry e : ENTRIES.values()) {
			if (e.asset != null) {
				e.asset.close();
			}
			if (e.pendingUpload != null) {
				e.pendingUpload.close();
			}
		}
		ENTRIES.clear();
	}

	/** Clears the on-disk cache too. Returns how many files went. */
	public static int clearDisk() {
		clearMemory();
		int n = 0;
		for (Path dir : List.of(CACHE_DIR.resolveSibling(CHAT.dir()),
				CACHE_DIR.resolveSibling(EMOTE_DIR), CACHE_DIR.resolveSibling(AVATAR_DIR))) {
			try {
				if (!Files.isDirectory(dir)) {
					continue;
				}
				try (var stream = Files.list(dir)) {
					for (Path p : stream.toList()) {
						if (Files.deleteIfExists(p)) {
							n++;
						}
					}
				}
			} catch (Exception e) {
				WaveMotes.LOGGER.warn("[WaveChat] could not clean {}: {}", dir, e.toString());
			}
		}
		return n;
	}
}
