package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.gui.screens.inventory.BookEditScreen;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import xyz.w4ve.wavemotes.client.EmoteCatalog;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;
import xyz.w4ve.wavemotes.client.WaveChatScope;

import java.util.List;

/**
 * The same as with signs, but in books.
 *
 * <p>It is done in {@code saveChanges}, which is where both saving and signing
 * go through: the book is stored with the glyph already inside, so anyone with
 * the resource pack can read it, mod or no mod.
 */
@Mixin(BookEditScreen.class)
public abstract class BookEditScreenMixin {
	@Shadow @Final private List<String> pages;

	@Inject(method = "saveChanges", at = @At("HEAD"))
	private void wavemotes$expandEmotes(boolean signing, CallbackInfo ci) {
		if (!WaveMotesConfig.get().signEmotesEnabled || !WaveChatScope.active()) {
			return;
		}
		for (int i = 0; i < pages.size(); i++) {
			String page = pages.get(i);
			if (page == null || page.isEmpty()) {
				continue;
			}
			String expanded = EmoteCatalog.expandShortcodes(page);
			if (!expanded.equals(page)) {
				pages.set(i, expanded);
			}
		}
	}
}
