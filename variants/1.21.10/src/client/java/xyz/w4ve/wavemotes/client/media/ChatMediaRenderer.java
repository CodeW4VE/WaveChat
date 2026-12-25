package xyz.w4ve.wavemotes.client.media;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import xyz.w4ve.wavemotes.client.mixin.GuiGraphicsInvoker;

/**
 * Draws the image slice belonging to one chat line.
 *
 * <p>1.21.9+ version: immediate mode is gone, so instead of building the quad
 * with a {@code BufferBuilder} we queue a blit with the UVs already normalised
 * (see {@link GuiGraphicsInvoker}). The low road is still needed rather than
 * {@code GuiGraphics.blit} because the slices fall between pixels and we need
 * alpha to follow the chat fade.
 */
public final class ChatMediaRenderer {
	private ChatMediaRenderer() {}

	/**
	 * @param sliceTop top edge of the line, in chat coordinates
	 * @param alpha    line opacity (chat fades out over time)
	 */
	public static void draw(GuiGraphics graphics, ChatMedia.Marker marker, int x, int sliceTop,
			int lineHeight, float alpha) {
		MediaStore.Entry entry = MediaStore.get(marker.id());
		int sliceH = Math.min(lineHeight, marker.height() - marker.line() * lineHeight);
		if (sliceH <= 0) {
			return;
		}
		if (ChatMedia.covered(marker)) {
			// Still fetched (the line above), so it opens at once when clicked.
			ChatSpoilerCover.draw(graphics, marker, x, sliceTop, sliceH, alpha);
			return;
		}
		if (entry.state() != MediaStore.Entry.State.READY || entry.asset() == null) {
			drawPlaceholder(graphics, marker, x, sliceTop, sliceH,
					entry.state() == MediaStore.Entry.State.ERROR, alpha);
			return;
		}

		MediaAsset asset = entry.asset();
		// In chat it is nearly always scaled down: there the smoothing looks
		// better than the nearest staircase. We add no margin on Y only, because
		// the slices are continuous with each other and a margin would leave a seam.
		asset.setBlur(marker.width() < asset.frameWidth());
		int y0 = marker.line() * lineHeight;
		int y1 = y0 + sliceH;

		float insetX = asset.uvInsetX();
		float texU0 = asset.currentU() / (float) asset.atlasWidth() + insetX;
		float texU1 = (asset.currentU() + asset.frameWidth()) / (float) asset.atlasWidth() - insetX;
		float scaleY = asset.frameHeight() / (float) marker.height();
		float texV0 = (asset.currentV() + y0 * scaleY) / asset.atlasHeight();
		float texV1 = (asset.currentV() + y1 * scaleY) / asset.atlasHeight();

		quad(graphics, asset.textureId(), x, sliceTop, marker.width(), sliceH,
				texU0, texV0, texU1, texV1, alpha);
	}

	/** Draws the whole image (the fullscreen viewer). */
	public static void drawWhole(GuiGraphics graphics, MediaAsset asset, int x, int y, int w, int h, float alpha) {
		drawWhole(graphics, asset, x, y, w, h, alpha, false);
	}

	/**
	 * Draws a whole texture and, if asked for, the Minecraft text shadow.
	 * The shadow keeps the chat alpha and darkens RGB to a quarter.
	 */
	public static void drawWhole(GuiGraphics graphics, MediaAsset asset, int x, int y,
			int w, int h, float alpha, boolean textShadow) {
		float insetX = asset.uvInsetX();
		float insetY = asset.uvInsetY();
		float u0 = asset.currentU() / (float) asset.atlasWidth() + insetX;
		float u1 = (asset.currentU() + asset.frameWidth()) / (float) asset.atlasWidth() - insetX;
		float v0 = asset.currentV() / (float) asset.atlasHeight() + insetY;
		float v1 = (asset.currentV() + asset.frameHeight()) / (float) asset.atlasHeight() - insetY;
		if (textShadow) {
			quad(graphics, asset.textureId(), x + 1, y + 1, w, h,
					u0, v0, u1, v1, alpha, 0.25F);
		}
		quad(graphics, asset.textureId(), x, y, w, h, u0, v0, u1, v1, alpha, 1.0F);
	}

