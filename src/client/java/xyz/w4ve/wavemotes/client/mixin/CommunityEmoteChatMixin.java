package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import xyz.w4ve.wavemotes.client.EmoteCatalog;
import xyz.w4ve.wavemotes.client.LiveEmoteGlyphs;
import xyz.w4ve.wavemotes.client.WaveMotesConfig;

/** Local visual expansion after the existing rich-chat parser captured raw text. */
@Mixin(value=ChatComponent.class, priority=900)
public abstract class CommunityEmoteChatMixin {
    @ModifyVariable(method="addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V",
            at=@At("HEAD"), argsOnly=true, ordinal=0)
    private Component wavechat$localEmotes(Component original) {
        if (LiveEmoteGlyphs.community().isEmpty() || !WaveMotesConfig.get().builtinEmotesEnabled) return original;
        MutableComponent out = Component.empty();
        boolean[] changed = {false};
        original.visit((style, text) -> {
            String expanded = EmoteCatalog.expandShortcodes(text, true, false, java.util.Set.of());
            changed[0] |= !text.equals(expanded);
            out.append(Component.literal(expanded).withStyle(style));
            return java.util.Optional.empty();
        }, Style.EMPTY);
        return changed[0] ? out : original;
    }
}
