package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.renderer.texture.AbstractTexture;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The GL id without getId(), which creates a texture when there is none: an
 * animated glyph uses it to tell that its font sheet was closed by a reload.
 * 1.21 and 1.21.4 only (from 1.21.5 a texture is a GpuTexture and says so itself).
 */
@Mixin(AbstractTexture.class)
public interface AbstractTextureAccessor {
	@Accessor("id")
	int wavemotes$id();
}
