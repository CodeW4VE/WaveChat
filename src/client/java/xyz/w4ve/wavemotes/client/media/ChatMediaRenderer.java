package xyz.w4ve.wavemotes.client.media;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;

import org.joml.Matrix4f;

/**
 * Draws the image slice belonging to one chat line.
 *
 * <p>It is drawn by hand instead of with {@code GuiGraphics.blit} because we
 * need floating point UVs (otherwise the slices get a half-pixel seam) and
 * per-vertex alpha to follow the chat fade.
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
		if (marker.line() == 0) {
			drawVideoBadge(graphics, marker, x, sliceTop, sliceH, alpha);
		}
	}

	/**
	 * "▶ 0:25" in the top left corner of a video preview, so it does not pass for
	 * a GIF. On the first slice and inside it: a slice drawn later would cover
	 * anything that spilled over into the next line.
	 */
	static void drawVideoBadge(GuiGraphics graphics, ChatMedia.Marker marker, int x, int sliceTop,
			int sliceH, float alpha) {
		int seconds = ChatMedia.videoSeconds(marker.id());
		int a = Math.round(alpha * 255);
		// Below 4 the font takes alpha 0 as "opaque": a faded line would light up.
		if (seconds < 0 || a < 5 || sliceH < 8) {
			return;
		}
		Font font = Minecraft.getInstance().font;
		String text = seconds > 0 ? "\u25B6 " + ChatMedia.clock(seconds) : "\u25B6";
		int w = Math.min(font.width(text) + 4, marker.width() - 2);
		int h = Math.min(9, sliceH - 1);
		graphics.fill(x + 1, sliceTop + 1, x + 1 + w, sliceTop + 1 + h, (Math.round(alpha * 0xB0) << 24));
		graphics.drawString(font, text, x + 3, sliceTop + 2, (a << 24) | 0xFFFFFF, false);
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

	private static void quad(GuiGraphics graphics, net.minecraft.resources.ResourceLocation texture,
			int x, int y, int w, int h, float u0, float v0, float u1, float v1, float alpha) {
		quad(graphics, texture, x, y, w, h, u0, v0, u1, v1, alpha, 1.0F);
	}

	private static void quad(GuiGraphics graphics, net.minecraft.resources.ResourceLocation texture,
			int x, int y, int w, int h, float u0, float v0, float u1, float v1,
			float alpha, float brightness) {
		RenderSystem.setShaderTexture(0, texture);
		RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		Matrix4f matrix = graphics.pose().last().pose();
		BufferBuilder buffer = Tesselator.getInstance()
				.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
		buffer.addVertex(matrix, x, y, 0).setUv(u0, v0)
				.setColor(brightness, brightness, brightness, alpha);
		buffer.addVertex(matrix, x, y + h, 0).setUv(u0, v1)
				.setColor(brightness, brightness, brightness, alpha);
		buffer.addVertex(matrix, x + w, y + h, 0).setUv(u1, v1)
				.setColor(brightness, brightness, brightness, alpha);
		buffer.addVertex(matrix, x + w, y, 0).setUv(u1, v0)
				.setColor(brightness, brightness, brightness, alpha);
		BufferUploader.drawWithShader(buffer.buildOrThrow());
		RenderSystem.disableBlend();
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
