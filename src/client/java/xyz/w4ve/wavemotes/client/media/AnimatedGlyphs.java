package xyz.w4ve.wavemotes.client.media;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.renderer.texture.AbstractTexture;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveChatScope;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Animated emotes everywhere the font draws them: signs, books, scoreboards,
 * name tags, text displays.
 *
 * <p>An emote is a glyph of a bitmap font: one PNG (the first frame) that
 * Minecraft copies once into the font's texture sheet. Chat gets around that by
 * skipping the glyph and painting the GIF on top ({@link AnimatedEmotes}), but
 * that only works on a screen; a sign lives in the world. So instead of drawing
 * over the glyph we change the glyph itself: when Minecraft copies an emote PNG
 * into the sheet we note where it landed, and every frame we write the GIF frame
 * that is due into that same spot. Whatever draws that glyph, wherever, draws the
 * frame of the moment, and nothing about how text is drawn changes.
 *
 * <p>Only the person with the mod sees it move, and only where WaveChat is
 * active: elsewhere a Private Use Area glyph may be a server's own icon.
 *
 * <p>Four hooks feed this (see the mixins with the same name): the bitmap
 * definition says which PNG belongs to which codepoint, the glyph says which one
 * is being baked, the font texture says which sheet it goes into, and the upload
 * says where. Writing the pixels is the only part that differs by version
 * ({@link GlyphTextureWriter}).
 */
public final class AnimatedGlyphs {
	private AnimatedGlyphs() {}

	/** PNG of a single-glyph bitmap provider -> its codepoint. Weak: a reload drops them. */
	private static final Map<NativeImage, Integer> IMAGES =
			Collections.synchronizedMap(new WeakHashMap<>());

	/** What is being baked right now (between the glyph's bake and the sheet upload). */
	private record Baking(int codepoint, int imageWidth, int imageHeight, int offsetX, int offsetY,
			int width, int height) {}
	private static final ThreadLocal<Baking> BAKING = new ThreadLocal<>();
	private static final ThreadLocal<AbstractTexture> SHEET = new ThreadLocal<>();

	/** A place in a font sheet where an emote glyph lives. */
	private static final class Slot {
		final int codepoint;
		final AbstractTexture sheet;
		final int x, y, width, height, imageWidth, imageHeight, offsetX, offsetY;
		/** Frame currently in the sheet; -1 = the original PNG, untouched. */
		int shown = -1;

		Slot(int codepoint, AbstractTexture sheet, int x, int y, Baking b) {
			this.codepoint = codepoint;
			this.sheet = sheet;
			this.x = x;
			this.y = y;
			this.width = b.width();
			this.height = b.height();
			this.imageWidth = b.imageWidth();
			this.imageHeight = b.imageHeight();
			this.offsetX = b.offsetX();
			this.offsetY = b.offsetY();
		}
	}

	private static final List<Slot> SLOTS = new CopyOnWriteArrayList<>();

	/**
	 * GIF frames in RAM, already scaled to the size of the emote PNG, in a grid
	 * like {@link DecodedMedia}. Keyed by GIF file.
	 */
	private static final class Frames {
		volatile NativeImage atlas;
		int columns;
		int[] ends;
		int loopMs;
		volatile boolean failed;

		int current(long now) {
			if (ends.length <= 1) {
				return 0;
			}
			int t = (int) (now % loopMs);
			for (int i = 0; i < ends.length; i++) {
				if (t < ends[i]) {
					return i;
				}
			}
			return ends.length - 1;
		}
	}

