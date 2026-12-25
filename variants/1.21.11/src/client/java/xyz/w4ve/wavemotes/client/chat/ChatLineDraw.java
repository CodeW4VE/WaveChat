package xyz.w4ve.wavemotes.client.chat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.media.AnimatedEmotes;
import xyz.w4ve.wavemotes.client.media.ChatMedia;
import xyz.w4ve.wavemotes.client.media.ChatMediaRenderer;
import xyz.w4ve.wavemotes.client.mixin.ChatComponentAccessor;
import xyz.w4ve.wavemotes.client.reply.ChatRich;

/**
 * Each chat line, as it is drawn (1.21.11).
 *
 * <p>Up to 1.21.10 this was a redirect on the drawString of ChatComponent's line
 * lambda. 1.21.11 draws the chat through a ChatGraphicsAccess, one for the
 * closed chat and one for the open one, and both get the line here with its text
 * Y and its fade. Same three cases as before: spoilers scrambled, animated
 * emotes drawn in pieces, image marker lines drawn as their strip of the image.
 *
 * <p>When WaveChat draws the line itself, the text is still handed to vanilla
 * with opacity 0: it draws nothing, but hover tooltips and the pointer cursor
 * keep working on that line.
 *
 * <p>Two mixins call this, one per ChatGraphicsAccess. It was one mixin with
 * both targets, and Mixin refuses a remappable @Shadow in a mixin with more than
 * one target: on 1.21.11 it never loaded, from 8-dic until a real client showed
 * it on 21-dic (no spoilers, animated emotes or pictures in chat lines there).
 */
public final class ChatLineDraw {
	private ChatLineDraw() {}

	public static void draw(GuiGraphics graphics, ChatComponent.ChatGraphicsAccess access,
			int y, float opacity, FormattedCharSequence text, CallbackInfoReturnable<Boolean> cir) {
		if (ChatHit.redrawing) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		FormattedCharSequence shown = ChatRich.mask(text);
		int color = ARGB.color(opacity, -1);
		boolean drawn = AnimatedEmotes.draw(graphics, mc.font, shown, 0, y, color) >= 0;
		if (!drawn && WaveMotesConfig.get().chatMediaEnabled) {
			ChatMedia.Marker marker = ChatMedia.markerOf(shown);
			if (marker != null) {
				int lineHeight = ((ChatComponentAccessor) mc.gui.getChat()).wavemotes$getLineHeight();
				// Same offset ChatComponent subtracts to get the text Y from the line bottom.
				double spacing = mc.options.chatLineSpacing().get();
				int offset = (int) Math.round(-8.0 * (spacing + 1.0) + 4.0 * spacing);
				int sliceTop = y - offset - lineHeight;
				ChatMediaRenderer.draw(graphics, marker, 0, sliceTop, lineHeight, opacity);
				drawn = true;
			}
		}
		if (!drawn && shown == text) {
			return;
		}
		ChatHit.redrawing = true;
		try {
			cir.setReturnValue(access.handleMessage(y, drawn ? 0.0F : opacity, shown));
		} finally {
			ChatHit.redrawing = false;
		}
	}
}
