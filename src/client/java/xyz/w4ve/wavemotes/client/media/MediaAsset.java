package xyz.w4ve.wavemotes.client.media;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import xyz.w4ve.wavemotes.WaveMotes;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * An image already uploaded to the GPU and ready to draw.
 *
 * <p>The GIF frames live in a grid atlas inside a single texture: animating is
 * picking the cell, not re-uploading pixels. Once the atlas is uploaded we
 * release the {@link com.mojang.blaze3d.platform.NativeImage}, so a playing GIF
 * costs no native memory.
 */
public final class MediaAsset implements AutoCloseable {
	private static final AtomicInteger SEQ = new AtomicInteger();

	private final ResourceLocation textureId;
	private final DynamicTexture texture;
	private final int frameWidth;
	private final int frameHeight;
	private final int frameCount;
	private final int columns;
	private final int atlasWidth;
	private final int atlasHeight;
	/** Accumulated instant (ms) at which each frame ends. */
	private final int[] frameEnds;
	private final int loopMs;

	private final long createdAt = System.currentTimeMillis();
	private long lastUsed = System.currentTimeMillis();
	private boolean closed;
	private boolean blurred;

	private MediaAsset(ResourceLocation textureId, DynamicTexture texture, DecodedMedia media) {
		this.textureId = textureId;
		this.texture = texture;
		this.frameWidth = media.frameWidth();
		this.frameHeight = media.frameHeight();
		this.frameCount = media.frameCount();
		this.columns = media.columns();
		this.atlasWidth = media.atlas().getWidth();
		this.atlasHeight = media.atlas().getHeight();

		this.frameEnds = new int[frameCount];
		int acc = 0;
		for (int i = 0; i < frameCount; i++) {
			acc += Math.max(1, media.delaysMs()[i]);
			this.frameEnds[i] = acc;
		}
		this.loopMs = Math.max(1, acc);
	}

	/**
	 * Uploads the atlas to the GPU. <b>Render thread only.</b> It consumes the
	 * {@link DecodedMedia}: the native image is released by the time it returns.
	 */
	public static MediaAsset upload(DecodedMedia media) {
		DynamicTexture tex = new DynamicTexture(media.atlas());
		ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
				WaveMotes.MOD_ID, "media/" + SEQ.incrementAndGet());
		Minecraft.getInstance().getTextureManager().register(id, tex);
		MediaAsset asset = new MediaAsset(id, tex, media);
		// DynamicTexture already uploaded the pixels in its constructor; we keep
		// only the GPU texture and drop the copy in native RAM.
		// (setPixels closes the previous image, so there is no need to close it apart.)
		tex.setPixels(null);
		return asset;
	}

	public ResourceLocation textureId() {
		return textureId;
	}

	/**
	 * Texture filtering. Sharp (nearest) at natural size or smaller; smoothed
	 * (linear) only when it is blown up a lot, otherwise you see bricks.
	 */
	public void setBlur(boolean blur) {
		if (blur != blurred) {
			blurred = blur;
			texture.setFilter(blur, false);
		}
	}

	/**
	 * Half a pixel of margin in the UVs. With linear filtering and several frames
	 * in the same atlas, sampling the edge would eat a piece of the neighbouring frame.
	 */
	public float uvInsetX() {
		return blurred && frameCount > 1 ? 0.5F / atlasWidth : 0.0F;
	}

	public float uvInsetY() {
		return blurred && frameCount > 1 ? 0.5F / atlasHeight : 0.0F;
	}

	public int frameWidth() {
		return frameWidth;
	}

	public int frameHeight() {
		return frameHeight;
	}

	public int atlasWidth() {
		return atlasWidth;
	}

	public int atlasHeight() {
		return atlasHeight;
	}

	/** What it takes up on the GPU (RGBA, no mipmaps). */
	public long gpuBytes() {
		return (long) atlasWidth * atlasHeight * 4L;
	}

	public boolean animated() {
		return frameCount > 1;
	}

	public long lastUsed() {
		return lastUsed;
	}

	public void touch() {
		this.lastUsed = System.currentTimeMillis();
	}

	/** Top left corner (in texture pixels) of the frame due right now. */
	public int currentU() {
		return (currentFrame() % columns) * frameWidth;
	}

	public int currentV() {
		return (currentFrame() / columns) * frameHeight;
	}

	private int currentFrame() {
		if (frameCount <= 1) {
			return 0;
		}
		int t = (int) ((System.currentTimeMillis() - createdAt) % loopMs);
		for (int i = 0; i < frameCount; i++) {
			if (t < frameEnds[i]) {
				return i;
			}
		}
		return frameCount - 1;
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			mc.getTextureManager().release(textureId);
			// With the pixels already dropped, DynamicTexture.close() goes down the
			// branch that does NOT free the GL id: it has to be released by hand or
			// the texture leaks.
			texture.releaseId();
		});
	}
}
