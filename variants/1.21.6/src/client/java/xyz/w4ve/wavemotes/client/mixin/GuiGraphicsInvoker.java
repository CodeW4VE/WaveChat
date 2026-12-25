package xyz.w4ve.wavemotes.client.mixin;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.textures.GpuTextureView;

import net.minecraft.client.gui.GuiGraphics;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The quad of a chat image, with floating point UVs and per-vertex colour.
 *
 * <p>Since 1.21.9 the GUI is not drawn when you ask for it: every element is
 * queued as state and painted at the end, in order. The public {@code blit}
 * overloads that accept a colour want the source region in whole pixels, and the
 * slices of a chat image fall between pixels: rounding leaves a seam between one
 * slice and the next. {@code submitBlit} is the only one that takes the UVs
 * already normalised, and it inherits the frame clipping and matrix into the bargain.
 */
@Mixin(GuiGraphics.class)
public interface GuiGraphicsInvoker {
	@Invoker("submitBlit")
	void wavemotes$submitBlit(RenderPipeline pipeline, GpuTextureView texture,
			int x0, int y0, int x1, int y1, float u0, float u1, float v0, float v1, int color);
}
