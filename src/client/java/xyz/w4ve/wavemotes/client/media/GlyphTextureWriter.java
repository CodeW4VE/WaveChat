package xyz.w4ve.wavemotes.client.media;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.renderer.texture.AbstractTexture;

import xyz.w4ve.wavemotes.client.mixin.AbstractTextureAccessor;

/**
 * Writes a GIF frame into a font sheet: the only part of {@link AnimatedGlyphs}
 * that depends on the version, because it is the way pixels reach the GPU.
 *
 * <p>This one is 1.21 (and 1.21.4 through a rename in tools/multiversion.py):
 * the same call Minecraft uses to copy a bitmap glyph into its sheet. 1.21.10
 * has its own copy in variants/, with the GPU device.
 */
public final class GlyphTextureWriter {
	private GlyphTextureWriter() {}

	/**
	 * Whether the sheet still exists. A closed texture gives its id back (-1); we
	 * do not call getId(), which would quietly create a new, empty one.
	 */
	public static boolean alive(AbstractTexture sheet) {
		return ((AbstractTextureAccessor) sheet).wavemotes$id() != -1;
	}

	public static void write(AbstractTexture sheet, NativeImage frames, int srcX, int srcY,
			int dstX, int dstY, int width, int height) {
		sheet.bind();
		frames.upload(0, dstX, dstY, srcX, srcY, width, height, false, false);
	}
}
