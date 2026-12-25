package xyz.w4ve.wavemotes.client;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.SheetGlyphInfo;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import xyz.w4ve.wavemotes.client.media.MediaAsset;
import java.util.function.Function;

/** Small version-specific bridge to Minecraft's font renderer. */
public final class LiveGlyphAdapter {
    private LiveGlyphAdapter() {}
    public static BakedGlyph lookup(LiveEmoteGlyphs.Slot slot) { return slot.glyph(); }
    public static GlyphInfo info(LiveEmoteGlyphs.Slot slot) {
        return new GlyphInfo() {
            public float getAdvance() { return slot.advance(); }
            public BakedGlyph bake(Function<SheetGlyphInfo, BakedGlyph> stitch) { return slot.glyph(); }
        };
    }
    public static BakedGlyph glyph(LiveEmoteGlyphs.Slot slot, MediaAsset asset) {
        float u0 = asset.currentU() / (float) asset.atlasWidth();
        float v0 = asset.currentV() / (float) asset.atlasHeight();
        return new BakedGlyph(GlyphRenderTypes.createForColorTexture(asset.textureId()),
                u0, u0 + asset.frameWidth() / (float) asset.atlasWidth(),
                v0, v0 + asset.frameHeight() / (float) asset.atlasHeight(),
                0, slot.width(), -2, 12);
    }
}
