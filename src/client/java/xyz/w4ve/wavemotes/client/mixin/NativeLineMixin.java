package xyz.w4ve.wavemotes.client.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.PlayerChatMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.w4ve.wavemotes.client.chat.NativeLineTracker;

/** Notes which chat line a player's message became, and whose it was. */
@Mixin(ChatListener.class)
public abstract class NativeLineMixin {
    @Unique private GuiMessage wavechat$before;

    @Unique private static GuiMessage wavechat$newest() {
        var lines = ((ChatComponentAccessor) Minecraft.getInstance().gui.getChat()).wavemotes$allMessages();
        return lines.isEmpty() ? null : lines.get(0);
    }

    @Inject(method = "handlePlayerChatMessage", at = @At("HEAD"))
    private void wavechat$beforeLine(PlayerChatMessage message, GameProfile profile, ChatType.Bound bound, CallbackInfo ci) {
        wavechat$before = wavechat$newest();
    }

    @Inject(method = "handlePlayerChatMessage", at = @At("RETURN"))
    private void wavechat$afterLine(PlayerChatMessage message, GameProfile profile, ChatType.Bound bound, CallbackInfo ci) {
        GuiMessage after = wavechat$newest();
        if (after != null && after != wavechat$before) NativeLineTracker.shown(message.sender(), after);
        wavechat$before = null;
    }
}
