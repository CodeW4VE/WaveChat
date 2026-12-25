package xyz.w4ve.wavemotes.client.music;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import xyz.w4ve.wavemotes.WaveMotes;
import xyz.w4ve.wavemotes.client.WaveHttp;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The album cover, cut into a circle so it can sit on a vinyl.
 *
 * <p>A square cover floating over the HUD looks like a sticker somebody put on
 * the screen. Cut round and spinning in the middle of a record it reads as part
 * of the game, and you still know exactly what is playing.
 *
 * <p>The cut is done on the pixels, before the texture goes to the GPU: alpha to
 * zero outside the circle and a one pixel fade on the rim so the edge is not a
 * staircase. No shader, no stencil, nothing to maintain when Mojang moves the
 * rendering around again.
 *
 * <p>Decoding uses STB, like every other image in this mod. {@code NativeImage
 * .read} only understands PNG and copies through a 64 KB stack: any real cover
 * blows it up.
 */
public final class AlbumArt {
	private AlbumArt() {}

	/** Covers are drawn small; more than this is memory for nothing. */
	public static final int SIZE = 128;

	private static final Map<String, ResourceLocation> READY = new ConcurrentHashMap<>();
	private static final Map<String, Boolean> FAILED = new ConcurrentHashMap<>();
	private static final Map<String, Boolean> ASKED = new ConcurrentHashMap<>();
	/** Downloaded and waiting for a frame to be uploaded in. */
	private static final Map<String, byte[]> PENDING = new ConcurrentHashMap<>();

	/**
	 * The texture for a cover, or null while it is not there yet.
	 *
	 * <p>Must be called from the render thread: uploading a texture is a GL call.
	 * The bytes are expected to be in hand already (downloaded elsewhere), so this
	 * only decodes, cuts and uploads.
	 */
	public static ResourceLocation get(String key) {
		return READY.get(key);
	}

	public static boolean failed(String key) {
		return FAILED.containsKey(key);
	}

	/** True if it is worth handing bytes over for this key. */
	public static boolean needs(String key) {
		return !READY.containsKey(key) && !FAILED.containsKey(key);
	}

	/**
	 * Cuts and uploads a cover. Call on the render thread.
	 *
	 * @return the texture, or null if the image could not be read
	 */
	public static ResourceLocation upload(String key, byte[] image) {
		return upload(key, image, !SQUARE.containsKey(key));
	}

	/**
	 * @param circle true to cut it round for the record, false to leave it square
	 *
	 * <p>Both shapes exist because both are right in their own place. On the
	 * spinning record a square would be a sticker somebody stuck on a vinyl; in a
	 * list of albums, a circle would be a record where a sleeve belongs.
	 */
	public static ResourceLocation upload(String key, byte[] image, boolean circle) {
		ResourceLocation known = READY.get(key);
		if (known != null) {
			return known;
		}
		try {
			NativeImage round = round(image, circle);
			DynamicTexture texture = new DynamicTexture(round);
			ResourceLocation id = ResourceLocation.fromNamespaceAndPath("wavemotes",
					"album/" + Integer.toHexString(key.hashCode()));
			Minecraft.getInstance().getTextureManager().register(id, texture);
			READY.put(key, id);
			return id;
		} catch (Throwable e) {
			// A cover that cannot be read is not worth a crash: the record still spins
			// with its vanilla label and the song title is right there next to it.
			FAILED.put(key, Boolean.TRUE);
			WaveMotes.LOGGER.warn("[WaveChat] could not read the cover {}: {}", key, e.toString());
			return null;
		}
	}

