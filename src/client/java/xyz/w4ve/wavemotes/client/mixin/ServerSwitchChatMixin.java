package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import xyz.w4ve.wavemotes.client.chat.ServerSwitch;

/**
 * Marks the stretch where a proxy is moving us to another of its servers.
 *
 * <p>{@code clearClientLevel} has exactly one caller in 1.21 to 1.21.11:
 * {@code ClientPacketListener.handleConfigurationStart}, the packet Velocity sends on
 * {@code /server}. Inside it {@code Gui.onDisconnected} empties chat; {@link ChatComponentMixin}
 * skips that while this flag is up. A real disconnect goes through {@code Minecraft.disconnect}
 * and clears chat as always.
 */
@Mixin(Minecraft.class)
public abstract class ServerSwitchChatMixin {
	@Inject(method = "clearClientLevel", at = @At("HEAD"))
	private void wavemotes$switchStarts(Screen next, CallbackInfo ci) {
		ServerSwitch.begin();
	}

	@Inject(method = "clearClientLevel", at = @At("RETURN"))
	private void wavemotes$switchEnds(Screen next, CallbackInfo ci) {
		ServerSwitch.end();
	}
}
