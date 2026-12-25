package xyz.w4ve.wavemotes.client.mixin;

import com.mojang.blaze3d.font.GlyphInfo;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.w4ve.wavemotes.client.LiveEmoteGlyphs;

/** Draw this community's emotes; any other glyph stays with the resource pack that has it. */
@Mixin(FontSet.class)
public abstract class LiveEmoteFontMixin {
    @Shadow public abstract ResourceLocation name();
    /**
     * minecraft:default, wavechat:emoji and wavechat:emoji_minewave. The second pulls the first in by
     * reference, but each font gets its own FontSet, so chat (which is drawn in
     * wavechat:emoji) would otherwise lose the live community emotes.
     */
    @org.spongepowered.asm.mixin.Unique
    private boolean wavechat$ownsEmotes() {
        ResourceLocation name = name();
        return name.equals(ResourceLocation.withDefaultNamespace("default"))
                || name.equals(xyz.w4ve.wavemotes.client.EmojiFont.ID)
                // On MineWave chat is drawn in emoji_minewave . Without it here the live
                // emotes never reached chat.
                || name.equals(xyz.w4ve.wavemotes.client.EmojiFont.MINEWAVE_ID);
    }
    @Inject(method="getGlyphInfo", at=@At("HEAD"), cancellable=true)
    private void wavechat$liveMetrics(int cp, boolean filter, CallbackInfoReturnable<GlyphInfo> cir) {
        if (!wavechat$ownsEmotes()) return;
        GlyphInfo info = LiveEmoteGlyphs.info(cp);
        if (info != null) cir.setReturnValue(info);
    }
    @Inject(method="getGlyph", at=@At("HEAD"), cancellable=true)
    private void wavechat$liveGlyph(int cp, CallbackInfoReturnable<BakedGlyph> cir) {
        if (!wavechat$ownsEmotes()) return;
        BakedGlyph glyph = LiveEmoteGlyphs.glyph(cp);
        if (glyph != null) cir.setReturnValue(glyph);
    }
}
