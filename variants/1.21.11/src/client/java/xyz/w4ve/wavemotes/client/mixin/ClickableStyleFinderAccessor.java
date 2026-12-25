package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.network.chat.Style;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 1.21.11: the chat click goes through this finder; WaveChat answers it itself. */
@Mixin(ActiveTextCollector.ClickableStyleFinder.class)
public interface ClickableStyleFinderAccessor {
	@Accessor("testX")
	int wavemotes$testX();

	@Accessor("testY")
	int wavemotes$testY();

	@Accessor("result")
	void wavemotes$setResult(Style style);
}
