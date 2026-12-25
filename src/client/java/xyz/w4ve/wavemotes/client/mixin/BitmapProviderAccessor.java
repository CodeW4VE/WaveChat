package xyz.w4ve.wavemotes.client.mixin;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.gui.font.providers.BitmapProvider;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The PNG a bitmap provider was cut from (see BitmapDefinitionMixin). */
@Mixin(BitmapProvider.class)
public interface BitmapProviderAccessor {
	@Accessor("image")
	NativeImage wavemotes$image();
}
