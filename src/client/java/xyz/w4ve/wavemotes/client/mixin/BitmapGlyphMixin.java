package xyz.w4ve.wavemotes.client.mixin;

import com.mojang.blaze3d.platform.NativeImage;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import xyz.w4ve.wavemotes.client.media.AnimatedGlyphs;

/**
 * Marks which bitmap glyph is being baked, so the upload that follows
 * (BitmapGlyphUploadMixin) knows whose pixels it is copying. The handler takes
 * no arguments on purpose: bake's signature changed in 1.21.9 and this way the
 * same mixin works in every version.
 */
@Mixin(targets = "net.minecraft.client.gui.font.providers.BitmapProvider$Glyph")
public abstract class BitmapGlyphMixin {
	@Shadow @Final NativeImage image;
	@Shadow @Final int offsetX;
	@Shadow @Final int offsetY;
	@Shadow @Final int width;
	@Shadow @Final int height;

	@Inject(method = "bake", at = @At("HEAD"))
	private void wavemotes$beginBake(CallbackInfoReturnable<?> cir) {
		AnimatedGlyphs.beginBake(image, offsetX, offsetY, width, height);
	}

	@Inject(method = "bake", at = @At("RETURN"))
	private void wavemotes$endBake(CallbackInfoReturnable<?> cir) {
		AnimatedGlyphs.endBake();
	}
}
