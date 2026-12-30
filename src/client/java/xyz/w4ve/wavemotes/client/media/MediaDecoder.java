package xyz.w4ve.wavemotes.client.media;

import com.mojang.blaze3d.platform.NativeImage;

import org.lwjgl.PointerBuffer;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;

/**
 * Decodes the bytes of an image into a {@link DecodedMedia}.
 *
 * <p>Everything through STB, which already ships with LWJGL: no new dependency
 * needed. Animated GIFs with {@code stbi_load_gif_from_memory}, which returns
 * the frames already composed (disposal resolved), and still images (PNG, JPEG,
 * BMP, TGA) with {@code stbi_load_from_memory}. {@link NativeImage#read} is no
 * good here: it only understands PNG and on top of that goes through the 64 KB
 * MemoryStack.
 *
 * <p>Runs on a background thread: none of this touches OpenGL.
 */
public final class MediaDecoder {
	private MediaDecoder() {}

	/** Maximum side of the atlas texture. 8192 is safe on any modern GPU. */
	private static final int MAX_ATLAS_SIDE = 8192;
	/** Smallest frame below which scaling down further is not worth it. */
	private static final int MIN_DIM = 1;

	/**
	 * @param maxDim        maximum side of a frame
	 * @param maxFrames     maximum frames of a GIF
	 * @param maxMegapixels budget for ALL the frames together. A long GIF is
	 * scaled down instead of losing frames: 480x360 by 60
	 * frames is 10 megapixels, that is, 41 MB of texture.
	 */
	public static DecodedMedia decode(byte[] data, int maxDim, int maxFrames, double maxMegapixels)
			throws IOException {
		if (data == null || data.length < 8) {
			throw new IOException("empty or truncated file");
		}
		if (isGif(data)) {
			return decodeGif(dropStrayZeros(data), maxDim, maxFrames, maxMegapixels);
		}
		return decodeStill(data,maxDim,maxMegapixels);
	}

	private static boolean isGif(byte[] d) {
		return d.length > 6 && d[0] == 'G' && d[1] == 'I' && d[2] == 'F' && d[3] == '8';
	}

	// ---------------------------------------------------------------- estaticas

