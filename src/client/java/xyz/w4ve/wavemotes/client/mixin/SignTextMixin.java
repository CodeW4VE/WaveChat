package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.block.entity.SignText;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import xyz.w4ve.wavemotes.client.SignEmotes;

import java.util.function.Function;

/**
 * Emotes on signs in their own colours.
 *
 * <p>Minecraft multiplies every glyph by the text colour, and sign text is black
 * unless it is dyed: an emote on a plain sign came out as a black silhouette.
 * For whoever has the mod, emote glyphs (Private Use Area) are drawn in white,
 * which leaves the picture as it is. Without the mod a sign still shows the
 * silhouette; dyeing the sign white shows the colours to everybody.
 *
 * <p>Only on servers where WaveChat is active: elsewhere a PUA glyph may be a
 * server's own icon, tinted on purpose.
 */
@Mixin(SignText.class)
public abstract class SignTextMixin {
	@Inject(method = "getRenderMessages", at = @At("RETURN"), cancellable = true)
	private void wavemotes$emotesInColour(boolean filtered,
			Function<Component, FormattedCharSequence> mapper,
			CallbackInfoReturnable<FormattedCharSequence[]> cir) {
		FormattedCharSequence[] lines = cir.getReturnValue();
		if (lines == null || !SignEmotes.active()) {
			return;
		}
		FormattedCharSequence[] out = new FormattedCharSequence[lines.length];
		for (int i = 0; i < lines.length; i++) {
			out[i] = SignEmotes.colour(lines[i]);
		}
		cir.setReturnValue(out);
	}
}
