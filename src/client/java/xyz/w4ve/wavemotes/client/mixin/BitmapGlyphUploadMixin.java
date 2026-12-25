package xyz.w4ve.wavemotes.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import xyz.w4ve.wavemotes.client.media.AnimatedGlyphs;

/**
 * Where in the font sheet a bitmap glyph lands. The sheet hands the position to
 * the glyph's upload, so this is the one place that sees it.
 * From 1.21.9 the upload also receives the GPU texture (multiversion.py adds it).
 */
@Mixin(targets = "net.minecraft.client.gui.font.providers.BitmapProvider$Glyph$1")
public abstract class BitmapGlyphUploadMixin {
	@Inject(method = "upload", at = @At("HEAD"))
	private void wavemotes$noteSlot(int x, int y, CallbackInfo ci) {
		AnimatedGlyphs.uploaded(x, y);
	}
}
