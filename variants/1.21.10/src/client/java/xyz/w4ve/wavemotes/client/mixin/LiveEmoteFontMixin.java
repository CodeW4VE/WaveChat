package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.GlyphStitcher;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.w4ve.wavemotes.client.LiveEmoteGlyphs;

@Mixin(FontSet.class)
public abstract class LiveEmoteFontMixin {
    @Shadow @Final private GlyphStitcher stitcher;
    @Inject(method="source", at=@At("RETURN"), cancellable=true)
    private void wavechat$liveSource(boolean filter, CallbackInfoReturnable<GlyphSource> cir) {
        // minecraft:default, and the two fonts chat is drawn in: wavechat:emoji, and on MineWave
        // wavechat:emoji_minewave . Each font has its own
        // FontSet; without the last two, chat kept the jar's still PNGs and newer emotes were a box.
        ResourceLocation font = ((LiveGlyphStitcherAccessor) stitcher).wavechat$fontName();
        if (!font.equals(ResourceLocation.withDefaultNamespace("default"))
                && !font.equals(xyz.w4ve.wavemotes.client.EmojiFont.ID)
                && !font.equals(xyz.w4ve.wavemotes.client.EmojiFont.MINEWAVE_ID)) return;
        GlyphSource original = cir.getReturnValue();
        cir.setReturnValue(new GlyphSource() {
            public BakedGlyph getGlyph(int cp) {
                BakedGlyph glyph = LiveEmoteGlyphs.glyph(cp);
                if (glyph != null) return glyph;
                return original.getGlyph(cp);
            }
            public BakedGlyph getRandomGlyph(RandomSource random, int width) {
                return original.getRandomGlyph(random, width);
            }
        });
    }
}
