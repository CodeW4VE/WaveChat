package xyz.w4ve.wavemotes.client.mixin;
import net.minecraft.client.gui.font.GlyphStitcher;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(GlyphStitcher.class)
public interface LiveGlyphStitcherAccessor {
    @Accessor("texturePrefix") ResourceLocation wavechat$fontName();
}