	/** Square crop from the middle, scaled, and everything outside the circle cleared. */
	private static NativeImage round(byte[] data, boolean circle) throws IOException {
		ByteBuffer raw = MemoryUtil.memAlloc(data.length);
		ByteBuffer pixels = null;
		try {
			raw.put(data).flip();
			int srcW;
			int srcH;
			try (MemoryStack stack = MemoryStack.stackPush()) {
				IntBuffer w = stack.mallocInt(1);
				IntBuffer h = stack.mallocInt(1);
				IntBuffer comp = stack.mallocInt(1);
				pixels = STBImage.stbi_load_from_memory(raw, w, h, comp, 4);
				if (pixels == null) {
					throw new IOException("STB could not read it: " + STBImage.stbi_failure_reason());
				}
				srcW = w.get(0);
				srcH = h.get(0);
			}
			// A YouTube thumbnail is 16:9 and the cover lives in the middle of it.
			int side = Math.min(srcW, srcH);
			int offsetX = (srcW - side) / 2;
			int offsetY = (srcH - side) / 2;

			NativeImage out = new NativeImage(NativeImage.Format.RGBA, SIZE, SIZE, false);
			double radius = SIZE / 2.0;
			for (int y = 0; y < SIZE; y++) {
				for (int x = 0; x < SIZE; x++) {
					int sx = offsetX + x * side / SIZE;
					int sy = offsetY + y * side / SIZE;
					int abgr = pixels.getInt((sy * srcW + sx) * 4);
					int alpha = (abgr >>> 24) & 0xFF;
					if (circle) {
						double dx = x + 0.5 - radius;
						double dy = y + 0.5 - radius;
						double distance = Math.sqrt(dx * dx + dy * dy);
						// One pixel of fade on the rim: without it the circle is a
						// staircase.
						double edge = Math.max(0.0, Math.min(1.0, radius - distance));
						alpha = (int) Math.round(alpha * edge);
					}
					out.setPixelRGBA(x, y, (abgr & 0x00FFFFFF) | (alpha << 24));
				}
			}
			return out;
		} finally {
			if (pixels != null) {
				STBImage.stbi_image_free(pixels);
			}
			MemoryUtil.memFree(raw);
		}
	}

	/**
	 * Asks for a cover. Safe to call every frame: the work happens once, off the
	 * render thread, and the bytes wait in {@link #PENDING} until {@link #pump()}
	 * uploads them where GL calls are allowed.
	 *
	 * @param key an http(s) address, or a path on this machine for local testing
	 */
	/**
	 * Draws a cover, whole, at whatever size is asked for.
	 *
	 * <p>Every cover in the mod goes through here, and that is the point: the
	 * blit signature has been changed twice by Mojang since 1.21, so five call
	 * sites would be five things to port to every version. One is one.
	 */
	public static void draw(net.minecraft.client.gui.GuiGraphics graphics,
			ResourceLocation texture, int x, int y, int width, int height) {
		graphics.blit(texture, x, y, width, height, 0F, 0F, SIZE, SIZE, SIZE, SIZE);
	}

	/** Asks for a cover that should stay square, like a sleeve in a list. */
	public static void requestSquare(String key) {
		SQUARE.put(key, Boolean.TRUE);
		request(key);
	}

	/** Keys that are sleeves rather than labels on a spinning record. */
	private static final Map<String, Boolean> SQUARE = new ConcurrentHashMap<>();

	public static void request(String key) {
		if (key == null || key.isEmpty() || !needs(key) || PENDING.containsKey(key)
				|| ASKED.putIfAbsent(key, Boolean.TRUE) != null) {
			return;
		}
		Thread worker = new Thread(() -> {
			try {
				PENDING.put(key, read(key));
			} catch (Exception e) {
				FAILED.put(key, Boolean.TRUE);
				WaveMotes.LOGGER.warn("[WaveChat] could not fetch the cover {}: {}", key, e.toString());
			}
		}, "WaveChat-Cover");
		worker.setDaemon(true);
		worker.start();
	}

	/** Uploads whatever arrived. Call from the render thread, once a frame. */
	public static void pump() {
		if (PENDING.isEmpty()) {
			return;
		}
		for (Map.Entry<String, byte[]> entry : Map.copyOf(PENDING).entrySet()) {
			PENDING.remove(entry.getKey());
			upload(entry.getKey(), entry.getValue());
		}
	}

	private static byte[] read(String key) throws Exception {
		if (key.startsWith("http://") || key.startsWith("https://")) {
			HttpRequest request = HttpRequest.newBuilder(URI.create(key))
					.timeout(Duration.ofSeconds(20)).GET().build();
			HttpResponse<byte[]> response =
					WaveHttp.sendFollowing(request, HttpResponse.BodyHandlers.ofByteArray());
			if (response.statusCode() / 100 != 2) {
				throw new IOException("HTTP " + response.statusCode());
			}
			return response.body();
		}
		return Files.readAllBytes(Path.of(key));
	}

	/** Drops everything. Only for reloads; textures are freed by the manager. */
	public static void clear() {
		READY.clear();
		FAILED.clear();
		ASKED.clear();
		PENDING.clear();
	}
}
