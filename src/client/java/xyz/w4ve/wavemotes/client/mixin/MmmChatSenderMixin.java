package xyz.w4ve.wavemotes.client.mixin;

import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.mmm.tags.TierTagManager", remap = false)
abstract class MmmChatSenderMixin {
    @Unique
    private static final Pattern wavechat$username = Pattern.compile("[A-Za-z0-9_]{1,16}");

    // Styled Chat can put the complete formatted line in the sender component.
    // MMM uses null to keep the server's original component, including its styles.
    @Inject(method = "decorateDisplayedName", at = @At("HEAD"), cancellable = true, require = 0)
    private static void wavechat$preserveChatLine(Component sender,
            CallbackInfoReturnable<MutableComponent> result) {
        if (sender != null && !wavechat$username.matcher(sender.getString()).matches()) {
            result.setReturnValue(null);
        }
    }
}