	private static void quad(GuiGraphics graphics, ResourceLocation texture,
			int x, int y, int w, int h, float u0, float v0, float u1, float v1, float alpha) {
		quad(graphics, texture, x, y, w, h, u0, v0, u1, v1, alpha, 1.0F);
	}

	private static void quad(GuiGraphics graphics, ResourceLocation texture,
			int x, int y, int w, int h, float u0, float v0, float u1, float v1,
			float alpha, float brightness) {
		AbstractTexture tex = Minecraft.getInstance().getTextureManager().getTexture(texture);
		if (tex == null) {
			return;
		}
		// The tint is packed into an ARGB: the alpha is the chat fade and the grey is
		// the brightness, which only drops for the text shadow.
		int shade = Math.round(brightness * 255.0F) & 0xFF;
		int color = (Math.round(alpha * 255.0F) & 0xFF) << 24
				| shade << 16 | shade << 8 | shade;
		// Mind the order: here the UVs go u0, u1, v0, v1, not in pairs per corner.
		((GuiGraphicsInvoker) graphics).wavemotes$submitBlit(
				RenderPipelines.GUI_TEXTURED, tex.getTextureView(),
				x, y, x + w, y + h, u0, u1, v0, v1, color);
	}

	/** Gap while the image downloads, or a red frame if it could not be fetched. */
	private static void drawPlaceholder(GuiGraphics graphics, ChatMedia.Marker marker, int x, int sliceTop,
			int sliceH, boolean error, float alpha) {
		int a = (int) (alpha * 255.0F) & 0xFF;
		if (a < 4) {
			return;
		}
		int fill = ((a / 3) << 24) | (error ? 0x552222 : 0x222222);
		int edge = (a << 24) | (error ? 0xCC5555 : 0x777777);
		graphics.fill(x, sliceTop, x + marker.width(), sliceTop + sliceH, fill);
		// Only the borders that actually exist in this slice.
		graphics.fill(x, sliceTop, x + 1, sliceTop + sliceH, edge);
		graphics.fill(x + marker.width() - 1, sliceTop, x + marker.width(), sliceTop + sliceH, edge);
		if (marker.line() == 0) {
			graphics.fill(x, sliceTop, x + marker.width(), sliceTop + 1, edge);
		}
		if (marker.line() == marker.lines() - 1) {
			graphics.fill(x, sliceTop + sliceH - 1, x + marker.width(), sliceTop + sliceH, edge);
		}
		if (error) {
			drawFailedLabel(graphics, marker, x, sliceTop, sliceH, a);
		}
	}

	/**
	 * So a failure is not a silent gap. A Discord message that was only an image
	 * ends up, if it cannot be downloaded, as a frame and nothing else: whoever
	 * looks at it does not know the other person sent anything, nor has any way of
	 * seeing it. This label says what happened and that clicking opens it in the
	 * browser, which is exactly what works for anyone with half-broken networking
	 * (kades, 2026-08-13).
	 */
	private static void drawFailedLabel(GuiGraphics graphics, ChatMedia.Marker marker, int x,
			int sliceTop, int sliceH, int alpha) {
		if (marker.line() != 0 || sliceH < 9 || marker.width() < 24) {
			return;
		}
		Font font = Minecraft.getInstance().font;
		int room = marker.width() - 6;
		String text = Component.translatable("wavechat.media.failed").getString();
		if (font.width(text) > room) {
			text = font.plainSubstrByWidth(text, room);
		}
		if (text.isEmpty()) {
			return;
		}
		graphics.drawString(font, text, x + 3, sliceTop + Math.max(1, (sliceH - 8) / 2),
				(alpha << 24) | 0xFFBBBB, false);
	}
}
