package xyz.w4ve.wavemotes.client.media;

import com.mojang.blaze3d.platform.NativeImage;

/**
 * Result of decoding an image or a GIF.
 *
 * <p>Every frame lives in an <b>atlas</b> (a single {@link NativeImage} with the
 * frames in a grid). That way the GPU gets one texture and one only, and
 * animating is moving the UVs: there is no per-frame upload and no
 * {@code NativeImage[]} hanging around in native memory while the GIF plays.
 *
 * <p>It is built on a background thread (it never touches GL); turning it into
 * a texture is done by {@link MediaAsset#upload}, already on the render thread.
 */
public record DecodedMedia(
		NativeImage atlas,
		int frameWidth,
		int frameHeight,
		int frameCount,
		/** Frames per atlas row. */
		int columns,
		/** Duracion de cada cuadro en ms (largo = frameCount). */
		int[] delaysMs
) implements AutoCloseable {

	public boolean animated() {
		return frameCount > 1;
	}

	public int totalDurationMs() {
		int total = 0;
		for (int d : delaysMs) {
			total += d;
		}
		return total;
	}

	@Override
	public void close() {
		atlas.close();
	}
}
