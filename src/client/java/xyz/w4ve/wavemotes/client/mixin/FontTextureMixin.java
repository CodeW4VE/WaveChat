package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.gui.font.FontTexture;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import xyz.w4ve.wavemotes.client.media.AnimatedGlyphs;

/**
 * Which font sheet a glyph is being copied into. No arguments in the handler:
 * add() takes different ones in 1.21 and 1.21.9+, and we only need the sheet.
 */
@Mixin(FontTexture.class)
public abstract class FontTextureMixin {
	@Inject(method = "add", at = @At("HEAD"))
	private void wavemotes$enterSheet(CallbackInfoReturnable<?> cir) {
		AnimatedGlyphs.enterSheet((FontTexture) (Object) this);
	}

	@Inject(method = "add", at = @At("RETURN"))
	private void wavemotes$exitSheet(CallbackInfoReturnable<?> cir) {
		AnimatedGlyphs.exitSheet();
	}
}
