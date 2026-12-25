package xyz.w4ve.wavemotes.client.mixin;

import com.mojang.blaze3d.font.GlyphProvider;

import net.minecraft.client.gui.font.providers.BitmapProvider;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import xyz.w4ve.wavemotes.client.media.AnimatedGlyphs;

/**
 * Which PNG is which emote. Every emote is a bitmap provider of its own with a
 * single Private Use Area character, so once its PNG is loaded we know the
 * codepoint it belongs to. That is all AnimatedGlyphs needs to recognise the
 * glyph later, when it is copied into the font sheet.
 *
 * <p>The PNG's own name goes along: resource packs use the same codepoints for
 * their icons, and only the file says the glyph is ours.
 */
@Mixin(BitmapProvider.Definition.class)
public abstract class BitmapDefinitionMixin {
	@Inject(method = "load", at = @At("RETURN"))
	private void wavemotes$noteEmoteImage(CallbackInfoReturnable<GlyphProvider> cir) {
		if (cir.getReturnValue() instanceof BitmapProviderAccessor provider) {
			BitmapProvider.Definition definition = (BitmapProvider.Definition) (Object) this;
			AnimatedGlyphs.noteImage(provider.wavemotes$image(), definition.codepointGrid(),
					String.valueOf(definition.file()));
		}
	}
}
