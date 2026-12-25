package xyz.w4ve.wavemotes.client;

import com.mojang.blaze3d.font.GlyphInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.BakedSheetGlyph;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.network.chat.Style;
import xyz.w4ve.wavemotes.client.media.MediaAsset;

/** Minecraft 1.21.10's extracted glyph renderer. */
public final class LiveGlyphAdapter {
    private LiveGlyphAdapter() {}
    // In 1.21.10 width queries also ask for BakedGlyph. Defer GPU work until
    // createGlyph, so wrapping/measuring never uploads from a worker thread.
    public static BakedGlyph lookup(LiveEmoteGlyphs.Slot slot) {
        return new BakedGlyph() {
            public GlyphInfo info() { return slot.info(); }
            public TextRenderable createGlyph(float x, float y, int color, int shadow,
                    Style style, float bold, float shadowOffset) {
                return slot.glyph().createGlyph(x, y, color, shadow, style, bold, shadowOffset);
            }
        };
    }
    public static GlyphInfo info(LiveEmoteGlyphs.Slot slot) { return GlyphInfo.simple(slot.advance()); }
    public static BakedGlyph glyph(LiveEmoteGlyphs.Slot slot, MediaAsset asset) {
        float u0 = asset.currentU() / (float) asset.atlasWidth();
        float v0 = asset.currentV() / (float) asset.atlasHeight();
        return new BakedSheetGlyph(slot.info(), GlyphRenderTypes.createForColorTexture(asset.textureId()),
                Minecraft.getInstance().getTextureManager().getTexture(asset.textureId()).getTextureView(),
                u0, u0 + asset.frameWidth() / (float) asset.atlasWidth(),
                v0, v0 + asset.frameHeight() / (float) asset.atlasHeight(),
                0, slot.width(), -2, 12);
    }
}
