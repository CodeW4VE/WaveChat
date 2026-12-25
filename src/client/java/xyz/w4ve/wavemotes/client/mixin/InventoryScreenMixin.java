package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import xyz.w4ve.wavemotes.client.WaveMotesConfig;

/** Optional: allows opening chat with T or / while the inventory is open. */
@Mixin(InventoryScreen.class)
public abstract class InventoryScreenMixin extends Screen {
	protected InventoryScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
	private void wavemotes$openChat(int key, int scan, int modifiers,
			CallbackInfoReturnable<Boolean> cir) {
		if (!WaveMotesConfig.get().chatFromInventory || this.minecraft == null) {
			return;
		}
		if (this.minecraft.options.keyChat.matches(key, scan)) {
			this.minecraft.setScreen(new ChatScreen(""));
			cir.setReturnValue(true);
		} else if (this.minecraft.options.keyCommand.matches(key, scan)) {
			this.minecraft.setScreen(new ChatScreen("/"));
			cir.setReturnValue(true);
		}
	}
}
