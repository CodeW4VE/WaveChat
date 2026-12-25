package xyz.w4ve.wavemotes.client;

import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.RepositorySource;
import java.util.function.Consumer;

/** Compatibility shim for the repository mixin. Live emotes now use direct
 * font glyphs; a cached pack from an older install must never be mounted over
 * the current community's font, or trigger a reload at a server switch.
 */
public final class DynamicPackSource implements RepositorySource {
    public static final String PACK_ID = "wavechat_dynamic";
    @Override public void loadPacks(Consumer<Pack> consumer) { }
}
