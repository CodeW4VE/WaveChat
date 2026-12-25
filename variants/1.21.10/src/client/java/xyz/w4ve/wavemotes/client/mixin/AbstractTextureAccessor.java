package xyz.w4ve.wavemotes.client.mixin;

import com.mojang.blaze3d.textures.GpuTexture;

import net.minecraft.client.renderer.texture.AbstractTexture;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Placeholder in 1.21.10: the 1.21 accessor reads the GL id, which no longer
 * exists (a texture is a GpuTexture and knows whether it is closed). Kept only so
 * the tree compiles; it is not listed in this version's mixins.json.
 */
@Mixin(AbstractTexture.class)
public interface AbstractTextureAccessor {
	@Accessor("texture")
	GpuTexture wavemotes$texture();
}
