package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.RepositorySource;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import xyz.w4ve.wavemotes.client.DynamicPackSource;

import java.util.Arrays;

/**
 * Injects the {@link DynamicPackSource} into every {@link PackRepository} built
 * on the client side, so the dynamic emote pack is always available without the
 * user having to enable it by hand. It is a client mixin, so it never touches
 * the repositories of a dedicated server.
 */
@Mixin(PackRepository.class)
public class PackRepositoryMixin {
	@ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true)
	private static RepositorySource[] wavemotes$addDynamicSource(RepositorySource[] sources) {
		RepositorySource[] out = Arrays.copyOf(sources, sources.length + 1);
		out[sources.length] = new DynamicPackSource();
		return out;
	}
}
