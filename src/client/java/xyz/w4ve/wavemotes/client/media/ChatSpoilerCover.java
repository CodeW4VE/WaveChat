package xyz.w4ve.wavemotes.client.media;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * What a spoiler picture looks like before it is clicked: a dark block the size
 * of the picture with "SPOILER" in the middle, like Discord. Asked for by the
 * owner on 21-dic: until then a spoiler from Discord arrived as the bare line
 * "[spoiler] Navidad.jpg", with no way to see it from the game.
 *
 * <p>One class for every Minecraft version: {@code fill} and {@code drawString}
 * are the same from 1.21 to 1.21.11, and every colour carries its alpha (from
 * 1.21.6 a colour without it is not drawn at all).
 */
public final class ChatSpoilerCover {
	private ChatSpoilerCover() {}

	private static final int BLOCK = 0x1E1F22;
	private static final int EDGE = 0x4E5058;
	private static final int PILL = 0x000000;
	private static final int LABEL = 0xFFFFFF;
	private static final int HINT = 0xB5BAC1;

	/** Draws this slice of the cover. {@code alpha} follows the chat fade. */
	public static void draw(GuiGraphics graphics, ChatMedia.Marker marker, int x, int sliceTop,
			int sliceH, float alpha) {
		int a = (int) (alpha * 255.0F) & 0xFF;
		if (a < 4 || sliceH <= 0) {
			return;
		}
		int w = marker.width();
		graphics.fill(x, sliceTop, x + w, sliceTop + sliceH, (a << 24) | BLOCK);
		int edge = (a << 24) | EDGE;
		graphics.fill(x, sliceTop, x + 1, sliceTop + sliceH, edge);
		graphics.fill(x + w - 1, sliceTop, x + w, sliceTop + sliceH, edge);
		if (marker.line() == 0) {
			graphics.fill(x, sliceTop, x + w, sliceTop + 1, edge);
		}
		if (marker.line() == marker.lines() - 1) {
			graphics.fill(x, sliceTop + sliceH - 1, x + w, sliceTop + sliceH, edge);
		}
		// "SPOILER" on the middle slice and "click to see it" on the one below, each
		// drawn inside its own slice: a slice drawn later would cover anything that
		// spilled into the next line. The hint was asked for on 21-dic: the block
		// alone did not say it could be clicked.
		if (sliceH < 8 || w - 8 < 12) {
			return;
		}
		int labelLine = (marker.lines() - 1) / 2;
		Font font = Minecraft.getInstance().font;
		int ty = sliceTop + Math.max(0, (sliceH - 8) / 2);
		if (marker.line() == labelLine) {
			String text = fit(font, Component.translatable("wavechat.media.spoiler").getString(), w - 8);
			int tw = font.width(text);
			int tx = x + (w - tw) / 2;
			graphics.fill(tx - 3, ty - 1, tx + tw + 3, ty + 9, ((a * 3 / 4) << 24) | PILL);
			graphics.drawString(font, text, tx, ty, (a << 24) | LABEL, false);
		} else if (marker.line() == labelLine + 1) {
			String text = fit(font, Component.translatable("wavechat.media.spoiler_hint").getString(), w - 8);
			graphics.drawString(font, text, x + (w - font.width(text)) / 2, ty, (a << 24) | HINT, false);
		}
	}

	private static String fit(Font font, String text, int room) {
		return font.width(text) > room ? font.plainSubstrByWidth(text, room) : text;
	}
}
