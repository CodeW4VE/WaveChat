package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Style;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import xyz.w4ve.wavemotes.client.reply.ChatLinks;

/**
 * Mandatory confirmation for the links WaveChat invents.
 *
 * <p>Every other chat link is put there by the server on purpose; these are
 * pulled by the mod out of plain text. Since the text can come from anybody
 * (and on a server that is not MineWave, from anybody at all), the click always
 * goes through the screen that shows the whole URL, even if the player turned
 * the vanilla warning off.
 */
@Mixin(Screen.class)
public abstract class ScreenLinkMixin {
	@Inject(method = "handleComponentClicked", at = @At("HEAD"), cancellable = true)
	private void wavemotes$confirmModLink(Style style, CallbackInfoReturnable<Boolean> cir) {
		String marker = style == null ? null : style.getInsertion();
		if (marker != null && marker.startsWith("wc:reply:")
				&& xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.active()) {
			cir.setReturnValue(xyz.w4ve.wavemotes.client.chat.MinecraftChatRenderer.jump(marker.substring(9)));
			return;
		}
		String url = style == null ? null : ChatLinks.urlOf(style);
		if (url == null) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (!mc.options.chatLinks().get()) {
			cir.setReturnValue(false);
			return;
		}
		Screen self = (Screen) (Object) this;
		mc.setScreen(new ConfirmLinkScreen(ok -> {
			if (ok) {
				Util.getPlatform().openUri(url);
			}
			mc.setScreen(self);
		}, url, false));
		cir.setReturnValue(true);
	}
}
