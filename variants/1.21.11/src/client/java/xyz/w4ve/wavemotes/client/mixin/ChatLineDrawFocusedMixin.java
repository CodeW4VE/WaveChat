package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.w4ve.wavemotes.client.chat.ChatLineDraw;

/** Chat lines of the open chat (1.21.11); the work is in {@link ChatLineDraw}. */
@Mixin(targets = "net.minecraft.client.gui.components.ChatComponent$DrawingFocusedGraphicsAccess")
public abstract class ChatLineDrawFocusedMixin {
	@Shadow @Final private GuiGraphics graphics;

	@Inject(method = "handleMessage", at = @At("HEAD"), cancellable = true)
	private void wavemotes$drawLine(int y, float opacity, FormattedCharSequence text,
			CallbackInfoReturnable<Boolean> cir) {
		ChatLineDraw.draw(graphics, (ChatComponent.ChatGraphicsAccess) (Object) this, y, opacity, text, cir);
	}
}
