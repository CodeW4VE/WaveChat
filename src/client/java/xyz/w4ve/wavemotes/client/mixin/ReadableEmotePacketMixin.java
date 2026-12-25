package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import xyz.w4ve.wavemotes.client.CommandMessage;
import xyz.w4ve.wavemotes.client.CommunityEmoteCodec;

/** Encode before Minecraft signs/sends the text, so signed chat also agrees. */
@Mixin(ClientPacketListener.class)
public abstract class ReadableEmotePacketMixin {
    @ModifyVariable(method="sendChat", at=@At("HEAD"), argsOnly=true, ordinal=0)
    private String wavechat$readableChat(String text) { return CommunityEmoteCodec.readable(text); }

    /** Same for the free text of /msg, /tell, /w, /me...; the rest of a command is never touched. */
    @ModifyVariable(method="sendCommand", at=@At("HEAD"), argsOnly=true, ordinal=0)
    private String wavechat$readableCommand(String command) {
        return CommandMessage.mapText(command, CommandMessage.inCommand(command), CommunityEmoteCodec::readable);
    }
}
