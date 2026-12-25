package xyz.w4ve.wavemotes.client;

import com.mojang.blaze3d.font.GlyphInfo;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import xyz.w4ve.wavemotes.client.media.DecodedMedia;
import xyz.w4ve.wavemotes.client.media.MediaAsset;
import java.util.Map;

/** Direct font glyphs: chat, books, signs and menus share the same metrics.
 * Decoding happens off-thread; upload is lazy on the render thread. Nothing
 * here reloads Minecraft's resource manager or rebuilds all its fonts.
 */
public final class LiveEmoteGlyphs {
    private LiveEmoteGlyphs() {}
    private static volatile Map<Integer, Slot> slots = Map.of();
    private static volatile String community = "";

    public static final class Slot implements AutoCloseable {
        private DecodedMedia still, moving;
        private MediaAsset stillAsset, movingAsset;
        private final float width;
        private GlyphInfo info;
        private BakedGlyph baked;
        private MediaAsset bakedAsset;
        private int u = -1, v = -1;

        public Slot(DecodedMedia still, DecodedMedia moving) {
            this.still = still;
            this.moving = moving;
            this.width = Math.max(1, Math.round(14F * still.frameWidth() / still.frameHeight()));
        }
        public float width() { return width; }
        public float advance() { return width + 1; }
        public GlyphInfo info() {
            if (info == null) info = LiveGlyphAdapter.info(this);
            return info;
        }
        public BakedGlyph glyph() {
            boolean animate = WaveMotesConfig.get().animatedEmotesEnabled && (moving != null || movingAsset != null);
            MediaAsset asset;
            if (animate) {
                if (movingAsset == null) { movingAsset = MediaAsset.upload(moving); moving = null; }
                asset = movingAsset;
            } else {
                if (stillAsset == null) { stillAsset = MediaAsset.upload(still); still = null; }
                asset = stillAsset;
            }
            int nextU = asset.currentU(), nextV = asset.currentV();
            if (asset != bakedAsset || u != nextU || v != nextV) {
                baked = LiveGlyphAdapter.glyph(this, asset);
                bakedAsset = asset; u = nextU; v = nextV;
            }
            return baked;
        }
        @Override public void close() {
            if (still != null) still.close();
            if (moving != null) moving.close();
            if (stillAsset != null) stillAsset.close();
            if (movingAsset != null) movingAsset.close();
        }
    }

    /** Render thread only. Swap one complete community, then release the old one. */
    public static void install(String key, Map<Integer, Slot> next) {
        Map<Integer, Slot> old = slots;
        slots = Map.copyOf(next);
        community = key;
        old.values().forEach(Slot::close);
    }
    public static GlyphInfo info(int cp) {
        Slot slot = slots.get(cp);
        return slot == null ? null : slot.info();
    }
    public static BakedGlyph glyph(int cp) {
        Slot slot = slots.get(cp);
        return slot == null ? null : LiveGlyphAdapter.lookup(slot);
    }
    public static int size() { return slots.size(); }
    public static String community() { return community; }
}