	private static final Map<String, Frames> FRAMES = new ConcurrentHashMap<>();
	private static final ExecutorService DECODER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "WaveChat-glyph-frames");
		t.setDaemon(true);
		return t;
	});

	/**
	 * Chat asks the scope once per line; here it would be once per frame for
	 * nothing, since it only changes when you join or leave a server.
	 */
	private static long scopeCheckedAt;
	private static boolean scopeActive;
	private static boolean warned;

	// ------------------------------------------------------------ hooks

	/**
	 * Whether a bitmap provider's PNG is one of MineWave's emotes: the ones in the
	 * jar (and the server pack) live in {@code font/emote/}, the ones EmoteSync
	 * downloads in {@code font/emote_dyn/}.
	 *
	 * <p>The codepoint alone does not say it. Our emotes start at U+E000, the first
	 * Private Use Area character, which is exactly where every resource pack puts
	 * its own icons. Until 4.9.9 we went by the codepoint, so a pack with a picture
	 * on U+E001 got comeherekid's frames painted over it, stretched to its size
	 * (PyraLeft's redstone pack, 16-nov-2026).
	 */
	public static boolean isEmoteFile(String file) {
		return file != null
				&& (file.startsWith("minecraft:font/emote/") || file.startsWith("minecraft:font/emote_dyn/"));
	}

	/** A bitmap provider finished loading its PNG. Any thread (resource reload). */
	public static void noteImage(NativeImage image, int[][] grid, String file) {
		if (image == null || grid == null || grid.length != 1 || grid[0].length != 1) {
			return;
		}
		if (!isEmoteFile(file)) {
			return;
		}
		int cp = grid[0][0];
		if (Character.getType(cp) == Character.PRIVATE_USE) {
			IMAGES.put(image, cp);
		}
	}

	/** A bitmap glyph is about to be baked into a sheet. */
	public static void beginBake(NativeImage image, int offsetX, int offsetY, int width, int height) {
		Integer cp = image == null ? null : IMAGES.get(image);
		BAKING.set(cp == null ? null
				: new Baking(cp, image.getWidth(), image.getHeight(), offsetX, offsetY, width, height));
	}

	public static void endBake() {
		BAKING.remove();
	}

	public static void enterSheet(AbstractTexture sheet) {
		SHEET.set(sheet);
	}

	public static void exitSheet() {
		SHEET.remove();
	}

	/** The glyph being baked is copied into the sheet at (x, y). */
	public static void uploaded(int x, int y) {
		Baking b = BAKING.get();
		AbstractTexture sheet = SHEET.get();
		if (b == null || sheet == null) {
			return;
		}
		SLOTS.add(new Slot(b.codepoint(), sheet, x, y, b));
	}

	// ------------------------------------------------------------ per frame

	/** Render thread, once per frame, before anything is drawn. */
	public static void tick() {
		if (SLOTS.isEmpty()) {
			return;
		}
		long now = System.currentTimeMillis();
		if (now - scopeCheckedAt > 500) {
			scopeCheckedAt = now;
			boolean active;
			try {
				active = WaveChatScope.active();
			} catch (Throwable t) {
				active = false;
			}
			scopeActive = active && WaveMotesConfig.get().animatedEmotesEnabled;
		}
		boolean on = scopeActive;
		for (Slot slot : SLOTS) {
			if (!GlyphTextureWriter.alive(slot.sheet)) {
				// The font was reloaded and this sheet closed: the glyph will be baked
				// again into a new one, and that one gets its own slot.
				SLOTS.remove(slot);
				continue;
			}
			if (!on && slot.shown < 0) {
				continue;
			}
			String gif = AnimatedEmotes.gifOf(slot.codepoint);
			if (gif == null) {
				continue;
			}
			Frames frames = framesFor(gif, slot, on);
			NativeImage atlas = frames == null ? null : frames.atlas;
			if (atlas == null) {
				continue;
			}
			// Turned off (or left the server): put a still frame back and stay still.
			int frame = on ? frames.current(now) : 0;
			if (frame == slot.shown) {
				continue;
			}
			int srcX = (frame % frames.columns) * slot.imageWidth + slot.offsetX;
			int srcY = (frame / frames.columns) * slot.imageHeight + slot.offsetY;
			try {
				GlyphTextureWriter.write(slot.sheet, atlas, srcX, srcY, slot.x, slot.y,
						slot.width, slot.height);
				slot.shown = on ? frame : -1;
			} catch (Throwable t) {
				SLOTS.remove(slot);
				if (!warned) {
					warned = true;
					WaveMotes.LOGGER.warn("[WaveChat] could not animate an emote glyph: {}", t.toString());
				}
			}
		}
	}

	private static Frames framesFor(String gif, Slot slot, boolean load) {
		String key = gif + "@" + slot.imageWidth + "x" + slot.imageHeight;
		Frames f = FRAMES.get(key);
		if (f != null || !load) {
			return f == null || f.failed ? null : f;
		}
		Frames fresh = new Frames();
		if (FRAMES.putIfAbsent(key, fresh) != null) {
			return null;
		}
		MediaStore.Source source = AnimatedEmotes.emoteSource();
		int w = slot.imageWidth;
		int h = slot.imageHeight;
		DECODER.submit(() -> decode(fresh, gif, source, w, h));
		return null;
	}

	/** Background thread: GIF -> frames the size of the PNG they replace. */
	private static void decode(Frames into, String gif, MediaStore.Source source, int w, int h) {
		WaveMotesConfig cfg = WaveMotesConfig.get();
		try (DecodedMedia media = MediaDecoder.decode(MediaStore.bytes(gif, source),
				Math.max(w, h), cfg.mediaMaxFrames, cfg.mediaMaxMegapixels)) {
			int count = media.frameCount();
			int columns = Math.max(1, (int) Math.ceil(Math.sqrt(count)));
			int rows = (count + columns - 1) / columns;
			NativeImage atlas = new NativeImage(columns * w, rows * h, true);
			NativeImage src = media.atlas();
			int fw = media.frameWidth();
			int fh = media.frameHeight();
			// Nearest neighbour, stretched to the PNG: the PNG IS the first frame, so
			// both should measure the same and this is a copy. When they do not (a GIF
			// re-exported bigger), it still covers exactly the glyph's area.
			for (int i = 0; i < count; i++) {
				int sx0 = (i % media.columns()) * fw;
				int sy0 = (i / media.columns()) * fh;
				int dx0 = (i % columns) * w;
				int dy0 = (i / columns) * h;
				for (int y = 0; y < h; y++) {
					int sy = sy0 + Math.min(fh - 1, y * fh / h);
					for (int x = 0; x < w; x++) {
						int sx = sx0 + Math.min(fw - 1, x * fw / w);
						atlas.setPixelRGBA(dx0 + x, dy0 + y, src.getPixelRGBA(sx, sy));
					}
				}
			}
			int[] ends = new int[count];
			int acc = 0;
			for (int i = 0; i < count; i++) {
				acc += Math.max(20, media.delaysMs()[i]);
				ends[i] = acc;
			}
			into.columns = columns;
			into.ends = ends;
			into.loopMs = Math.max(1, acc);
			into.atlas = atlas;
		} catch (Throwable t) {
			into.failed = true;
			WaveMotes.LOGGER.warn("[WaveChat] emote {} will not move on signs: {}", gif, t.toString());
		}
	}

	/** For diagnostics: how many glyph slots are being animated. */
	public static int slots() {
		return SLOTS.size();
	}
}
