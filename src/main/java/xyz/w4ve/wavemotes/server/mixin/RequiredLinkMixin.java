package xyz.w4ve.wavemotes.server.mixin;

import xyz.w4ve.wavemotes.server.RequiredLink;

import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps a player who is still waiting on {@link RequiredLink} from moving or changing the world. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class RequiredLinkMixin {

	@Shadow
	public ServerPlayer player;

	@Inject(method = {
			"handleMovePlayer", "handleMoveVehicle", "handlePlayerAction", "handleUseItemOn",
			"handleUseItem", "handleInteract", "handleContainerClick", "handleSetCreativeModeSlot",
			"handlePlayerCommand", "handleChat", "handleChatCommand", "handleSignedChatCommand"
	}, at = @At("HEAD"), cancellable = true)
	private void wavechat$awaitLink(CallbackInfo ci) {
		if (RequiredLink.pending(player)) {
			ci.cancel();
		}
	}
}
