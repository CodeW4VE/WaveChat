package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.TextAlignment;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.joml.Matrix3x2f;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.Inject;

import xyz.w4ve.wavemotes.client.WaveChatScreen;

/**
 * Labels that always fit, on our screens (1.21.11).
 *
 * <p>Vanilla clips a label that is too wide and only scrolls it while the
 * pointer is on it. Here the text is shrunk instead, down to a floor where it is
 * still readable, and only on this mod's screens. From 1.21.11 the label goes
 * through an ActiveTextCollector instead of being drawn on GuiGraphics.
 */
@Mixin(AbstractWidget.class)
public abstract class AbstractWidgetMixin {

	/** Below this the label is small enough to be worse than the clipping. */
	private static final float MIN_SCALE = 0.62F;

	@Inject(method = "renderScrollingStringOverContents", at = @At("HEAD"), cancellable = true)
	private void wavemotes$fitLabel(ActiveTextCollector out, Component text, int margin, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		Screen screen = mc == null ? null : mc.screen;
		if (!(screen instanceof WaveChatScreen)) {
			return;
		}
		AbstractWidget self = (AbstractWidget) (Object) this;
		Font font = mc.font;
		int left = self.getX() + margin;
		int right = self.getX() + self.getWidth() - margin;
		int top = self.getY();
		int bottom = self.getY() + self.getHeight();
		int available = right - left;
		int needed = font.width(text);
		if (needed <= available || available <= 0) {
			return;
		}
		float scale = Math.max(MIN_SCALE, available / (float) needed);
		int width = Math.round(needed * scale);
		ActiveTextCollector.Parameters base = out.defaultParameters();
		// Scaling around the middle of the button keeps the label centred, which is
		// where vanilla puts it.
		Matrix3x2f pose = new Matrix3x2f(base.pose())
				.translate((float) (left + (available - width) / 2.0),
						(float) (top + (bottom - top - font.lineHeight * scale) / 2.0))
				.scale(scale, scale);
		out.accept(TextAlignment.LEFT, 0, 0, base.withPose(pose), text.getVisualOrderText());
		ci.cancel();
	}
}
