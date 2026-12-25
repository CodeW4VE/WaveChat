package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.Inject;

import xyz.w4ve.wavemotes.client.WaveChatScreen;

/**
 * Labels that always fit, on our screens.
 *
 * <p>Vanilla clips a label that is too wide and only scrolls it while the
 * pointer is on it, so a button reads "Images and GIFs in cha" and there is no
 * way to know what the rest said. Here the text is shrunk instead, down to a
 * floor where it is still readable.
 *
 * <p>Deliberately limited to this mod's screens: vanilla and other mods keep
 * their own behaviour. It matters more than it looks, because Spanish runs about
 * a third longer than English and every label that fits today can stop fitting
 * the day it is translated.
 */
@Mixin(AbstractWidget.class)
public abstract class AbstractWidgetMixin {

	/** Below this the label is small enough to be worse than the clipping. */
	private static final float MIN_SCALE = 0.62F;

	@Inject(method = "renderScrollingString(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIII)V",
			at = @At("HEAD"), cancellable = true)
	private static void wavemotes$fitLabel(GuiGraphics graphics, Font font, Component text,
			int left, int top, int right, int bottom, int colour, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		Screen screen = mc == null ? null : mc.screen;
		if (!(screen instanceof WaveChatScreen)) {
			return;
		}
		int available = right - left;
		int needed = font.width(text);
		if (needed <= available || available <= 0) {
			return;
		}
		float scale = Math.max(MIN_SCALE, available / (float) needed);
		int width = Math.round(needed * scale);
		graphics.pose().pushPose();
		// Scaling around the middle of the button keeps the label centred, which is
		// where vanilla puts it.
		graphics.pose().translate((float) (left + (available - width) / 2.0),
				(float) (top + (bottom - top - font.lineHeight * scale) / 2.0), 0.0F);
		graphics.pose().scale(scale, scale, 1.0F);
		graphics.drawString(font, text, 0, 0, colour, true);
		graphics.pose().popPose();
		ci.cancel();
	}
}