	/**
	 * No {@code NativeImage.read}: it only understands PNG (it validates the
	 * signature and throws "Bad PNG Signature" with a JPEG) and on top of that it
	 * copies the bytes into the LWJGL MemoryStack, which is 64 KB, so any real
	 * photo blows it up with an OutOfMemoryError. STB reads PNG, JPEG, BMP and TGA,
	 * and it is the same path the GIFs right next door already use.
	 */
	private static DecodedMedia decodeStill(byte[] data,int maxDim,double maxMegapixels)throws IOException {
        if(!Double.isFinite(maxMegapixels)||maxMegapixels<=0)throw new IOException("invalid image memory budget");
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
				if(!STBImage.stbi_info_from_memory(raw,w,h,comp))throw new IOException("invalid image header");
                if((long)w.get(0)*h.get(0)>64_000_000L)throw new IOException("image exceeds 64 megapixels");
				pixels = STBImage.stbi_load_from_memory(raw, w, h, comp, 4);
				if (pixels == null) {
					throw new IOException("STB could not read the image: " + STBImage.stbi_failure_reason());
				}
				srcW = w.get(0);
				srcH = h.get(0);
			}
			double factor=Math.min(1,Math.min(Math.min((double)maxDim/srcW,(double)maxDim/srcH),Math.sqrt(maxMegapixels*1_000_000/((double)srcW*srcH))));
			int fw = Math.max(MIN_DIM, (int) Math.floor(srcW * factor));
			int fh = Math.max(MIN_DIM, (int) Math.floor(srcH * factor));
			NativeImage img = new NativeImage(NativeImage.Format.RGBA, fw, fh, false);
			copyFrame(pixels, srcW, srcH, 0, img, 0, 0, fw, fh);
			return new DecodedMedia(img, fw, fh, 1, 1, new int[]{0});
		} finally {
			if (pixels != null) {
				STBImage.stbi_image_free(pixels);
			}
			MemoryUtil.memFree(raw);
		}
	}

	// --------------------------------------------------------------------- GIF

	/**
	 * Removes stray zero bytes between the blocks of a GIF. Browsers skip them, but
	 * STB rejects the whole file as "Corrupt GIF" (Pillow, which the
	 * bridge converts with, can leave one right after the palette). Anything else odd is left as it came, for STB
	 * to judge.
	 */
	static byte[] dropStrayZeros(byte[] d) {
		if (d.length < 14) {
			return d;
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream(d.length);
		boolean dropped = false;
		try {
			int i = 13 + paletteBytes(d[10]);
			out.write(d, 0, i);
			while (i < d.length) {
				int kind = d[i] & 0xFF;
				if (kind == 0x00) {
					dropped = true;
					i++;
					continue;
				}
				if (kind == 0x3B) {
					break;
				}
				int next;
				if (kind == 0x21) {
					next = skipSubBlocks(d, i + 2);
				} else if (kind == 0x2C) {
					next = skipSubBlocks(d, i + 11 + paletteBytes(d[i + 9]));
				} else {
					return d;
				}
				out.write(d, i, next - i);
				i = next;
			}
		} catch (IndexOutOfBoundsException truncated) {
			return d;
		}
		if (!dropped) {
			return d;
		}
		out.write(0x3B);
		return out.toByteArray();
	}

	/** Size of the colour table a GIF flags byte announces; 0 if there is none. */
	private static int paletteBytes(byte flags) {
		return (flags & 0x80) != 0 ? 3 * (2 << (flags & 7)) : 0;
	}

	/** Index right after the chain of sub-blocks that starts at {@code i}. */
	private static int skipSubBlocks(byte[] d, int i) {
		while (d[i] != 0) {
			i += (d[i] & 0xFF) + 1;
		}
		return i + 1;
	}

	private static DecodedMedia decodeGif(byte[] data, int maxDim, int maxFrames, double maxMegapixels)
			throws IOException {
		ByteBuffer raw = MemoryUtil.memAlloc(data.length);
		ByteBuffer pixels = null;
		try {
			raw.put(data).flip();
			int srcW;
			int srcH;
			int count;
			int[] delays;
			try (MemoryStack stack = MemoryStack.stackPush()) {
				IntBuffer w = stack.mallocInt(1);
				IntBuffer h = stack.mallocInt(1);
				IntBuffer z = stack.mallocInt(1);
				IntBuffer comp = stack.mallocInt(1);
				PointerBuffer delayPtr = stack.mallocPointer(1);

				pixels = STBImage.stbi_load_gif_from_memory(raw, delayPtr, w, h, z, comp, 4);
				if (pixels == null) {
					throw new IOException("STB could not read the GIF: " + STBImage.stbi_failure_reason());
				}
				srcW = w.get(0);
				srcH = h.get(0);
				count = Math.max(1, z.get(0));

				IntBuffer delayBuf = delayPtr.getIntBuffer(0, count);
				delays = new int[count];
				for (int i = 0; i < count; i++) {
					int d = delayBuf.get(i);
					// GIFs with a delay of 0 or absurdly short get normalised to 100 ms,
					// which is what browsers do.
					delays[i] = (d <= 10) ? 100 : d;
				}
			}

			int frames = Math.min(count, Math.max(1, maxFrames));
			double factor = Math.min(1.0, Math.min((double) maxDim / srcW, (double) maxDim / srcH));
			// Note: when there are too many frames we do NOT cut the end (that leaves
			// the GIF half-told and the jump on restart is obvious). They are spread
			// out and each one inherits the duration of the ones it skips, so the
			// loop lasts the same.
			// Pixel budget: we prefer a smaller but complete GIF over a big one with
			// frames missing.
			double budget = Math.max(0.25, maxMegapixels) * 1_000_000.0;
			double total = (double) srcW * srcH * frames * factor * factor;
			if (total > budget) {
				factor *= Math.sqrt(budget / total);
			}
			int fw = Math.max(MIN_DIM, (int) Math.floor(srcW * factor));
			int fh = Math.max(MIN_DIM, (int) Math.floor(srcH * factor));

			// Grid as square as possible: it leaves fewer holes than one long row,
			// that is, less wasted texture.
			int columns = gridColumns(frames, fw, fh);
			int rows = (frames + columns - 1) / columns;
			while (rows * fh > MAX_ATLAS_SIDE && frames > 1) {
				frames--;
				columns = gridColumns(frames, fw, fh);
				rows = (frames + columns - 1) / columns;
			}

			int[] pick = new int[frames];
			int[] used = new int[frames];
			for (int i = 0; i < frames; i++) {
				pick[i] = (int) ((long) i * count / frames);
			}
			for (int i = 0; i < frames; i++) {
				int end = (i + 1 < frames) ? pick[i + 1] : count;
				int d = 0;
				for (int k = pick[i]; k < end; k++) {
					d += delays[k];
				}
				used[i] = Math.max(1, d);
			}

			NativeImage atlas = new NativeImage(NativeImage.Format.RGBA, columns * fw, rows * fh, false);
			for (int f = 0; f < frames; f++) {
				int ox = (f % columns) * fw;
				int oy = (f / columns) * fh;
				copyFrame(pixels, srcW, srcH, pick[f], atlas, ox, oy, fw, fh);
			}

			return new DecodedMedia(atlas, fw, fh, frames, columns, used);
		} finally {
			if (pixels != null) {
				STBImage.stbi_image_free(pixels);
			}
			MemoryUtil.memFree(raw);
		}
	}

	/** Atlas columns: close to a square, without going over the maximum side. */
	private static int gridColumns(int frames, int fw, int fh) {
		int maxCols = Math.max(1, MAX_ATLAS_SIDE / Math.max(1, fw));
		int cols = Math.min(Math.min(frames, maxCols), (int) Math.ceil(Math.sqrt(frames)));
		// If it does not fit in height, we widen it as far as we can.
		while (cols < maxCols && ((frames + cols - 1) / cols) * fh > MAX_ATLAS_SIDE) {
			cols++;
		}
		return Math.max(1, cols);
	}

	/**
	 * Copies frame {@code frame} from the STB buffer into the atlas, scaling if
	 * needed. STB hands over RGBA in bytes; read little-endian that is already the
	 * {@code 0xAABBGGRR} that {@link NativeImage#setPixelRGBA} expects.
	 */
	private static void copyFrame(ByteBuffer pixels, int srcW, int srcH, int frame,
			NativeImage atlas, int ox, int oy, int fw, int fh) {
		long frameOffset = (long) frame * srcW * srcH * 4L;
		boolean scaling = (fw != srcW || fh != srcH);
		for (int y = 0; y < fh; y++) {
			for (int x = 0; x < fw; x++) {
				int argb;
				if (scaling) {
					argb = boxSampleBuffer(pixels, frameOffset, srcW, srcH, x, y, fw, fh);
				} else {
					argb = pixels.getInt((int) (frameOffset + ((long) y * srcW + x) * 4L));
				}
				atlas.setPixelRGBA(ox + x, oy + y, argb);
			}
		}
	}

	private static int boxSampleBuffer(ByteBuffer pixels, long base, int sw, int sh,
			int dx, int dy, int dw, int dh) {
		int x0 = dx * sw / dw;
		int x1 = Math.max(x0 + 1, (dx + 1) * sw / dw);
		int y0 = dy * sh / dh;
		int y1 = Math.max(y0 + 1, (dy + 1) * sh / dh);
		long r = 0;
		long g = 0;
		long b = 0;
		long a = 0;
		int n = 0;
		for (int y = y0; y < y1 && y < sh; y++) {
			for (int x = x0; x < x1 && x < sw; x++) {
				int p = pixels.getInt((int) (base + ((long) y * sw + x) * 4L));
				int alpha=(p>>>24)&255;
                r+=(long)(p&255)*alpha;g+=(long)((p>>>8)&255)*alpha;b+=(long)((p>>>16)&255)*alpha;a+=alpha;
				n++;
			}
		}
		if (n == 0) {
			return pixels.getInt((int) (base + ((long) Math.min(y0, sh - 1) * sw + Math.min(x0, sw - 1)) * 4L));
		}
		if(a==0)return 0;
        return (int)(r/a)|((int)(g/a)<<8)|((int)(b/a)<<16)|((int)(a/n)<<24);
	}
}
