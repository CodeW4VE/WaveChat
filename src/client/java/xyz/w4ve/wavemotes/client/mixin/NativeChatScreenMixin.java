package xyz.w4ve.wavemotes.client.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.w4ve.wavemotes.client.chat.NativeChatHost;
import xyz.w4ve.wavemotes.client.chat.NativeChatInput;

/** Canonical operations run before the legacy text-matching context menu. */
@Mixin(value = ChatScreen.class, priority = 900)
public abstract class NativeChatScreenMixin implements NativeChatHost {
    @Shadow @Final protected EditBox input;
    @Unique private NativeChatInput wavechat$nativeActions;
    @Override public EditBox wavechat$nativeInput() { return input; }
    @Override public NativeChatInput wavechat$nativeActions() { return wavechat$nativeActions; }
    @Override public void wavechat$nativeActions(NativeChatInput actions) { wavechat$nativeActions = actions; }
    @Invoker("normalizeChatMessage") public abstract String wavechat$normalizeNative(String message);
    @Inject(method = "init", at = @At("TAIL"))
    private void wavechat$attachNative(CallbackInfo ci) {
        if (wavechat$nativeActions == null) wavechat$nativeActions = new NativeChatInput((ChatScreen)(Object)this, input);
        else wavechat$nativeActions.bind((ChatScreen)(Object)this, input);
    }
    @Inject(method = "handleChatInput", at = @At("HEAD"), cancellable = true)
    private void wavechat$sendNative(String message, boolean recent, CallbackInfo ci) {
        if (wavechat$nativeActions != null && wavechat$nativeActions.send(message, recent)) ci.cancel();
    }
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void wavechat$clickNative(double x, double y, int button, CallbackInfoReturnable<Boolean> cir) {
        if (wavechat$nativeActions != null && wavechat$nativeActions.click(x, y, button)) cir.setReturnValue(true);
    }
    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void wavechat$escapeNative(int key, int scan, int modifiers, CallbackInfoReturnable<Boolean> cir) {
        if ((key == 257 || key == 335) && wavechat$nativeActions != null && wavechat$nativeActions.blockEnter()) {
            cir.setReturnValue(true); return;
        }
        if (key == 256 && wavechat$nativeActions != null && wavechat$nativeActions.escape()) cir.setReturnValue(true);
    }
    @Inject(method = "render", at = @At("TAIL"))
    private void wavechat$renderNative(GuiGraphics graphics, int x, int y, float delta, CallbackInfo ci) {
        if (wavechat$nativeActions != null) wavechat$nativeActions.render(graphics, x, y);
    }
}
