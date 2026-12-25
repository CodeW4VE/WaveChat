package xyz.w4ve.wavemotes.client.media;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;

import net.minecraft.client.renderer.texture.AbstractTexture;

/**
 * Writes a GIF frame into a font sheet (1.21.10).
 *
 * <p>From 1.21.5 textures are GpuTexture objects and pixels go through the
 * device's command encoder: the same call BitmapProvider uses to copy a glyph
 * into its sheet. The 1.21 version lives in src/ and binds the GL texture instead.
 */
public final class GlyphTextureWriter {
	private GlyphTextureWriter() {}

	/** Whether the sheet still exists: a reload closes it (and may drop it). */
	public static boolean alive(AbstractTexture sheet) {
		try {
			GpuTexture texture = sheet.getTexture();
			return texture != null && !texture.isClosed();
		} catch (IllegalStateException gone) {
			return false;
		}
	}

	public static void write(AbstractTexture sheet, NativeImage frames, int srcX, int srcY,
			int dstX, int dstY, int width, int height) {
		RenderSystem.getDevice().createCommandEncoder().writeToTexture(sheet.getTexture(), frames,
				0, 0, dstX, dstY, width, height, srcX, srcY);
	}
}
