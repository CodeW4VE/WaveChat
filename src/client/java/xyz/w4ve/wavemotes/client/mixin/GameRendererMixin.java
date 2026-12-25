package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.renderer.GameRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import xyz.w4ve.wavemotes.client.media.AnimatedGlyphs;

/**
 * Once per frame, before the world and the screens are drawn: moves the
 * animated emote glyphs on to the frame that is due.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@Inject(method = "render", at = @At("HEAD"))
	private void wavemotes$animateGlyphs(CallbackInfo ci) {
		AnimatedGlyphs.tick();
	}
}
